package com.example.blooddonation.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class ReportDtos {
    private ReportDtos() {}

    public record DonationTotal(long completedDonations, long collectedVolumeMl) {}
    public record DailyDonation(LocalDate date, long completedDonations, long collectedVolumeMl) {}
    public record AdminSnapshot(Map<String, Long> accountsByRole,
                                Map<String, Long> accountsByStatus,
                                Map<String, Long> medicalUnitsByApproval,
                                Map<String, Long> medicalUnitsByStatus,
                                long donorProfiles) {}
    public record MedicalSnapshot(Map<String, Long> employeesByStatus) {}
    public record PeriodSummary(Map<String, Long> eventsByStatus,
                                Map<String, Long> eventsByApproval,
                                Map<String, Long> registrationsByStatus,
                                long checkIns,
                                long screenings,
                                Map<String, Long> requestsByStatus,
                                Map<String, Long> matchesByStatus,
                                long completedMatches,
                                long publishedBloodTests,
                                long completedDonations,
                                long collectedVolumeMl,
                                Map<String, DonationTotal> donationsByType,
                                Map<String, DonationTotal> donationsBySource,
                                List<DailyDonation> dailyDonations) {}
    // Chỉ một trong hai snapshot có giá trị. medicalUnitId = null với ADMIN.
    public record Dashboard(String scope, Integer medicalUnitId,
                            LocalDate from, LocalDate to, String timezone,
                            AdminSnapshot adminSnapshot, MedicalSnapshot medicalSnapshot,
                            PeriodSummary period) {}
}
