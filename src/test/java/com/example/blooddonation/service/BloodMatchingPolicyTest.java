package com.example.blooddonation.service;
import com.example.blooddonation.enums.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class BloodMatchingPolicyTest {
    @Test void acceptsDirectionalRbcDiscovery(){assertTrue(BloodMatchingPolicy.compatible("O-","AB+",DonationType.WHOLE_BLOOD));assertFalse(BloodMatchingPolicy.compatible("AB+","O-",DonationType.WHOLE_BLOOD));}
    @Test void rejectsIncompatibleAboAndRh(){assertFalse(BloodMatchingPolicy.compatible("B+","A+",DonationType.WHOLE_BLOOD));assertFalse(BloodMatchingPolicy.compatible("O+","A-",DonationType.WHOLE_BLOOD));}
    @Test void plateletExactFilter(){assertTrue(BloodMatchingPolicy.compatible("A+","A+",DonationType.PLATELETS));assertFalse(BloodMatchingPolicy.compatible("O-","A+",DonationType.PLATELETS));}
    @Test void unknownOrUnsupportedNeverMatches(){assertFalse(BloodMatchingPolicy.compatible(null,"A+",DonationType.WHOLE_BLOOD));assertFalse(BloodMatchingPolicy.compatible("A+","A+",DonationType.PLASMA));}
    @Test void normalizesValidType(){assertEquals("AB-",BloodMatchingPolicy.normalize(" ab- "));assertThrows(IllegalArgumentException.class,()->BloodMatchingPolicy.normalize("AB"));}
    @Test void activeStatuses(){assertTrue(BloodMatchingPolicy.active(MatchStatus.PENDING));assertTrue(BloodMatchingPolicy.active(MatchStatus.ACCEPTED));assertFalse(BloodMatchingPolicy.active(MatchStatus.COMPLETED));}
}