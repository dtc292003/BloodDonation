package com.example.blooddonation.service;

import com.example.blooddonation.dto.CreateDonationEventRequest;
import com.example.blooddonation.dto.CreateEventRegistrationRequest;
import com.example.blooddonation.dto.CreateEventTimeSlotRequest;
import com.example.blooddonation.dto.EventRegistrationResponse;
import com.example.blooddonation.entity.DonationLocation;
import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.EventRegistrationStatus;
import com.example.blooddonation.enums.LocationStatus;
import com.example.blooddonation.exception.DuplicateResourceException;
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
@EnabledIfEnvironmentVariable(named = "BD_REG_IT", matches = "true")
class EventRegistrationConcurrencyIntegrationTest {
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

    @BeforeEach
    void validateFixtureAccounts() {
        assertEquals("blooddonation_it", jdbc.queryForObject("SELECT DATABASE()", String.class));
        medical = Integer.parseInt(requiredEnv("BD_IT_MEDICAL_USER_ID"));
        donorA = Integer.parseInt(requiredEnv("BD_IT_DONOR_USER_ID_1"));
        donorB = Integer.parseInt(requiredEnv("BD_IT_DONOR_USER_ID_2"));
        assertNotEquals(donorA, donorB, "Cần hai tài khoản USER khác nhau");
        assertEquals(2L, count("""
                SELECT COUNT(DISTINCT d.donor_profile_id)
                FROM users u JOIN citizen c ON c.user_id = u.user_id
                JOIN donor_profile d ON d.citizen_id = c.citizen_id
                JOIN health_profile h ON h.donor_profile_id = d.donor_profile_id
                WHERE u.user_id IN (?, ?) AND u.user_status = 'ACTIVE'
                  AND u.email_verified = 1 AND h.height_cm > 0 AND h.weight_kg > 0
                """, donorA, donorB), "Cần hai USER có hồ sơ người hiến và sức khỏe hợp lệ");
    }

    @Test
    void twoDonorsCompetingForLastSeat() throws Exception {
        Fixture f = fixture(1);
        List<Outcome> outcomes = race(() -> register(donorA, f), () -> register(donorB, f));
        assertEquals(1L, outcomes.stream().filter(o -> o.kind() == Kind.SUCCESS).count());
        Outcome loser = outcomes.stream().filter(o -> o.kind() != Kind.SUCCESS).findFirst().orElseThrow();
        assertEquals(Kind.CONFLICT, loser.kind());
        assertEquals("Khung giờ đã hết chỗ", loser.reason());
        assertEquals(1L, total(f));
        assertEquals(1L, occupied(f));
        assertEquals(1L, pendingWithoutQr(f));
        System.out.println("REG IT PASS: last seat — one committed, one capacity conflict");
    }

    @Test
    void sameDonorConcurrentDuplicate() throws Exception {
        Fixture f = fixture(2); // còn chỗ: lỗi phải là duplicate, không phải full slot.
        List<Outcome> outcomes = race(() -> register(donorA, f), () -> register(donorA, f));
        assertEquals(1L, outcomes.stream().filter(o -> o.kind() == Kind.SUCCESS).count());
        assertEquals(1L, outcomes.stream().filter(o -> o.kind() == Kind.DUPLICATE).count());
        assertEquals(1L, total(f));
        assertEquals(1L, occupied(f));
        assertEquals(1L, pendingWithoutQr(f));
        System.out.println("REG IT PASS: duplicate donor — one registration");
    }

    @Test
    void cancelReleasesSeatAndReregisterReusesRow() {
        Fixture f = fixture(1);
        EventRegistrationResponse first = register(donorA, f);
        assertEquals(EventRegistrationStatus.PENDING, first.registrationStatus());
        assertNull(first.qrCodeToken());
        assertEquals(1L, occupied(f));
        EventRegistrationResponse cancelled = asUser(donorA,
                () -> registrationService.cancelRegistration(first.registrationId()));
        assertEquals(EventRegistrationStatus.CANCELLED, cancelled.registrationStatus());
        assertNotNull(cancelled.cancelledAt());
        assertNull(cancelled.qrCodeToken());
        assertEquals(0L, occupied(f));
        // Người hiến khác có thể lấy chỗ vừa được trả lại.
        EventRegistrationResponse other = register(donorB, f);
        assertEquals(1L, occupied(f));
        asUser(donorB, () -> registrationService.cancelRegistration(other.registrationId()));
        assertEquals(0L, occupied(f));
        EventRegistrationResponse again = register(donorA, f);
        assertEquals(first.registrationId(), again.registrationId());
        assertEquals(EventRegistrationStatus.PENDING, again.registrationStatus());
        assertNull(again.cancelledAt());
        assertNull(again.qrCodeToken());
        assertEquals(2L, total(f)); // A tái sử dụng dòng cũ; B có dòng CANCELLED riêng.
        assertEquals(1L, occupied(f));
        assertEquals(1L, pendingWithoutQr(f));
        System.out.println("REG IT PASS: cancel and re-register — capacity released, same ID reused");
    }

    @Test
    void registrationRacingEventCancellationCannotLeaveActiveRegistration() throws Exception {
        Fixture f = fixture(2);
        // Một đăng ký đã có trước để xác minh cancelEvent hủy cả dữ liệu đang giữ chỗ.
        register(donorA, f);
        List<Outcome> outcomes = race(() -> register(donorB, f),
                () -> asUser(medical, () -> eventService.cancelEvent(f.eventId())));
        Outcome registration = outcomes.get(0);
        assertEquals(Kind.SUCCESS, outcomes.get(1).kind(), "Hủy event phải thành công");
        if (registration.kind() != Kind.SUCCESS) {
            assertEquals(Kind.CONFLICT, registration.kind());
            assertEquals("Sự kiện chưa được phép nhận đăng ký", registration.reason());
        }
        assertEquals("CANCELLED", jdbc.queryForObject(
                "SELECT event_status FROM donation_event WHERE event_id = ?", String.class, f.eventId()));
        assertEquals(0L, occupied(f));
        assertEquals(registration.kind() == Kind.SUCCESS ? 2L : 1L, total(f));
        assertEquals(total(f), count("""
                SELECT COUNT(*) FROM event_registration WHERE event_id = ?
                AND registration_status = 'CANCELLED' AND qr_code_token IS NULL
                AND cancelled_at IS NOT NULL
                """, f.eventId()));
        System.out.println("REG IT PASS: cancel event race — no active registrations remain");
    }

    private Fixture fixture(int capacity) {
        // Mỗi test tạo location/event/slot riêng, không đụng hai lượt đăng ký cũ.
        String name = "IT-reg-" + UUID.randomUUID();
        LocalDateTime start = LocalDate.now(VN).plusDays(120).atTime(8, 0);
        DonationLocation location = new DonationLocation();
        location.setLocationName(name);
        location.setAddress("Địa điểm kiểm thử đăng ký");
        location.setLocationStatus(LocationStatus.ACTIVE);
        int locationId = locationRepo.saveAndFlush(location).getLocationId();
        int eventId = asUser(medical, () -> eventService.createEvent(new CreateDonationEventRequest(
                name, "Fixture registration IT", start, start.plusHours(4), start.minusDays(1),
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

    private long total(Fixture f) {
        return count("SELECT COUNT(*) FROM event_registration WHERE event_id = ?", f.eventId());
    }

    private long occupied(Fixture f) {
        return count("""
                SELECT COUNT(*) FROM event_registration WHERE slot_id = ?
                AND registration_status IN ('PENDING', 'APPROVED', 'CHECKED_IN')
                """, f.slotId());
    }

    private long pendingWithoutQr(Fixture f) {
        return count("""
                SELECT COUNT(*) FROM event_registration WHERE slot_id = ?
                AND registration_status = 'PENDING' AND qr_code_token IS NULL
                """, f.slotId());
    }

    private long count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Long.class, args);
    }

    private List<Outcome> race(Supplier<?> first, Supplier<?> second) throws Exception {
        CyclicBarrier gate = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Outcome> a = pool.submit(() -> attempt(first, gate));
            Future<Outcome> b = pool.submit(() -> attempt(second, gate));
            return List.of(a.get(60, TimeUnit.SECONDS), b.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS), "Worker chưa kết thúc");
        }
    }

    private Outcome attempt(Supplier<?> operation, CyclicBarrier gate) throws Exception {
        gate.await(15, TimeUnit.SECONDS);
        try {
            operation.get(); // Spring proxy: mỗi thread có transaction độc lập.
            return new Outcome(Kind.SUCCESS, null);
        } catch (DuplicateResourceException ex) {
            return new Outcome(Kind.DUPLICATE, ex.getMessage());
        } catch (ResponseStatusException ex) {
            if (ex.getStatusCode().value() != 409) throw ex;
            return new Outcome(Kind.CONFLICT, ex.getReason());
        } finally {
            SecurityContextHolder.clearContext();
        }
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

    private enum Kind { SUCCESS, DUPLICATE, CONFLICT }
    private record Outcome(Kind kind, String reason) {}
    private record Fixture(int eventId, int slotId) {}
}