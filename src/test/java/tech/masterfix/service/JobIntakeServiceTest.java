package tech.masterfix.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class JobIntakeServiceTest {

    @Test
    void flattenExposesNestedFieldsWithShortAndLongNames() {
        Map<String, Object> payload = Map.of(
                "lead_id", 123,
                "Customer", Map.of("First Name", "Jane", "phone", "+1 718 555 0101"),
                "location", Map.of("postal_code", "11256", "city", "Brooklyn"));

        Map<String, String> f = JobIntakeService.flatten(payload);

        assertEquals("123", f.get("lead_id"));
        assertEquals("Jane", f.get("first_name"));
        assertEquals("Jane", f.get("customer_first_name"));
        assertEquals("+1 718 555 0101", f.get("phone"));
        assertEquals("11256", f.get("postal_code"));
        assertEquals("11256", f.get("location_postal_code"));
    }

    @Test
    void topLevelValuesWinOverNestedOnes() {
        Map<String, Object> payload = Map.of(
                "phone", "111-111-1111",
                "customer", Map.of("phone", "222-222-2222"));
        assertEquals("111-111-1111", JobIntakeService.flatten(payload).get("phone"));
    }

    @Test
    void extractZipTakesLastFiveDigitNumber() {
        assertEquals("11256", JobIntakeService.extractZip("12345 Ocean Ave, Brooklyn, NY 11256"));
        assertEquals("11256", JobIntakeService.extractZip("45 Ocean Ave, Brooklyn NY 11256-1234"));
        assertNull(JobIntakeService.extractZip("45 Ocean Ave, Brooklyn"));
    }

    @Test
    void sourceIsNormalized() {
        assertEquals("google-lsa", JobIntakeService.normalizeSource("  Google LSA "));
        assertEquals("thumbtack", JobIntakeService.normalizeSource("Thumbtack"));
    }

    @Test
    void zipNormalization() {
        assertEquals("11256", ZipGeoService.normalizeZip("11256-1234"));
        assertNull(ZipGeoService.normalizeZip("AZ1149"));
        assertNull(ZipGeoService.normalizeZip("-"));
    }
}
