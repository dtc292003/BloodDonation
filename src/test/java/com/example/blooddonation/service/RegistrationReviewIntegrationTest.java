package com.example.blooddonation.service;

import com.example.blooddonation.dto.CreateDonationEventRequest;
import com.example.blooddonation.dto.CheckInRequest;
import com.example.blooddonation.dto.ReviewEventRegistrationRequest;
import com.example.blooddonation.enums.EventRegistrationReviewDecision;
import com.example.blooddonation.dto.CreateEventRegistrationRequest;
import com.example.blooddonation.dto.CreateEventTimeSlotRequest;
import com.example.blooddonation.dto.EventRegistrationResponse;
import com.example.blooddonation.entity.DonationLocation;
import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.EventRegistrationStatus;
import com.example.blooddonation.enums.LocationStatus;
import com.example.blooddonation.repository.DonationLocationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.sql.init.mode=never",
        "spring.flyway.enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BD_REVIEW_IT", matches = "true")
class RegistrationReviewIntegrationTest {
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @DynamicPropertySource
    static void mysqlTestDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () ->
                "jdbc:mysql://localhost:3306/blooddonation_it?serverTimezone=Asia/Ho_Chi_Minh");
        registry.add("spring.datasource.username", () -> requiredEnv("BD_IT_DB_USER"));
        registry.add("spring.datasource.password", () -> requiredEnv("BD_IT_DB_PASSWORD"));
    }

    @Autowired DonationEventService eventService;
    @Autowired EventTimeSlotService slotService;
    @Autowired EventRegistrationService registrationService;
    @Autowired DonationLocationRepository locationRepo;
    @Autowired JdbcTemplate jdbc;

    private int medical;
    private int donorA;
    private int donorB;
    private int staff;
    private int employee;

    @BeforeEach
    void validateFixtureAccounts() {
        assertEquals("blooddonation_it", jdbc.queryForObject("SELECT DATABASE()", String.class));
        medical = Integer.parseInt(requiredEnv("BD_IT_MEDICAL_USER_ID"));
        donorA = Integer.parseInt(requiredEnv("BD_IT_DONOR_USER_ID_1"));
        donorB = Integer.parseInt(requiredEnv("BD_IT_DONOR_USER_ID_2"));
        staff = Integer.parseInt(requiredEnv("BD_IT_STAFF_USER_ID"));
        assertNotEquals(donorA, donorB);
        employee = jdbc.queryForObject("SELECT employee_id FROM employee WHERE user_id = ?", Integer.class, staff);
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM employee e JOIN medical_unit m ON m.medical_unit_id = e.medical_unit_id
                WHERE e.user_id = ? AND m.user_id = ?
                """, staff, medical));
    }

    @Test
    void approvedRegistrationHasPrivateQrAndCanCheckInOnce() {
        Fixture f = fixture(1);
        EventRegistrationResponse pending = register(donorA, f);
        assertEquals(EventRegistrationStatus.PENDING, pending.registrationStatus());
        assertNull(pending.qrCodeToken());
        EventRegistrationResponse approved = approve(pending.registrationId());
        assertEquals(EventRegistrationStatus.APPROVED, approved.registrationStatus());
        assertEquals(employee, approved.reviewedByEmployeeId().intValue());
        assertNotNull(approved.reviewedAt());
        assertNull(approved.qrCodeToken());
        assertEquals(1L, occupied(f));
        var staffList = asUser(staff, () -> registrationService.getRegistrationsByEvent(f.eventId()));
        assertEquals(1, staffList.size());
        assertNull(staffList.get(0).qrCodeToken());
        String qr = ownerQr(pending.registrationId());
        assertStatus(409, () -> scan(qr)); // chưa tới giờ check-in
        moveFixtureIntoCheckInWindow(f);
        var checked = scan(qr);
        assertEquals(EventRegistrationStatus.CHECKED_IN, checked.registrationStatus());
        assertEquals(employee, checked.checkedInByEmployeeId().intValue());
        assertNotNull(checked.checkedInAt());
        assertNull(checked.qrCodeToken());
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM event_registration WHERE registration_id = ?
                AND registration_status = 'CHECKED_IN' AND reviewed_by_employee_id = ?
                AND checked_in_by_employee_id = ? AND reviewed_at IS NOT NULL
                AND checked_in_at IS NOT NULL AND qr_code_token IS NULL
                """, pending.registrationId(), employee, employee));
        assertStatus(404, () -> scan(qr));
        assertEquals(1L, occupied(f));
    }

    @Test
    void rejectionReleasesSeatAndRequiresReason() {
        Fixture f = fixture(1);
        var pending = register(donorA, f);
        assertStatus(400, () -> asUser(staff, () -> registrationService.reviewRegistration(
                pending.registrationId(), new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.REJECTED, " "))));
        assertEquals(1L, occupied(f));
        var rejected = asUser(staff, () -> registrationService.reviewRegistration(
                pending.registrationId(), new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.REJECTED, "Fixture test")));
        assertEquals(EventRegistrationStatus.REJECTED, rejected.registrationStatus());
        assertEquals(employee, rejected.reviewedByEmployeeId().intValue());
        assertEquals("Fixture test", rejected.reviewReason());
        assertNull(rejected.qrCodeToken());
        assertEquals(0L, occupied(f));
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM event_registration WHERE registration_id = ?
                AND registration_status = 'REJECTED' AND reviewed_by_employee_id = ?
                AND reviewed_at IS NOT NULL AND review_reason = 'Fixture test' AND qr_code_token IS NULL
                """, pending.registrationId(), employee));
        assertEquals(EventRegistrationStatus.PENDING, register(donorB, f).registrationStatus());
        assertEquals(1L, occupied(f));
    }

    @Test
    void medicalAndDonorCannotReviewOrCheckIn() {
        Fixture f = fixture(1);
        var pending = register(donorA, f);
        for (int actor : new int[]{medical, donorA}) {
            assertStatus(403, () -> asUser(actor, () -> registrationService.reviewRegistration(
                    pending.registrationId(), new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.APPROVED, null))));
            assertStatus(403, () -> asUser(actor, () -> registrationService.getRegistrationsByEvent(f.eventId())));
        }
        assertEquals(1L, count("SELECT COUNT(*) FROM event_registration WHERE registration_id = ? AND registration_status = 'PENDING'", pending.registrationId()));
        approve(pending.registrationId());
        String qr = ownerQr(pending.registrationId());
        moveFixtureIntoCheckInWindow(f);
        for (int actor : new int[]{medical, donorA}) {
            assertStatus(403, () -> asUser(actor, () -> registrationService.checkIn(new CheckInRequest(qr))));
        }
        assertEquals(1L, count("SELECT COUNT(*) FROM event_registration WHERE registration_id = ? AND registration_status = 'APPROVED' AND checked_in_by_employee_id IS NULL", pending.registrationId()));
    }

    @Test
    void concurrentScansConsumeQrOnlyOnce() throws Exception {
        Fixture f = fixture(1);
        var pending = register(donorA, f);
        approve(pending.registrationId());
        String qr = ownerQr(pending.registrationId());
        moveFixtureIntoCheckInWindow(f);
        CyclicBarrier gate = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> action = () -> {
                gate.await(15, TimeUnit.SECONDS);
                try {
                    assertEquals(EventRegistrationStatus.CHECKED_IN, scan(qr).registrationStatus());
                    return 200;
                } catch (ResponseStatusException ex) {
                    return ex.getStatusCode().value();
                }
            };
            Future<Integer> a = pool.submit(action);
            Future<Integer> b = pool.submit(action);
            var results = List.of(a.get(60, TimeUnit.SECONDS), b.get(60, TimeUnit.SECONDS));
            assertEquals(1L, results.stream().filter(code -> code == 200).count());
            assertEquals(1L, results.stream().filter(code -> code == 404).count());
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS));
        }
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM event_registration WHERE registration_id = ?
                AND registration_status = 'CHECKED_IN' AND checked_in_by_employee_id = ?
                AND checked_in_at IS NOT NULL AND qr_code_token IS NULL
                """, pending.registrationId(), employee));
        assertEquals(1L, occupied(f));
    }

    private EventRegistrationResponse approve(int registrationId) {
        return asUser(staff, () -> registrationService.reviewRegistration(registrationId,
                new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.APPROVED, null)));
    }

    private String ownerQr(int registrationId) {
        var registration = asUser(donorA, registrationService::getMyRegistrations).stream()
                .filter(r -> r.registrationId().equals(registrationId)).findFirst().orElseThrow();
        String qr = registration.qrCodeToken();
        assertNotNull(qr);
        assertFalse(qr.isBlank());
        return qr;
    }

    private EventRegistrationResponse scan(String qr) {
        return asUser(staff, () -> registrationService.checkIn(new CheckInRequest(qr)));
    }

    private void moveFixtureIntoCheckInWindow(Fixture f) {
        // Chỉ chỉnh fixture vừa tạo để mô phỏng thời gian trôi qua, không sửa sự kiện thật.
        LocalDateTime start = LocalDateTime.now(VN).plusMinutes(5);
        assertEquals(1, jdbc.update("""
                UPDATE donation_event SET start_date_time = ?, end_date_time = ?, registration_deadline = ?
                WHERE event_id = ? AND event_name LIKE 'IT-review-%'
                """, start, start.plusHours(1), start.minusMinutes(10), f.eventId()));
        assertEquals(1, jdbc.update("""
                UPDATE event_time_slot SET start_at = ?, end_at = ?
                WHERE slot_id = ? AND event_id = ?
                """, start, start.plusMinutes(45), f.slotId(), f.eventId()));
    }

    private void assertStatus(int status, org.junit.jupiter.api.function.Executable action) {
        var ex = assertThrows(ResponseStatusException.class, action);
        assertEquals(status, ex.getStatusCode().value());
    }

    private long occupied(Fixture f) {
        return count("""
                SELECT COUNT(*) FROM event_registration WHERE slot_id = ?
                AND registration_status IN ('PENDING','APPROVED','CHECKED_IN')
                """, f.slotId());
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private Fixture fixture(int capacity) {
        // Mỗi test tạo location/event/slot riêng, không đụng hai lượt đăng ký cũ.
        String name = "IT-review-" + UUID.randomUUID();
        LocalDateTime start = LocalDate.now(VN).plusDays(120).atTime(8, 0);
        DonationLocation location = new DonationLocation();
        location.setLocationName(name);
        location.setAddress("Địa điểm kiểm thử đăng ký");
        location.setLocationStatus(LocationStatus.ACTIVE);
        int locationId = locationRepo.saveAndFlush(location).getLocationId();
        int eventId = asUser(medical, () -> eventService.createEvent(new CreateDonationEventRequest(
                name, "Fixture review IT", start, start.plusHours(4), start.minusDays(1),
                DonationType.WHOLE_BLOOD, null))).eventId();
        int slotId = asUser(medical, () -> slotService.createSlot(new CreateEventTimeSlotRequest(
                eventId, locationId, start, start.plusHours(1), capacity))).slotId();
        // Chỉ thiết lập fixture test, không kiểm thử quy trình ADMIN duyệt event ở đây.
        assertEquals(1, jdbc.update("""
                UPDATE donation_event SET approval_status = 'APPROVED', event_status = 'OPEN'
                WHERE event_id = ? AND event_name = ?
                  AND approval_status = 'PENDING' AND event_status = 'DRAFT'
                """, eventId, name));
        return new Fixture(eventId, slotId);
    }

    private EventRegistrationResponse register(int userId, Fixture f) {
        return asUser(userId, () -> registrationService.register(
                new CreateEventRegistrationRequest(f.eventId(), f.slotId())));
    }

    private static <T> T asUser(int userId, Supplier<T> action) {
        Jwt jwt = Jwt.withTokenValue("integration-test")
                .header("alg", "none").subject(Integer.toString(userId)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt, List.of()));
        try {
            return action.get();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Thiếu biến " + name);
        return value;
    }

    private record Fixture(int eventId, int slotId) {}
}