package tech.masterfix.service;

import org.junit.jupiter.api.Test;
import tech.masterfix.model.Technician;

import static org.junit.jupiter.api.Assertions.*;

class TechnicianSkillTest {

    private static Technician tech(String skills) {
        Technician t = new Technician();
        t.setSkills(skills);
        return t;
    }

    @Test
    void dishwasherSkillDoesNotMatchWasherJob() {
        assertFalse(TechnicianService.hasSkill(tech("Refrigerator, Dishwasher, Oven"), "Washer"));
    }

    @Test
    void wholeWordMatches() {
        Technician t = tech("Refrigerator, Dishwasher, Oven");
        assertTrue(TechnicianService.hasSkill(t, "Dishwasher"));
        assertTrue(TechnicianService.hasSkill(t, "Commercial Refrigerator"));
        assertTrue(TechnicianService.hasSkill(t, "Refrigerator, Washer"));   // multi-appliance booking
        assertFalse(TechnicianService.hasSkill(t, "Microwave"));
    }

    @Test
    void noSkillsMeansEverything() {
        assertTrue(TechnicianService.hasSkill(tech(null), "Washer"));
        assertTrue(TechnicianService.hasSkill(tech(""), "Washer"));
    }
}
