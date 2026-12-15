package tech.masterfix.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ChannelAttributionTest {

    private static String source(Map<String, String> a) {
        return ChannelAttribution.classify(a).source();
    }

    @Test
    void googleAdsClick() {
        assertEquals("google-ads", source(Map.of("gclid", "abc")));
        assertEquals("google-ads", source(Map.of("utm_source", "google", "utm_medium", "cpc")));
    }

    @Test
    void googleBusinessProfileLink() {
        assertEquals("google-business", source(Map.of("utm_source", "google", "utm_medium", "gbp")));
        assertEquals("google-business", source(Map.of("utm_source", "google", "utm_medium", "organic", "utm_campaign", "maps")));
    }

    @Test
    void googleOrganicSearchByReferrer() {
        assertEquals("google", source(Map.of("referrer", "https://www.google.com/")));
    }

    @Test
    void socialAndDirectories() {
        assertEquals("facebook", source(Map.of("fbclid", "x")));
        assertEquals("facebook", source(Map.of("referrer", "https://l.facebook.com/l.php?u=x")));
        assertEquals("yelp", source(Map.of("referrer", "https://www.yelp.com/biz/drfix")));
        assertEquals("instagram", source(Map.of("utm_source", "ig")));
    }

    @Test
    void unknownSiteKeepsItsDomain() {
        ChannelAttribution.Channel c = ChannelAttribution.classify(Map.of("referrer", "https://www.best-repair-directory.com/ny", "landing", "/"));
        assertEquals("best-repair-directory.com", c.source());
        assertTrue(c.detail().contains("from www.best-repair-directory.com"));
    }

    @Test
    void directVisitIsWebsite() {
        assertEquals("website", source(Map.of()));
        assertEquals("website", source(null));
    }

    @Test
    void googleLeadFormIsUnpacked() {
        Map<String, Object> payload = Map.of(
                "lead_id", "L1", "google_key", "secret", "form_id", 99, "is_test", false,
                "user_column_data", List.of(
                        Map.of("column_id", "FULL_NAME", "string_value", "Jane Doe"),
                        Map.of("column_id", "PHONE_NUMBER", "string_value", "+17185550101"),
                        Map.of("column_id", "POSTAL_CODE", "string_value", "11256"),
                        Map.of("column_name", "Which appliance?", "string_value", "Refrigerator")));

        Map<String, Object> out = JobIntakeService.unpackGoogleLeadForm(payload);

        assertEquals("Jane Doe", out.get("full_name"));
        assertEquals("+17185550101", out.get("phone_number"));
        assertEquals("11256", out.get("postal_code"));
        assertEquals("Refrigerator", out.get("service"));
        assertFalse(out.containsKey("google_key"), "secret must not be stored");
    }
}
