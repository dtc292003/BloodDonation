package com.example.blooddonation.repository;

import com.example.blooddonation.dto.ReportDtos.*;
import com.example.blooddonation.enums.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.LocalDate;
import java.util.*;

/** Read-only aggregates; no raw personal or laboratory data is returned. */
@Repository
@RequiredArgsConstructor
public class ReportRepository {
    private final NamedParameterJdbcTemplate jdbc;

    // Source of truth for unit scope: event or blood request, NOT the employee recording a donation.
    // HEALTH_SCREENING has exactly one of registration_id / match_id (XOR, unique per source).
    private static final String SCREENING_SOURCE = """
            FROM health_screening h
            LEFT JOIN event_registration r ON r.registration_id=h.registration_id
            LEFT JOIN donation_event e ON e.event_id=r.event_id
            LEFT JOIN blood_match m ON m.match_id=h.match_id
            LEFT JOIN blood_request b ON b.request_id=m.request_id
            """;
    private static final String SCREENING_SCOPE = """
            AND (:unitId=0 OR COALESCE(e.medical_unit_id,b.medical_unit_id)=:unitId)
            """;
    private static final String DONATION_SOURCE = SCREENING_SOURCE +
            " JOIN donation_record d ON d.screening_id=h.screening_id ";

    public AdminSnapshot adminSnapshot() {
        var p = new MapSqlParameterSource();
        return new AdminSnapshot(
                grouped("SELECT r.role_name AS k, COUNT(*) AS n FROM users u JOIN roles r ON r.role_id=u.role_id GROUP BY r.role_name", p, RoleName.values()),
                grouped("SELECT user_status AS k, COUNT(*) AS n FROM users GROUP BY user_status", p, UserStatus.values()),
                grouped("SELECT approval_status AS k, COUNT(*) AS n FROM medical_unit GROUP BY approval_status", p, ApprovalStatus.values()),
                grouped("SELECT medical_unit_status AS k, COUNT(*) AS n FROM medical_unit GROUP BY medical_unit_status", p, MedicalUnitStatus.values()),
                count("SELECT COUNT(*) FROM donor_profile", p));
    }

    public MedicalSnapshot medicalSnapshot(int unitId) {
        if (unitId <= 0) throw new IllegalArgumentException("Invalid medical unit scope");
        var p = new MapSqlParameterSource("unitId", unitId);
        return new MedicalSnapshot(grouped("""
                SELECT employment_status AS k, COUNT(*) AS n FROM employee
                WHERE medical_unit_id=:unitId GROUP BY employment_status
                """, p, EmploymentStatus.values()));
    }

    // unitId=0 is internal ADMIN scope. No request parameter may control this value.
    public PeriodSummary period(int unitId, LocalDate from, LocalDate to) {
        if (unitId < 0) throw new IllegalArgumentException("Invalid report scope");
        var p = new MapSqlParameterSource()
                .addValue("unitId", unitId)
                .addValue("start", from.atStartOfDay(), Types.TIMESTAMP)
                .addValue("end", to.plusDays(1).atStartOfDay(), Types.TIMESTAMP);
        var events = grouped("""
                SELECT event_status AS k, COUNT(*) AS n FROM donation_event
                WHERE start_date_time>=:start AND start_date_time<:end
                  AND (:unitId=0 OR medical_unit_id=:unitId) GROUP BY event_status
                """, p, EventStatus.values());
        var approvals = grouped("""
                SELECT approval_status AS k, COUNT(*) AS n FROM donation_event
                WHERE start_date_time>=:start AND start_date_time<:end
                  AND (:unitId=0 OR medical_unit_id=:unitId) GROUP BY approval_status
                """, p, EventApprovalStatus.values());
        var registrations = grouped("""
                SELECT r.registration_status AS k, COUNT(*) AS n FROM event_registration r
                JOIN donation_event e ON e.event_id=r.event_id
                WHERE r.registered_at>=:start AND r.registered_at<:end
                  AND (:unitId=0 OR e.medical_unit_id=:unitId) GROUP BY r.registration_status
                """, p, EventRegistrationStatus.values());
        long checkIns = count("""
                SELECT COUNT(*) FROM event_registration r JOIN donation_event e ON e.event_id=r.event_id
                WHERE r.checked_in_at>=:start AND r.checked_in_at<:end
                  AND r.registration_status='CHECKED_IN' AND (:unitId=0 OR e.medical_unit_id=:unitId)
                """, p);
        long screenings = count("SELECT COUNT(*) " + SCREENING_SOURCE + """
                WHERE h.screening_date>=:start AND h.screening_date<:end
                """ + SCREENING_SCOPE, p);
        var requests = grouped("""
                SELECT request_status AS k, COUNT(*) AS n FROM blood_request
                WHERE created_at>=:start AND created_at<:end
                  AND (:unitId=0 OR medical_unit_id=:unitId) GROUP BY request_status
                """, p, BloodRequestStatus.values());
        var matches = grouped("""
                SELECT m.match_status AS k, COUNT(*) AS n FROM blood_match m
                JOIN blood_request b ON b.request_id=m.request_id
                WHERE m.match_date>=:start AND m.match_date<:end
                  AND (:unitId=0 OR b.medical_unit_id=:unitId) GROUP BY m.match_status
                """, p, MatchStatus.values());
        long completedMatches = count("""
                SELECT COUNT(*) FROM blood_match m JOIN blood_request b ON b.request_id=m.request_id
                WHERE m.closed_at>=:start AND m.closed_at<:end AND m.match_status='COMPLETED'
                  AND (:unitId=0 OR b.medical_unit_id=:unitId)
                """, p);
        long publishedTests = count("SELECT COUNT(*) " + DONATION_SOURCE + """
                JOIN blood_test t ON t.donation_id=d.donation_id
                WHERE t.published_at>=:start AND t.published_at<:end
                """ + SCREENING_SCOPE, p);
        var facts = jdbc.query("""
                SELECT DATE(d.finished_at) AS day_key, d.donation_type AS type_key,
                       CASE WHEN h.registration_id IS NOT NULL THEN 'EVENT' ELSE 'MATCH' END AS source_key,
                       COUNT(*) AS n, COALESCE(SUM(d.volume_ml),0) AS ml
                """ + DONATION_SOURCE + """
                WHERE d.donation_status='COMPLETED' AND d.finished_at>=:start AND d.finished_at<:end
                """ + SCREENING_SCOPE + " GROUP BY day_key, type_key, source_key ORDER BY day_key", p,
                (rs, row) -> new DonationFact(rs.getDate("day_key").toLocalDate(), rs.getString("type_key"),
                        rs.getString("source_key"), rs.getLong("n"), rs.getLong("ml")));
        var byType = new LinkedHashMap<String, DonationTotal>();
        for (var type : DonationType.values()) byType.put(type.name(), new DonationTotal(0, 0));
        var bySource = new LinkedHashMap<String, DonationTotal>();
        bySource.put("EVENT", new DonationTotal(0, 0));
        bySource.put("MATCH", new DonationTotal(0, 0));
        var byDay = new LinkedHashMap<LocalDate, DonationTotal>();
        for (LocalDate day=from; !day.isAfter(to); day=day.plusDays(1)) byDay.put(day, new DonationTotal(0, 0));
        long completed=0, volume=0;
        for (var fact : facts) {
            completed += fact.count(); volume += fact.ml();
            var value = new DonationTotal(fact.count(), fact.ml());
            byType.merge(fact.type(), value, ReportRepository::add);
            bySource.merge(fact.source(), value, ReportRepository::add);
            byDay.merge(fact.day(), value, ReportRepository::add);
        }
        var daily = byDay.entrySet().stream().map(x -> new DailyDonation(x.getKey(),
                x.getValue().completedDonations(), x.getValue().collectedVolumeMl())).toList();
        return new PeriodSummary(events, approvals, registrations, checkIns, screenings, requests, matches,
                completedMatches, publishedTests, completed, volume, byType, bySource, daily);
    }

    private static DonationTotal add(DonationTotal a, DonationTotal b) {
        return new DonationTotal(a.completedDonations()+b.completedDonations(), a.collectedVolumeMl()+b.collectedVolumeMl());
    }
    private record DonationFact(LocalDate day, String type, String source, long count, long ml) {}
    private long count(String sql, MapSqlParameterSource p) {
        return Objects.requireNonNull(jdbc.queryForObject(sql, p, Long.class));
    }
    private Map<String, Long> grouped(String sql, MapSqlParameterSource p, Enum<?>[] keys) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (Enum<?> key : keys) result.put(key.name(), 0L);
        jdbc.query(sql, p, (rs, row) -> Map.entry(rs.getString("k"), rs.getLong("n")))
                .forEach(x -> result.put(x.getKey(), x.getValue()));
        return result;
    }
}
