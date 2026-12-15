package tech.masterfix.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/** Cached US ZIP code centroid (lat/lng) used for distance matching. */
@Entity
@Table(name = "zip_locations")
public class ZipLocation {

    @Id
    @Column(length = 5)
    private String zipCode;

    private Double latitude;
    private Double longitude;
    private String city;
    private String state;

    /** False when the lookup failed (unknown ZIP) so we don't retry every request. */
    @Column(nullable = false)
    private boolean found;

    @Column(nullable = false)
    private LocalDateTime fetchedAt = LocalDateTime.now();

    public ZipLocation() {}

    public String getZipCode() { return zipCode; }
    public void setZipCode(String zipCode) { this.zipCode = zipCode; }

    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }

    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }

    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }

    public String getState() { return state; }
    public void setState(String state) { this.state = state; }

    public boolean isFound() { return found; }
    public void setFound(boolean found) { this.found = found; }

    public LocalDateTime getFetchedAt() { return fetchedAt; }
    public void setFetchedAt(LocalDateTime fetchedAt) { this.fetchedAt = fetchedAt; }
}
