package tech.masterfix.service;

import java.net.URI;
import java.util.*;

/**
 * Decides which marketing channel a website booking came from, using what the browser saw
 * when the customer landed: UTM tags, ad click ids (gclid, fbclid, msclkid) and the referrer.
 *
 * Examples:
 *   ?gclid=...                                   -> google-ads
 *   ?utm_source=google&utm_medium=gbp            -> google-business (Google Business Profile / Maps link)
 *   referrer https://www.google.com/             -> google (organic search)
 *   referrer https://m.facebook.com/ or ?fbclid  -> facebook
 *   referrer https://some-directory.com/page     -> some-directory.com
 *   nothing                                      -> website (direct visit)
 */
public final class ChannelAttribution {

    public record Channel(String source, String detail) {}

    private static final Map<String, String> REFERRER_CHANNELS = new LinkedHashMap<>();
    static {
        REFERRER_CHANNELS.put("google.", "google");
        REFERRER_CHANNELS.put("bing.", "bing");
        REFERRER_CHANNELS.put("yahoo.", "yahoo");
        REFERRER_CHANNELS.put("duckduckgo.", "duckduckgo");
        REFERRER_CHANNELS.put("facebook.", "facebook");
        REFERRER_CHANNELS.put("fb.", "facebook");
        REFERRER_CHANNELS.put("instagram.", "instagram");
        REFERRER_CHANNELS.put("yelp.", "yelp");
        REFERRER_CHANNELS.put("nextdoor.", "nextdoor");
        REFERRER_CHANNELS.put("thumbtack.", "thumbtack");
        REFERRER_CHANNELS.put("angi.", "angi");
        REFERRER_CHANNELS.put("angieslist.", "angi");
        REFERRER_CHANNELS.put("homeadvisor.", "homeadvisor");
        REFERRER_CHANNELS.put("chatgpt.", "chatgpt");
        REFERRER_CHANNELS.put("openai.", "chatgpt");
        REFERRER_CHANNELS.put("tiktok.", "tiktok");
        REFERRER_CHANNELS.put("youtube.", "youtube");
        REFERRER_CHANNELS.put("craigslist.", "craigslist");
    }

    private static final Set<String> PAID_MEDIUMS = Set.of("cpc", "ppc", "paid", "paidsearch", "paid_search", "ads", "ad", "display", "lsa");
    private static final Set<String> GOOGLE_BUSINESS_HINTS = Set.of("gbp", "gmb", "business", "maps", "local", "profile");

    private ChannelAttribution() {}

    public static Channel classify(Map<String, String> raw) {
        Map<String, String> a = new HashMap<>();
        if (raw != null) raw.forEach((k, v) -> { if (k != null && v != null && !v.isBlank()) a.put(k.toLowerCase(Locale.ROOT), v.trim()); });

        String utmSource = lower(a.get("utm_source"));
        String utmMedium = lower(a.get("utm_medium"));
        String utmCampaign = a.get("utm_campaign");
        String referrerHost = host(a.get("referrer"));
        boolean googleClick = a.containsKey("gclid") || a.containsKey("gbraid") || a.containsKey("wbraid");

        String source;
        if (googleClick || (utmSource.contains("google") && PAID_MEDIUMS.contains(utmMedium))) {
            source = "google-ads";
        } else if (utmSource.contains("google")) {
            boolean business = GOOGLE_BUSINESS_HINTS.stream().anyMatch(h -> utmMedium.contains(h) || utmSource.contains(h)
                    || lower(utmCampaign).contains(h));
            source = business ? "google-business" : "google";
        } else if (a.containsKey("msclkid") || (utmSource.contains("bing") && PAID_MEDIUMS.contains(utmMedium))) {
            source = "bing-ads";
        } else if (a.containsKey("fbclid") || utmSource.equals("fb") || utmSource.contains("facebook") || utmSource.equals("meta")) {
            source = "facebook";
        } else if (utmSource.equals("ig") || utmSource.contains("instagram")) {
            source = "instagram";
        } else if (!utmSource.isEmpty()) {
            source = utmSource;
        } else if (referrerHost != null) {
            source = REFERRER_CHANNELS.entrySet().stream()
                    .filter(e -> referrerHost.contains(e.getKey()))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse(referrerHost.startsWith("www.") ? referrerHost.substring(4) : referrerHost);
        } else {
            source = "website";
        }

        List<String> detail = new ArrayList<>();
        if (!utmSource.isEmpty() || !utmMedium.isEmpty() || utmCampaign != null) {
            detail.add("utm " + String.join(" / ", nonEmpty(utmSource, utmMedium, utmCampaign)));
        }
        if (googleClick) detail.add("Google ad click");
        if (referrerHost != null) detail.add("from " + referrerHost);
        if (a.get("landing") != null) detail.add("landed on " + a.get("landing"));

        String d = String.join(" · ", detail);
        return new Channel(normalize(source), d.isEmpty() ? null : truncate(d, 255));
    }

    /** Slug for storage: lower case, keeps letters, digits, dots and dashes. */
    public static String normalize(String source) {
        if (source == null) return "lead";
        String s = source.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9.]+", "-").replaceAll("(^-+|-+$)", "");
        return s.isEmpty() ? "lead" : truncate(s, 40);
    }

    private static String host(String url) {
        if (url == null || url.isBlank()) return null;
        try {
            String h = URI.create(url.trim()).getHost();
            return h == null ? null : h.toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return null;
        }
    }

    private static List<String> nonEmpty(String... values) {
        List<String> out = new ArrayList<>();
        for (String v : values) if (v != null && !v.isBlank()) out.add(v);
        return out;
    }

    private static String lower(String v) {
        return v == null ? "" : v.toLowerCase(Locale.ROOT);
    }

    private static String truncate(String v, int max) {
        return v.length() <= max ? v : v.substring(0, max);
    }
}
