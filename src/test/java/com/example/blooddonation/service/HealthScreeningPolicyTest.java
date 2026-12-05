package com.example.blooddonation.service;

import com.example.blooddonation.enums.ScreeningConclusion;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import static com.example.blooddonation.enums.ScreeningConclusion.*;
import static org.junit.jupiter.api.Assertions.*;

class HealthScreeningPolicyTest {
    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 5, 9, 0);
    private static final LocalDateTime END = AT.plusHours(2);

    private void validate(ScreeningConclusion conclusion, LocalDateTime validUntil, LocalDate deferralUntil) {
        HealthScreeningPolicy.validateResult(AT, null, null, null, null,
                conclusion, validUntil, deferralUntil);
    }

    @Test void acceptsRegistrationOnly() {
        assertDoesNotThrow(() -> HealthScreeningPolicy.validateSource(true, false, true));
    }
    @Test void acceptsMatchOnly() {
        assertDoesNotThrow(() -> HealthScreeningPolicy.validateSource(false, true, true));
    }
    @Test void rejectsBothSources() {
        assertThrows(IllegalArgumentException.class, () -> HealthScreeningPolicy.validateSource(true, true, true));
    }
    @Test void rejectsNoSource() {
        assertThrows(IllegalArgumentException.class, () -> HealthScreeningPolicy.validateSource(false, false, true));
    }
    @Test void rejectsMissingEmployee() {
        assertThrows(IllegalArgumentException.class, () -> HealthScreeningPolicy.validateSource(true, false, false));
    }
    @Test void acceptsEligibleWithExpiry() {
        assertDoesNotThrow(() -> validate(ELIGIBLE, END, null));
    }
    @Test void rejectsMissingExpiry() {
        assertThrows(IllegalArgumentException.class, () -> validate(ELIGIBLE, null, null));
    }
    @Test void rejectsExpiryNotAfterScreening() {
        assertThrows(IllegalArgumentException.class, () -> validate(ELIGIBLE, AT, null));
        assertThrows(IllegalArgumentException.class, () -> validate(ELIGIBLE, AT.minusSeconds(1), null));
    }
    @Test void acceptsDeferredWithOrWithoutDate() {
        assertDoesNotThrow(() -> validate(DEFERRED, null, AT.toLocalDate().plusDays(1)));
        assertDoesNotThrow(() -> validate(DEFERRED, null, null));
    }
    @Test void rejectsDeferralBeforeScreening() {
        assertThrows(IllegalArgumentException.class, () -> validate(DEFERRED, null, AT.toLocalDate().minusDays(1)));
    }
    @Test void acceptsIneligibleWithoutExpiry() {
        assertDoesNotThrow(() -> validate(INELIGIBLE, null, null));
    }
    @Test void rejectsExpiryForNonEligible() {
        assertThrows(IllegalArgumentException.class, () -> validate(DEFERRED, END, null));
        assertThrows(IllegalArgumentException.class, () -> validate(INELIGIBLE, END, null));
    }
    @Test void rejectsDeferralForNonDeferred() {
        assertThrows(IllegalArgumentException.class, () -> validate(ELIGIBLE, END, AT.toLocalDate().plusDays(1)));
        assertThrows(IllegalArgumentException.class, () -> validate(INELIGIBLE, null, AT.toLocalDate().plusDays(1)));
    }
    @Test void rejectsMissingRequiredData() {
        assertThrows(IllegalArgumentException.class, () -> validate(null, null, null));
        assertThrows(IllegalArgumentException.class, () -> HealthScreeningPolicy.validateResult(null, null, null, null, null, INELIGIBLE, null, null));
    }
    @Test void validatesNumericStorageNotMedicalEligibility() {
        assertDoesNotThrow(() -> HealthScreeningPolicy.validateResult(AT, new BigDecimal("58.50"), "120/80", 75, new BigDecimal("13.50"), ELIGIBLE, END, null));
        for (String bad : new String[]{"0", "-1", "1000", "58.501"}) {
            assertThrows(IllegalArgumentException.class, () -> HealthScreeningPolicy.validateResult(AT, new BigDecimal(bad), null, null, null, ELIGIBLE, END, null));
        }
        assertThrows(IllegalArgumentException.class, () -> HealthScreeningPolicy.validateResult(AT, null, null, 0, null, ELIGIBLE, END, null));
        assertThrows(IllegalArgumentException.class, () -> HealthScreeningPolicy.validateResult(AT, null, null, null, new BigDecimal("-1"), ELIGIBLE, END, null));
    }
    @Test void rejectsInvalidPressureStorage() {
        assertThrows(IllegalArgumentException.class, () -> HealthScreeningPolicy.validateResult(AT, null, " ", null, null, ELIGIBLE, END, null));
        assertThrows(IllegalArgumentException.class, () -> HealthScreeningPolicy.validateResult(AT, null, "a".repeat(31), null, null, ELIGIBLE, END, null));
    }
    @Test void checksTimeBoundaries() {
        assertTrue(HealthScreeningPolicy.isEligibleAt(ELIGIBLE, AT, END, AT));
        assertTrue(HealthScreeningPolicy.isEligibleAt(ELIGIBLE, AT, END, END.minusSeconds(1)));
        assertFalse(HealthScreeningPolicy.isEligibleAt(ELIGIBLE, AT, END, AT.minusSeconds(1)));
        assertFalse(HealthScreeningPolicy.isEligibleAt(ELIGIBLE, AT, END, END));
        assertFalse(HealthScreeningPolicy.isEligibleAt(ELIGIBLE, AT, END, END.plusSeconds(1)));
    }
    @Test void nonEligibleOrMissingDatesNeverAllowsDonationByTime() {
        assertFalse(HealthScreeningPolicy.isEligibleAt(DEFERRED, AT, END, AT));
        assertFalse(HealthScreeningPolicy.isEligibleAt(INELIGIBLE, AT, END, AT));
        assertFalse(HealthScreeningPolicy.isEligibleAt(ELIGIBLE, AT, null, AT));
        assertFalse(HealthScreeningPolicy.isEligibleAt(ELIGIBLE, AT, AT, AT));
        assertFalse(HealthScreeningPolicy.isEligibleAt(ELIGIBLE, AT, END, null));
    }
}