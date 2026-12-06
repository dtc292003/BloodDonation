package com.example.blooddonation.service;

import com.example.blooddonation.enums.*;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static com.example.blooddonation.service.DonationCooldownPolicy.*;

class DonationCooldownPolicyTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 5, 10, 0);
    private Assessment assess(List<DonationEvidence> d, List<ScreeningEvidence> s) {
        return evaluate(DonorStatus.AVAILABLE, null, null, d, s, NOW);
    }
    @Test void noHistory() {
        var a = assess(List.of(), List.of());
        assertEquals(DonorStatus.AVAILABLE, a.officialStatus());
        assertTrue(a.meetsMinimumInterval());
        assertNull(a.lastDonationDate());
        assertNull(a.nextEligibleDate());
    }
    @Test void wholeBloodBeforeBoundary() {
        var a = assess(List.of(new DonationEvidence(NOW.minusDays(84).plusMinutes(1), DonationType.WHOLE_BLOOD)), List.of());
        assertEquals(DonorStatus.COOLDOWN, a.officialStatus());
        assertFalse(a.meetsMinimumInterval());
        assertEquals(NOW.plusMinutes(1), a.nextAllowedAt());
    }
    @Test void wholeBloodAtBoundary() {
        var a = assess(List.of(new DonationEvidence(NOW.minusDays(84), DonationType.WHOLE_BLOOD)), List.of());
        assertEquals(DonorStatus.AVAILABLE, a.officialStatus());
        assertTrue(a.meetsMinimumInterval());
    }
    @Test void plateletsUse21Days() {
        var a = assess(List.of(new DonationEvidence(NOW.minusDays(14), DonationType.PLATELETS)), List.of());
        assertFalse(a.meetsMinimumInterval());
        assertEquals(NOW.plusDays(7), a.nextAllowedAt());
    }
    @Test void plateletBoundary() {
        assertTrue(assess(List.of(new DonationEvidence(NOW.minusDays(21), DonationType.PLATELETS)), List.of()).meetsMinimumInterval());
    }
    @Test void olderRecordCanHaveLaterBound() {
        var a = assess(List.of(new DonationEvidence(NOW.minusDays(25), DonationType.PLATELETS),
                new DonationEvidence(NOW.minusDays(30), DonationType.WHOLE_BLOOD)), List.of());
        assertEquals(NOW.plusDays(54), a.nextAllowedAt());
        assertEquals(DonationType.PLATELETS, a.lastDonationType());
    }
    @Test void unsupportedTypesNeedReview() {
        for (DonationType t : List.of(DonationType.PLASMA, DonationType.OTHER)) {
            var a = assess(List.of(new DonationEvidence(NOW.minusDays(30), t)), List.of());
            assertEquals(DonorStatus.BLOCKED, a.officialStatus());
            assertTrue(a.requiresMedicalReview());
            assertFalse(a.meetsMinimumInterval());
            assertNull(a.nextEligibleDate());
        }
    }
    @Test void invalidConfirmedRecordNeedsReview() {
        for (DonationEvidence d : List.of(new DonationEvidence(NOW.plusDays(1), DonationType.WHOLE_BLOOD),
                new DonationEvidence(null, DonationType.PLATELETS), new DonationEvidence(NOW, null))) {
            assertTrue(assess(List.of(d), List.of()).requiresMedicalReview());
        }
    }
    @Test void recentSelfReportDoesNotCreateOfficialDates() {
        LocalDate d = NOW.toLocalDate().minusDays(10);
        var a = evaluate(DonorStatus.AVAILABLE, d, DonationType.WHOLE_BLOOD, List.of(), List.of(), NOW);
        assertEquals(DonorStatus.AVAILABLE, a.officialStatus());
        assertNull(a.lastDonationDate());
        assertNull(a.nextEligibleDate());
        assertEquals(d.plusDays(85).atStartOfDay(), a.nextAllowedAt());
        assertFalse(a.meetsMinimumInterval());
    }
    @Test void confirmedSameDateAvoidsDuplicateSelfReportBound() {
        LocalDateTime d = NOW.minusDays(84);
        var a = evaluate(DonorStatus.AVAILABLE, d.toLocalDate(), DonationType.WHOLE_BLOOD,
                List.of(new DonationEvidence(d, DonationType.WHOLE_BLOOD)), List.of(), NOW);
        assertTrue(a.meetsMinimumInterval());
        assertEquals(NOW, a.nextAllowedAt());
    }
    @Test void unknownSelfReportNeedsReviewWithoutPersistedBlock() {
        var a = evaluate(DonorStatus.AVAILABLE, NOW.toLocalDate(), DonationType.OTHER, List.of(), List.of(), NOW);
        assertEquals(DonorStatus.AVAILABLE, a.officialStatus());
        assertTrue(a.requiresMedicalReview());
        assertFalse(a.meetsMinimumInterval());
    }
    @Test void partialOrFutureSelfReportNeedsReview() {
        assertTrue(evaluate(DonorStatus.AVAILABLE, NOW.toLocalDate(), null, List.of(), List.of(), NOW).requiresMedicalReview());
        assertTrue(evaluate(DonorStatus.AVAILABLE, NOW.toLocalDate().plusDays(1), DonationType.WHOLE_BLOOD, List.of(), List.of(), NOW).requiresMedicalReview());
    }
    @Test void timedDeferralIsInclusive() {
        var a = assess(List.of(), List.of(new ScreeningEvidence(NOW.minusDays(1), ScreeningConclusion.DEFERRED, NOW.toLocalDate())));
        assertEquals(DonorStatus.COOLDOWN, a.officialStatus());
        assertEquals(NOW.toLocalDate().plusDays(1).atStartOfDay(), a.nextAllowedAt());
    }
    @Test void expiredDeferralAllowsInterval() {
        var a = assess(List.of(), List.of(new ScreeningEvidence(NOW.minusDays(3), ScreeningConclusion.DEFERRED, NOW.toLocalDate().minusDays(1))));
        assertTrue(a.meetsMinimumInterval());
        assertEquals(DonorStatus.AVAILABLE, a.officialStatus());
    }
    @Test void deferralAndDonationUseMaximum() {
        var a = assess(List.of(new DonationEvidence(NOW.minusDays(80), DonationType.WHOLE_BLOOD)),
                List.of(new ScreeningEvidence(NOW.minusDays(1), ScreeningConclusion.DEFERRED, NOW.toLocalDate().plusDays(6))));
        assertEquals(NOW.toLocalDate().plusDays(7).atStartOfDay(), a.nextAllowedAt());
    }
    @Test void indefiniteDeferralOrIneligibleNeedsReview() {
        for (ScreeningConclusion c : List.of(ScreeningConclusion.DEFERRED, ScreeningConclusion.INELIGIBLE)) {
            assertEquals(DonorStatus.BLOCKED, assess(List.of(), List.of(new ScreeningEvidence(NOW.minusDays(1), c, null))).officialStatus());
        }
    }
    @Test void eligibleDoesNotOverrideOtherRestrictions() {
        var a = assess(List.of(new DonationEvidence(NOW.minusDays(2), DonationType.WHOLE_BLOOD)),
                List.of(new ScreeningEvidence(NOW, ScreeningConclusion.ELIGIBLE, null)));
        assertEquals(DonorStatus.COOLDOWN, a.officialStatus());
    }
    @Test void existingBlockIsNotAutomaticallyCleared() {
        var a = evaluate(DonorStatus.BLOCKED, null, null, List.of(), List.of(), NOW);
        assertEquals(DonorStatus.BLOCKED, a.officialStatus());
        assertTrue(a.requiresMedicalReview());
    }
    @Test void missingStatusRequiresReview() {
        assertTrue(evaluate(null, null, null, List.of(), List.of(), NOW).requiresMedicalReview());
    }
}