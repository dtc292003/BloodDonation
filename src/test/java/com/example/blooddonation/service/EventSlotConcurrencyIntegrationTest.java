package com.example.blooddonation.service;

import com.example.blooddonation.dto.CreateDonationEventRequest;
import com.example.blooddonation.dto.CreateEventTimeSlotRequest;
import com.example.blooddonation.entity.DonationLocation;
import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.LocationStatus;
import com.example.blooddonation.repository.DonationLocationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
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

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.sql.init.mode=never",
        "spring.flyway.enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BD_SLOT_IT", matches = "true")
class EventSlotConcurrencyIntegrationTest {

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
    @Autowired DonationLocationRepository locationRepo;
    @Autowired JdbcTemplate jdbc;

    @Test
    void twoEventsCompetingForSameLocationAndDayOnlyOneCanCommit() throws Exception {
        assertEquals("blooddonation_it", jdbc.queryForObject("SELECT DATABASE()", String.class),
                "Chỉ được chạy trên schema kiểm thử riêng");

        int medical1 = Integer.parseInt(requiredEnv("BD_IT_MEDICAL_USER_ID"));
        String other = System.getenv("BD_IT_MEDICAL_USER_ID_2");
        int medical2 = other == null || other.isBlank() ? medical1 : Integer.parseInt(other);

        String tag = "IT-slot-" + UUID.randomUUID();
        LocalDate day = LocalDate.now(VN).plusDays(30);
        LocalDateTime start = day.atTime(7, 0);
        LocalDateTime end = day.atTime(12, 0);
        LocalDateTime deadline = day.minusDays(1).atTime(18, 0);

        DonationLocation location = new DonationLocation();
        location.setLocationName(tag);
        location.setAddress("Địa điểm kiểm thử tích hợp");
        location.setLocationStatus(LocationStatus.ACTIVE);
        Integer locationId = locationRepo.saveAndFlush(location).getLocationId();

        Integer event1 = createEvent(medical1, tag + "-A", start, end, deadline);
        Integer event2 = createEvent(medical2, tag + "-B", start, end, deadline);
        assertNotEquals(event1, event2);

        // Hai khoảng giờ liền nhau, không overlap, nhưng khác event và cùng location/day.
        CreateEventTimeSlotRequest request1 = new CreateEventTimeSlotRequest(
                event1, locationId, start, start.plusHours(1), 20);
        CreateEventTimeSlotRequest request2 = new CreateEventTimeSlotRequest(
                event2, locationId, start.plusHours(1), start.plusHours(2), 20);

        CyclicBarrier gate = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Outcome a;
        Outcome b;
        try {
            Future<Outcome> first = pool.submit(() -> attempt(medical1, request1, gate));
            Future<Outcome> second = pool.submit(() -> attempt(medical2, request2, gate));
            a = first.get(45, TimeUnit.SECONDS);
            b = second.get(45, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS), "Worker chưa kết thúc");
        }

        assertEquals(1L, List.of(a, b).stream().filter(Outcome::committed).count());
        Outcome rejected = a.committed() ? b : a;
        assertEquals(HttpStatus.CONFLICT.value(), rejected.status());
        assertEquals("Địa điểm đã được sự kiện khác giữ trong ngày này", rejected.reason());

        Long rows = jdbc.queryForObject("""
                SELECT COUNT(*) FROM event_time_slot
                WHERE location_id = ? AND event_id IN (?, ?)
                """, Long.class, locationId, event1, event2);
        assertEquals(1L, rows.longValue(), "Chỉ một slot được commit xuống MySQL");

        Integer winner = a.committed() ? event1 : event2;
        Integer actual = jdbc.queryForObject("""
                SELECT event_id FROM event_time_slot
                WHERE location_id = ? AND event_id IN (?, ?)
                """, Integer.class, locationId, event1, event2);
        assertEquals(winner, actual);
        System.out.printf("CONCURRENCY PASS: location=%d, winner=%d, loser=%d, slots=%d%n",
                locationId, winner, a.committed() ? event2 : event1, rows);
        // Giữ fixture trong schema disposable để dễ kiểm tra; không đụng DB chính.
    }

    private Integer createEvent(int userId, String name, LocalDateTime start,
                                LocalDateTime end, LocalDateTime deadline) {
        authenticate(userId);
        try {
            return eventService.createEvent(new CreateDonationEventRequest(
                    name, "Fixture integration test", start, end, deadline,
                    DonationType.WHOLE_BLOOD, null)).eventId();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private Outcome attempt(int userId, CreateEventTimeSlotRequest request,
                            CyclicBarrier gate) throws Exception {
        authenticate(userId);
        try {
            gate.await(10, TimeUnit.SECONDS);
            slotService.createSlot(request); // Proxy Spring: transaction riêng mỗi thread.
            return new Outcome(true, 0, null);
        } catch (ResponseStatusException ex) {
            return new Outcome(false, ex.getStatusCode().value(), ex.getReason());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static void authenticate(int userId) {
        Jwt jwt = Jwt.withTokenValue("integration-test")
                .header("alg", "none")
                .subject(Integer.toString(userId))
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                new JwtAuthenticationToken(jwt, List.of()));
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Thiếu biến môi trường " + name);
        }
        return value;
    }

    private record Outcome(boolean committed, int status, String reason) {}
}