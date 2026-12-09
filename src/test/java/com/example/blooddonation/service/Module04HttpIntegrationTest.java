package com.example.blooddonation.service;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.dto.DonationEventCatalogResponse.LocationOption;
import com.example.blooddonation.entity.DonationLocation;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.DonationLocationRepository;
import com.example.blooddonation.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.sql.init.mode=never",
        "spring.flyway.enabled=false"
})
@EnabledIfEnvironmentVariable(named = "BD_HTTP_IT", matches = "true")
class Module04HttpIntegrationTest {
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String EVENTS = "/api/donation_events";
    private static final String ADMIN = "/api/admin/donation-events";
    private static final String SLOTS = "/api/event-time-slots";
    private static final String REG = "/api/event-registrations";
    private static final String LOC = "/api/donation-locations";

    @DynamicPropertySource
    static void mysqlTestDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () ->
                "jdbc:mysql://localhost:3306/blooddonation_it?serverTimezone=Asia/Ho_Chi_Minh");
        registry.add("spring.datasource.username", () -> requiredEnv("BD_IT_DB_USER"));
        registry.add("spring.datasource.password", () -> requiredEnv("BD_IT_DB_PASSWORD"));
    }

    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired DonationLocationRepository locationRepo;
    @Autowired UserRepository userRepo;
    @Autowired JwtService jwtService;
    @Autowired PermissionService permissionService;

    private RestClient client;
    private String medical, staff, donorA, donorB, admin;
    private int employee;
    private int adminEmployee;
    private int staffId;

    @BeforeEach
    void setup() {
        assertEquals("blooddonation_it", jdbc.queryForObject("SELECT DATABASE()", String.class));
        int medicalId = Integer.parseInt(requiredEnv("BD_IT_MEDICAL_USER_ID"));
        staffId = Integer.parseInt(requiredEnv("BD_IT_STAFF_USER_ID"));
        int a = Integer.parseInt(requiredEnv("BD_IT_DONOR_USER_ID_1"));
        int b = Integer.parseInt(requiredEnv("BD_IT_DONOR_USER_ID_2"));
        assertNotEquals(a, b);
        employee = jdbc.queryForObject("SELECT employee_id FROM employee WHERE user_id = ?", Integer.class, staffId);
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM employee e JOIN medical_unit m ON m.medical_unit_id=e.medical_unit_id
                WHERE e.user_id=? AND m.user_id=?
                """, staffId, medicalId));
        var admins = jdbc.queryForList("""
                SELECT DISTINCT u.user_id FROM users u JOIN roles r ON r.role_id=u.role_id
                JOIN employee e ON e.user_id=u.user_id
                JOIN user_permission up ON up.user_id=u.user_id
                JOIN permission p ON p.permission_id=up.permission_id
                WHERE r.role_name='ADMIN' AND u.user_status='ACTIVE'
                  AND u.email_verified=1 AND u.must_change_password=0
                  AND e.employment_status='ACTIVE' AND e.medical_unit_id IS NULL
                  AND p.permission_code='ADMIN_REVIEW_EVENTS' AND p.allowed_role='ADMIN'
                ORDER BY u.user_id
                """, Integer.class);
        assertFalse(admins.isEmpty(), "Database test chưa có ADMIN hoạt động với ADMIN_REVIEW_EVENTS");
        int adminId = admins.get(0);
        adminEmployee = jdbc.queryForObject("SELECT employee_id FROM employee WHERE user_id=?", Integer.class, adminId);
        medical = token(medicalId); staff = token(staffId); donorA = token(a); donorB = token(b); admin = token(adminId);
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(30));
        client = RestClient.builder().baseUrl("http://127.0.0.1:" + port).requestFactory(factory).build();
    }

    @Test
    void completeEventWorkflowOverHttp() {
        Fixture f = createFixture();
        String detail = EVENTS + "/available/" + f.eventId();
        assertStatus(404, HttpMethod.GET, detail, donorA, null);
        assertTrue(Arrays.stream(get(ADMIN + "/pending", admin, DonationEventCatalogResponse[].class))
                .anyMatch(e -> e.eventId().equals(f.eventId())));
        approveEvent(f);
        assertFalse(Arrays.stream(get(ADMIN + "/pending", admin, DonationEventCatalogResponse[].class))
                .anyMatch(e -> e.eventId().equals(f.eventId())));
        assertTrue(Arrays.stream(get(EVENTS + "/available", donorA, DonationEventCatalogResponse[].class))
                .anyMatch(e -> e.eventId().equals(f.eventId())));
        assertEquals(1L, remaining(f));
        var r = register(f, donorA);
        assertEquals(EventRegistrationStatus.PENDING, r.registrationStatus());
        assertNull(r.qrCodeToken());
        assertEquals(0L, remaining(f));
        var approved = call(HttpMethod.PATCH, REG + "/" + r.registrationId() + "/review", staff,
                new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.APPROVED, null),
                EventRegistrationResponse.class, 200);
        assertEquals(EventRegistrationStatus.APPROVED, approved.registrationStatus());
        assertEquals(employee, approved.reviewedByEmployeeId().intValue());
        assertNull(approved.qrCodeToken());
        var staffView = findRegistration(get(REG + "/events/" + f.eventId(), staff, EventRegistrationResponse[].class), r.registrationId());
        assertNull(staffView.qrCodeToken());
        var own = findRegistration(get(REG + "/me", donorA, EventRegistrationResponse[].class), r.registrationId());
        String qr = own.qrCodeToken();
        assertNotNull(qr); assertFalse(qr.isBlank());
        assertFalse(Arrays.stream(get(REG + "/me", donorB, EventRegistrationResponse[].class))
                .anyMatch(x -> x.registrationId().equals(r.registrationId())));
        assertStatus(409, HttpMethod.POST, REG + "/check-in", staff, new CheckInRequest(qr));
        moveIntoCheckInWindow(f);
        var checked = call(HttpMethod.POST, REG + "/check-in", staff, new CheckInRequest(qr), EventRegistrationResponse.class, 200);
        assertEquals(EventRegistrationStatus.CHECKED_IN, checked.registrationStatus());
        assertEquals(employee, checked.checkedInByEmployeeId().intValue());
        assertNull(checked.qrCodeToken());
        assertStatus(404, HttpMethod.POST, REG + "/check-in", staff, new CheckInRequest(qr));
        assertEquals(1L, count("""
                SELECT COUNT(*) FROM event_registration WHERE registration_id=? AND registration_status='CHECKED_IN'
                  AND reviewed_by_employee_id=? AND checked_in_by_employee_id=? AND qr_code_token IS NULL
                """, r.registrationId(), employee, employee));
    }

    @Test
    void rejectsWrongRolesAndInvalidTokens() {
        assertStatus(401, HttpMethod.GET, EVENTS + "/available", null, null);
        assertStatus(401, HttpMethod.GET, EVENTS + "/available", "invalid-jwt", null);
        assertStatus(403, HttpMethod.GET, EVENTS + "/my-events", donorA, null);
        assertStatus(403, HttpMethod.GET, EVENTS + "/available", medical, null);
        assertStatus(403, HttpMethod.GET, ADMIN + "/pending", medical, null);
        assertStatus(403, HttpMethod.GET, ADMIN + "/pending", staff, null);
        assertStatus(403, HttpMethod.GET, ADMIN + "/pending", donorA, null);
        assertStatus(403, HttpMethod.GET, LOC, donorA, null);
        assertStatus(403, HttpMethod.GET, REG + "/me", staff, null);
        assertStatus(403, HttpMethod.GET, REG + "/me", admin, null);
        assertStatus(403, HttpMethod.PATCH, REG + "/1/review", medical,
                new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.APPROVED, null));
        assertStatus(403, HttpMethod.POST, REG + "/check-in", donorA, new CheckInRequest("not-a-real-qr"));
        assertStatus(403, HttpMethod.POST, REG + "/check-in", medical, new CheckInRequest("not-a-real-qr"));
        assertStatus(403, HttpMethod.DELETE, LOC + "/1", medical, null);
        // STAFF 57 được chuẩn bị với hai quyền review/check-in; không tự sửa permission.
        assertFalse(permissionService.hasPermission(staffId, PermissionCode.STAFF_MANAGE_EVENTS),
                "Fixture STAFF đã thay đổi quyền; cần tài khoản không có STAFF_MANAGE_EVENTS để kiểm thử");
        assertStatus(403, HttpMethod.GET, EVENTS + "/my-events", staff, null);
        assertStatus(403, HttpMethod.GET, LOC, staff, null);
    }

    @Test
    void rejectionAndCancellationReleaseCapacity() {
        Fixture f = createFixture();
        approveEvent(f);
        var r = register(f, donorA);
        assertEquals(0L, remaining(f));
        assertStatus(403, HttpMethod.PATCH, REG + "/" + r.registrationId() + "/review", medical,
                new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.APPROVED, null));
        var rejected = call(HttpMethod.PATCH, REG + "/" + r.registrationId() + "/review", staff,
                new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.REJECTED, "IT fixture"),
                EventRegistrationResponse.class, 200);
        assertEquals(EventRegistrationStatus.REJECTED, rejected.registrationStatus());
        assertEquals(1L, remaining(f));
        var other = register(f, donorB);
        assertEquals(0L, remaining(f));
        var cancelled = call(HttpMethod.PATCH, REG + "/" + other.registrationId() + "/cancel", donorB, null,
                EventRegistrationResponse.class, 200);
        assertEquals(EventRegistrationStatus.CANCELLED, cancelled.registrationStatus());
        assertEquals(1L, remaining(f));
    }

    @Test
    void eventRejectionRequiresReasonAndStoresReviewer() {
        Fixture f = createFixture();
        String path = ADMIN + "/" + f.eventId() + "/reject";
        assertStatus(403, HttpMethod.PATCH, path, medical,
                new RejectDonationEventRequest("Thiếu điều kiện tổ chức"));
        assertStatus(400, HttpMethod.PATCH, path, admin, null);
        assertStatus(400, HttpMethod.PATCH, path, admin, new RejectDonationEventRequest(" "));
        var rejected = call(HttpMethod.PATCH, path, admin,
                new RejectDonationEventRequest("Thiếu điều kiện tổ chức"),
                DonationEventResponse.class, 200);
        assertEquals(EventApprovalStatus.REJECTED, rejected.approvalStatus());
        assertEquals(EventStatus.DRAFT, rejected.eventStatus());
        assertEquals("Thiếu điều kiện tổ chức", rejected.reviewReason());
        assertEquals(adminEmployee, rejected.reviewedByEmployeeId().intValue());
        assertNotNull(rejected.reviewedAt());
        assertStatus(404, HttpMethod.GET, EVENTS + "/available/" + f.eventId(), donorA, null);
        assertStatus(409, HttpMethod.PATCH, path, admin,
                new RejectDonationEventRequest("Không được từ chối lần nữa"));
    }

    private Fixture createFixture() {
        String name = "IT-http04-" + UUID.randomUUID();
        LocalDateTime start = LocalDate.now(VN).plusDays(120).atTime(8, 0);
        DonationLocation location = new DonationLocation();
        location.setLocationName(name);
        location.setAddress("Địa điểm kiểm thử HTTP Module 04");
        location.setLocationStatus(LocationStatus.ACTIVE);
        int locationId = locationRepo.saveAndFlush(location).getLocationId();
        assertTrue(Arrays.stream(get(LOC, medical, LocationOption[].class))
                .anyMatch(x -> x.locationId().equals(locationId)));
        var event = call(HttpMethod.POST, EVENTS, medical,
                new CreateDonationEventRequest(name, "Fixture HTTP 04", start, start.plusHours(4), start.minusDays(1), DonationType.WHOLE_BLOOD, null),
                DonationEventResponse.class, 201);
        assertEquals(EventApprovalStatus.PENDING, event.approvalStatus());
        assertEquals(EventStatus.DRAFT, event.eventStatus());
        var slot = call(HttpMethod.POST, SLOTS, medical,
                new CreateEventTimeSlotRequest(event.eventId(), locationId, start, start.plusHours(1), 1), EventTimeSlotResponse.class, 201);
        assertTrue(Arrays.stream(get(SLOTS + "/event/" + event.eventId(), medical, EventTimeSlotResponse[].class))
                .anyMatch(s -> s.slotId().equals(slot.slotId())));
        return new Fixture(event.eventId(), slot.slotId());
    }

    private void approveEvent(Fixture f) {
        var approved = call(HttpMethod.PATCH, ADMIN + "/" + f.eventId() + "/approve", admin, null,
                DonationEventResponse.class, 200);
        assertEquals(EventApprovalStatus.APPROVED, approved.approvalStatus());
        assertEquals(EventStatus.OPEN, approved.eventStatus());
        assertEquals(adminEmployee, approved.reviewedByEmployeeId().intValue());
    }

    private long remaining(Fixture f) {
        return get(EVENTS + "/available/" + f.eventId(), donorA, DonationEventCatalogResponse.class)
                .slots().stream().filter(s -> s.slotId().equals(f.slotId())).findFirst().orElseThrow().remaining();
    }

    private EventRegistrationResponse register(Fixture f, String bearer) {
        return call(HttpMethod.POST, REG, bearer, new CreateEventRegistrationRequest(f.eventId(), f.slotId()),
                EventRegistrationResponse.class, 201);
    }

    private EventRegistrationResponse findRegistration(EventRegistrationResponse[] records, int id) {
        return Arrays.stream(records).filter(x -> x.registrationId().equals(id)).findFirst().orElseThrow();
    }

    private void moveIntoCheckInWindow(Fixture f) {
        LocalDateTime start = LocalDateTime.now(VN).plusMinutes(5);
        assertEquals(1, jdbc.update("""
                UPDATE donation_event SET start_date_time=?, end_date_time=?, registration_deadline=?
                WHERE event_id=? AND event_name LIKE 'IT-http04-%'
                """, start, start.plusHours(1), start.minusMinutes(10), f.eventId()));
        assertEquals(1, jdbc.update("UPDATE event_time_slot SET start_at=?, end_at=? WHERE slot_id=? AND event_id=?",
                start, start.plusMinutes(45), f.slotId(), f.eventId()));
    }

    private String token(int id) {
        return jwtService.generateAccessToken(userRepo.findByIdWithRole(id).orElseThrow());
    }

    private <T> T get(String path, String bearer, Class<T> type) {
        return call(HttpMethod.GET, path, bearer, null, type, 200);
    }

    private RestClient.RequestBodySpec request(HttpMethod method, String path, String bearer, Object body) {
        var req = client.method(method).uri(path).accept(MediaType.APPLICATION_JSON);
        if (bearer != null) req.headers(h -> h.setBearerAuth(bearer));
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).body(body);
        return req;
    }

    private <T> T call(HttpMethod method, String path, String bearer, Object body, Class<T> type, int status) {
        var response = request(method, path, bearer, body).retrieve().toEntity(type);
        assertEquals(status, response.getStatusCode().value(), method + " " + path);
        assertNotNull(response.getBody(), method + " " + path);
        return response.getBody();
    }

    private void assertStatus(int status, HttpMethod method, String path, String bearer, Object body) {
        var ex = assertThrows(RestClientResponseException.class,
                () -> request(method, path, bearer, body).retrieve().toBodilessEntity(), method + " " + path);
        assertEquals(status, ex.getStatusCode().value(), method + " " + path);
    }

    private long count(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Thiếu biến " + name);
        return value;
    }

    private record Fixture(int eventId, int slotId) {}
}
