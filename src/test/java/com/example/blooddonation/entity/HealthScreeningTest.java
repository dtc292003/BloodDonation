package com.example.blooddonation.entity;

import com.example.blooddonation.enums.ScreeningConclusion;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import static org.junit.jupiter.api.Assertions.*;

class HealthScreeningTest {
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 5, 9, 0);

    private HealthScreening screening() {
        HealthScreening result = new HealthScreening();
        result.setEmployee(new Employee());
        result.setScreeningDate(AT);
        result.setScreeningConclusion(ScreeningConclusion.ELIGIBLE);
        result.setValidUntil(AT.plusHours(1));
        return result;
    }

    @Test void acceptsRegistrationSource() {
        HealthScreening result = screening();
        result.setRegistration(new EventRegistration());
        assertDoesNotThrow(result::validate);
        assertTrue(result.isEligibleAt(AT));
    }
    @Test void acceptsMatchSource() {
        HealthScreening result = screening();
        result.setMatch(new Match());
        assertDoesNotThrow(result::validate);
    }
    @Test void rejectsBothSourcesAtLifecycleCallback() {
        HealthScreening result = screening();
        result.setRegistration(new EventRegistration());
        result.setMatch(new Match());
        assertThrows(IllegalArgumentException.class, result::validateBeforeWrite);
    }
    @Test void rejectsMissingEmployeeAtLifecycleCallback() {
        HealthScreening result = screening();
        result.setMatch(new Match());
        result.setEmployee(null);
        assertThrows(IllegalArgumentException.class, result::validateBeforeWrite);
    }
}