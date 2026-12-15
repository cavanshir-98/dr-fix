package tech.masterfix.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tech.masterfix.model.ZipLocation;
import tech.masterfix.repository.ZipLocationRepository;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves US ZIP codes to coordinates (ZIP centroid) and computes distances.
 * Results are cached in the zip_locations table + memory, so every ZIP is fetched once.
 */
@Service
public class ZipGeoService {

    private static final Logger log = LoggerFactory.getLogger(ZipGeoService.class);
    private static final double EARTH_RADIUS_MILES = 3958.8;

    public record GeoPoint(double lat, double lng) {}

    private final ZipLocationRepository repository;
    private final ObjectMapper objectMapper;
    private final String lookupUrl;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();
    private final ConcurrentHashMap<String, Optional<GeoPoint>> memoryCache = new ConcurrentHashMap<>();

    public ZipGeoService(ZipLocationRepository repository,
                         ObjectMapper objectMapper,
                         @Value("${zip.lookup.url:https://api.zippopotam.us/us/}") String lookupUrl) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.lookupUrl = lookupUrl;
    }

    /** Returns the 5-digit ZIP or null if the input does not contain one. */
    public static String normalizeZip(String zip) {
        if (zip == null) return null;
        String digits = zip.replaceAll("\\D", "");
        return digits.length() >= 5 ? digits.substring(0, 5) : null;
    }

    public Optional<GeoPoint> locate(String rawZip) {
        String zip = normalizeZip(rawZip);
        if (zip == null) return Optional.empty();
        // loadOrFetch returns null on temporary failures -> not cached, retried next time.
        Optional<GeoPoint> result = memoryCache.computeIfAbsent(zip, this::loadOrFetch);
        return result != null ? result : Optional.empty();
    }

    /** @return resolved point, empty for unknown ZIPs, or null for a temporary failure. */
    private Optional<GeoPoint> loadOrFetch(String zip) {
        Optional<ZipLocation> cached = repository.findById(zip);
        if (cached.isPresent()) {
            ZipLocation z = cached.get();
            boolean staleMiss = !z.isFound() && z.getFetchedAt().isBefore(LocalDateTime.now().minusDays(7));
            if (!staleMiss) {
                return z.isFound() ? Optional.of(new GeoPoint(z.getLatitude(), z.getLongitude())) : Optional.empty();
            }
        }

        ZipLocation location = cached.orElseGet(ZipLocation::new);
        location.setZipCode(zip);
        location.setFetchedAt(LocalDateTime.now());
        location.setFound(false);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(lookupUrl + zip))
                    .timeout(Duration.ofSeconds(4))
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 200) {
                JsonNode place = objectMapper.readTree(response.body()).path("places").path(0);
                if (!place.isMissingNode()) {
                    location.setLatitude(Double.parseDouble(place.path("latitude").asText()));
                    location.setLongitude(Double.parseDouble(place.path("longitude").asText()));
                    location.setCity(place.path("place name").asText(null));
                    location.setState(place.path("state abbreviation").asText(null));
                    location.setFound(true);
                }
            } else if (response.statusCode() != 404) {
                // Temporary failure: don't persist, try again later.
                log.warn("ZIP lookup for {} returned HTTP {}", zip, response.statusCode());
                return null;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            log.warn("ZIP lookup for {} failed: {}", zip, e.getMessage());
            return null;
        }

        repository.save(location);
        return location.isFound()
                ? Optional.of(new GeoPoint(location.getLatitude(), location.getLongitude()))
                : Optional.empty();
    }

    /** Great-circle distance in miles. */
    public static double distanceMiles(GeoPoint a, GeoPoint b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(a.lat())) * Math.cos(Math.toRadians(b.lat()))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_MILES * Math.asin(Math.min(1, Math.sqrt(h)));
    }
}
