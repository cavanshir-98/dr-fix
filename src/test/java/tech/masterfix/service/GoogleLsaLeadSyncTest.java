package tech.masterfix.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GoogleLsaLeadSyncTest {

    private final ObjectMapper om = new ObjectMapper();
    private final GoogleLsaLeadSync.Account philly = new GoogleLsaLeadSync.Account("1234567890", "19114");

    private JsonNode lead(String json) throws Exception {
        return om.readTree(json);
    }

    @Test
    void parsesAccountsWithDashesAndZip() {
        List<GoogleLsaLeadSync.Account> a = GoogleLsaLeadSync.parseAccounts("123-456-7890:19114, 987-654-3210:32653");
        assertEquals(2, a.size());
        assertEquals("1234567890", a.get(0).customerId());
        assertEquals("19114", a.get(0).defaultZip());
        assertEquals("32653", a.get(1).defaultZip());
        assertTrue(GoogleLsaLeadSync.parseAccounts("").isEmpty());
    }

    @Test
    void phoneLeadUsesAccountZip() throws Exception {
        Map<String, Object> p = GoogleLsaLeadSync.toPayload(philly, lead("""
                {"id":"555","leadType":"PHONE_CALL","leadStatus":"NEW",
                 "contactDetails":{"phoneNumber":"+12155550100","consumerName":"John"}}"""), null);
        assertEquals("555", p.get("lead_id"));
        assertEquals("+12155550100", p.get("phone"));
        assertEquals("19114", p.get("zip"));
        assertEquals("Appliance repair", p.get("service"));
        assertTrue(p.get("source_detail").toString().contains("PHONE_CALL"));
    }

    @Test
    void messageZipAndApplianceWin() throws Exception {
        Map<String, Object> p = GoogleLsaLeadSync.toPayload(philly, lead("""
                {"id":"556","leadType":"MESSAGE","leadStatus":"NEW","contactDetails":{}}"""),
                "My fridge stopped cooling, I live in 19154");
        assertEquals("19154", p.get("zip"));
        assertEquals("Refrigerator", p.get("service"));
        assertEquals("-", p.get("phone"));
        assertTrue(p.get("description").toString().contains("Google LSA inbox"));
    }
}
