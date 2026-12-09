package com.example.blooddonation.service;

import com.example.blooddonation.dto.MedicalWorkflowDtos.*;
import com.example.blooddonation.enums.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;
import static com.example.blooddonation.enums.BloodTestResult.*;

class MedicalWorkflowPolicyTest {
    @Test void completedRequiresPositiveVolume() {
        assertDoesNotThrow(() -> MedicalWorkflowPolicy.finish(new FinishDonationRequest(DonationStatus.COMPLETED,350,null,null,null)));
        assertThrows(IllegalArgumentException.class,() -> MedicalWorkflowPolicy.finish(new FinishDonationRequest(DonationStatus.COMPLETED,0,null,null,null)));
        assertThrows(IllegalArgumentException.class,() -> MedicalWorkflowPolicy.finish(new FinishDonationRequest(DonationStatus.COMPLETED,null,null,null,null)));
    }
    @Test void abortedRequiresReason() {
        assertDoesNotThrow(() -> MedicalWorkflowPolicy.finish(new FinishDonationRequest(DonationStatus.ABORTED,0,null,"Dừng theo chỉ định",null)));
        assertThrows(IllegalArgumentException.class,() -> MedicalWorkflowPolicy.finish(new FinishDonationRequest(DonationStatus.ABORTED,null,null," ",null)));
    }
    @Test void noReopenOrContradictoryOutcome() {
        assertThrows(IllegalArgumentException.class,() -> MedicalWorkflowPolicy.finish(new FinishDonationRequest(DonationStatus.IN_PROGRESS,null,null,null,null)));
        assertThrows(IllegalArgumentException.class,() -> MedicalWorkflowPolicy.finish(new FinishDonationRequest(DonationStatus.COMPLETED,350,null,"Dừng",null)));
        assertThrows(IllegalArgumentException.class,() -> MedicalWorkflowPolicy.finish(new FinishDonationRequest(DonationStatus.ABORTED,-1,null,"Dừng",null)));
    }
    @Test void abortedUnknownOrPositiveVolumeNeedsReview() {
        assertTrue(MedicalWorkflowPolicy.requiresReviewAfterAbort(null));
        assertTrue(MedicalWorkflowPolicy.requiresReviewAfterAbort(20));
        assertFalse(MedicalWorkflowPolicy.requiresReviewAfterAbort(0));
    }
    @Test void normalizesOnlySupportedBloodType() {
        assertEquals("AB+",MedicalWorkflowPolicy.bloodType(" ab+ "));
        assertNull(MedicalWorkflowPolicy.bloodType(null));
        assertThrows(IllegalArgumentException.class,() -> MedicalWorkflowPolicy.bloodType("AB"));
    }
    @Test void testConclusionIsNotAutomaticallyDerived() {
        assertDoesNotThrow(() -> MedicalWorkflowPolicy.test(new BloodTestRequest(null,null,NOT_TESTED,NOT_TESTED,NOT_TESTED,NOT_TESTED,BloodTestConclusion.PENDING_REVIEW,null)));
        assertDoesNotThrow(() -> MedicalWorkflowPolicy.test(new BloodTestRequest(null,null,NEGATIVE,NEGATIVE,NEGATIVE,NEGATIVE,BloodTestConclusion.QUALIFIED,null)));
        assertThrows(IllegalArgumentException.class,() -> MedicalWorkflowPolicy.test(new BloodTestRequest(null,null,POSITIVE,NEGATIVE,NEGATIVE,NEGATIVE,BloodTestConclusion.QUALIFIED,null)));
        assertThrows(IllegalArgumentException.class,() -> MedicalWorkflowPolicy.test(new BloodTestRequest(null,null,NOT_TESTED,NEGATIVE,NEGATIVE,NEGATIVE,BloodTestConclusion.QUALIFIED,null)));
    }
    @Test void rejectsMissingResultAndInvalidDecimal() {
        assertThrows(IllegalArgumentException.class,() -> MedicalWorkflowPolicy.test(new BloodTestRequest(null,null,null,NEGATIVE,NEGATIVE,NEGATIVE,BloodTestConclusion.PENDING_REVIEW,null)));
        assertThrows(IllegalArgumentException.class,() -> MedicalWorkflowPolicy.test(new BloodTestRequest(new BigDecimal("1000"),null,NEGATIVE,NEGATIVE,NEGATIVE,NEGATIVE,BloodTestConclusion.PENDING_REVIEW,null)));
    }
}