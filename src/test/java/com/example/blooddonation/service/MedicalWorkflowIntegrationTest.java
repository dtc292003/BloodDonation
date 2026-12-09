package com.example.blooddonation.service;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.DonationLocation;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.DonationLocationRepository;
import com.example.blooddonation.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.jpa.hibernate.ddl-auto=none","spring.sql.init.mode=never","spring.flyway.enabled=false"})
@EnabledIfEnvironmentVariable(named="BD_MEDICAL_IT",matches="true")
@Transactional // MockMvc cùng thread; mọi fixture và grant tạm rollback sau mỗi test.
class MedicalWorkflowIntegrationTest {
    private static final ZoneId VN=ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String SCREEN="/api/health-screenings";
    private static final String DONATION="/api/donation-records";
    private static final String TEST="/api/blood-tests";
    private static final String NEGATIVE="""
        {"testBloodType":"O+","hiv":"NEGATIVE","hepatitisB":"NEGATIVE","hepatitisC":"NEGATIVE",
         "syphilis":"NEGATIVE","conclusion":"QUALIFIED","notes":"Synthetic IT"}
        """;
    @DynamicPropertySource static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url",()->"jdbc:mysql://localhost:3306/blooddonation_it?serverTimezone=Asia/Ho_Chi_Minh");
        r.add("spring.datasource.username",()->env("BD_IT_DB_USER"));
        r.add("spring.datasource.password",()->env("BD_IT_DB_PASSWORD"));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;
    @Autowired DonationEventService eventService;
    @Autowired EventTimeSlotService slotService;
    @Autowired EventRegistrationService registrationService;
    @Autowired DonationLocationRepository locationRepo;
    @Autowired UserRepository userRepo;
    @Autowired JwtService jwtService;
    @Autowired WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") Filter security;
    @Autowired PermissionService permissionService;
    MockMvc mvc;
    int medical,staff,donorA,donorB,employee,donorId;
    String medicalJwt,staffJwt,donorJwt,otherJwt;

    @BeforeEach void setup() {
        assertEquals("blooddonation_it",jdbc.queryForObject("SELECT DATABASE()",String.class));
        medical=Integer.parseInt(env("BD_IT_MEDICAL_USER_ID")); staff=Integer.parseInt(env("BD_IT_STAFF_USER_ID"));
        donorA=Integer.parseInt(env("BD_IT_DONOR_USER_ID_1")); donorB=Integer.parseInt(env("BD_IT_DONOR_USER_ID_2"));
        assertNotEquals(donorA,donorB);
        employee=jdbc.queryForObject("SELECT employee_id FROM employee WHERE user_id=?",Integer.class,staff);
        donorId=jdbc.queryForObject("SELECT d.donor_profile_id FROM donor_profile d JOIN citizen c ON c.citizen_id=d.citizen_id WHERE c.user_id=?",Integer.class,donorA);
        assertEquals(1L,count("""
            SELECT COUNT(*) FROM employee e JOIN medical_unit m ON m.medical_unit_id=e.medical_unit_id
            WHERE e.user_id=? AND m.user_id=?
            """,staff,medical));
        // Chỉ grant tạm quyền test trong transaction rollback; không sửa tài khoản thật hay DB chính.
        for (PermissionCode code:List.of(PermissionCode.STAFF_HEALTH_SCREENING,PermissionCode.STAFF_RECORD_DONATIONS,
                PermissionCode.STAFF_RECORD_BLOOD_TESTS,PermissionCode.STAFF_PUBLISH_BLOOD_TESTS)) {
            assertEquals(1L,count("SELECT COUNT(*) FROM permission WHERE permission_code=? AND allowed_role='STAFF'",code.name()));
            jdbc.update("""
                INSERT INTO user_permission(user_id,permission_id)
                SELECT ?,p.permission_id FROM permission p WHERE p.permission_code=? AND p.allowed_role='STAFF'
                  AND NOT EXISTS (SELECT 1 FROM user_permission up WHERE up.user_id=? AND up.permission_id=p.permission_id)
                """,staff,code.name(),staff);
            assertTrue(permissionService.hasPermission(staff,code),"Quyền fixture: "+code);
        }
        medicalJwt=token(medical); staffJwt=token(staff); donorJwt=token(donorA); otherJwt=token(donorB);
        mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
    }

    @Test void completedDonationAndPublishedTestsArePrivate() throws Exception {
        int reg=checkedInFixture();
        int h=screen(reg,"ELIGIBLE");
        int d=start(h);
        mvc.perform(patch(DONATION+"/"+d+"/finish").header("Authorization",bearer(staffJwt)).contentType("application/json")
                        .content("{\"status\":\"COMPLETED\",\"volumeMl\":350}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.donationStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.employeeId").value(employee));
        assertEquals("COOLDOWN",jdbc.queryForObject("SELECT donor_status FROM donor_profile WHERE donor_profile_id=?",String.class,donorId));
        assertEquals(1L,count("""
            SELECT COUNT(*) FROM donor_profile WHERE donor_profile_id=? AND last_donation_date IS NOT NULL
              AND next_eligible_date=DATE_ADD(last_donation_date, INTERVAL 84 DAY)
            """,donorId));
        mvc.perform(post(TEST+"/donations/"+d).header("Authorization",bearer(staffJwt)).contentType("application/json").content(NEGATIVE))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.employeeId").value(employee));
        int testId=jdbc.queryForObject("SELECT test_id FROM blood_test WHERE donation_id=?",Integer.class,d);
        assertEquals(employee,jdbc.queryForObject("SELECT employee_id FROM blood_test WHERE test_id=?",Integer.class,testId));
        mvc.perform(put(TEST+"/"+testId).header("Authorization",bearer(staffJwt)).contentType("application/json").content(NEGATIVE))
                .andExpect(status().isOk()).andExpect(jsonPath("$.employeeId").value(employee));
        mvc.perform(get(TEST+"/me").header("Authorization",bearer(donorJwt)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.testId == "+testId+")]").isEmpty());
        // Tạo lần xét nghiệm thứ hai: quan hệ Donation -> BloodTest là 1:N.
        mvc.perform(post(TEST+"/donations/"+d).header("Authorization",bearer(staffJwt)).contentType("application/json").content(NEGATIVE))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.employeeId").value(employee));
        assertEquals(2L,count("SELECT COUNT(*) FROM blood_test WHERE donation_id=?",d));
        assertEquals(2L,count("SELECT COUNT(*) FROM blood_test WHERE donation_id=? AND employee_id=?",d,employee));
        mvc.perform(patch(TEST+"/"+testId+"/publish").header("Authorization",bearer(staffJwt)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publishedAt").isNotEmpty())
                .andExpect(jsonPath("$.employeeId").value(employee));
        assertEquals(employee,jdbc.queryForObject("SELECT employee_id FROM blood_test WHERE test_id=?",Integer.class,testId));
        mvc.perform(get(TEST+"/me").header("Authorization",bearer(donorJwt)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.testId == "+testId+")]").isNotEmpty());
        mvc.perform(get(TEST+"/me").header("Authorization",bearer(otherJwt)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.testId == "+testId+")]").isEmpty());
        mvc.perform(get(DONATION+"/me").header("Authorization",bearer(donorJwt)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.donationId == "+d+")]").isNotEmpty());
        mvc.perform(get(DONATION+"/me").header("Authorization",bearer(otherJwt)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.donationId == "+d+")]").isEmpty());
        // Kiểm tra trường hợp lỗi ở cuối: service có thể đánh dấu transaction rollback-only.
        mvc.perform(put(TEST+"/"+testId).header("Authorization",bearer(staffJwt)).contentType("application/json").content(NEGATIVE))
                .andExpect(status().isConflict());
    }
    @Test void ineligibleScreeningCannotStartDonation() throws Exception {
        int h=screen(checkedInFixture(),"INELIGIBLE");
        assertEquals("BLOCKED",jdbc.queryForObject("SELECT donor_status FROM donor_profile WHERE donor_profile_id=?",String.class,donorId));
        mvc.perform(post(DONATION).header("Authorization",bearer(staffJwt)).contentType("application/json")
                        .content("{\"screeningId\":"+h+"}"))
                .andExpect(status().isConflict());
        assertEquals(0L,count("SELECT COUNT(*) FROM donation_record WHERE screening_id=?",h));
    }
    @Test void abortedDonationWithCollectionRequiresReview() throws Exception {
        int d=start(screen(checkedInFixture(),"ELIGIBLE"));
        mvc.perform(patch(DONATION+"/"+d+"/finish").header("Authorization",bearer(staffJwt)).contentType("application/json")
                        .content("{\"status\":\"ABORTED\",\"volumeMl\":10,\"abortReason\":\"Synthetic IT\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.donationStatus").value("ABORTED"));
        assertEquals("BLOCKED",jdbc.queryForObject("SELECT donor_status FROM donor_profile WHERE donor_profile_id=?",String.class,donorId));
        mvc.perform(post(TEST+"/donations/"+d).header("Authorization",bearer(staffJwt)).contentType("application/json").content(NEGATIVE))
                .andExpect(status().isConflict());
    }
    @Test void duplicateScreeningAndRoleGuards() throws Exception {
        mvc.perform(get(SCREEN+"/queue")).andExpect(status().isUnauthorized());
        mvc.perform(get(SCREEN+"/queue").header("Authorization",bearer(donorJwt))).andExpect(status().isForbidden());
        mvc.perform(get(DONATION+"/queue").header("Authorization",bearer(medicalJwt))).andExpect(status().isForbidden());
        mvc.perform(get(TEST+"/me").header("Authorization",bearer(staffJwt))).andExpect(status().isForbidden());
        int reg=checkedInFixture(); screen(reg,"ELIGIBLE");
        mvc.perform(get(SCREEN+"/queue").header("Authorization",bearer(staffJwt))).andExpect(status().isOk());
        mvc.perform(post(SCREEN).header("Authorization",bearer(staffJwt)).contentType("application/json").content(screenJson(reg,"ELIGIBLE")))
                .andExpect(status().isConflict());
    }
    @Test void staffWithoutPublishPermissionCannotPublish() throws Exception {
        jdbc.update("""
            DELETE up FROM user_permission up JOIN permission p ON p.permission_id=up.permission_id
            WHERE up.user_id=? AND p.permission_code='STAFF_PUBLISH_BLOOD_TESTS'
            """,staff);
        em.clear();
        assertFalse(permissionService.hasPermission(staff,PermissionCode.STAFF_PUBLISH_BLOOD_TESTS));
        mvc.perform(patch(TEST+"/1/publish").header("Authorization",bearer(staffJwt))).andExpect(status().isForbidden());
    }
    @Test void unfinishedDonationCannotBeStartedTwice() throws Exception {
        int h=screen(checkedInFixture(),"ELIGIBLE"); start(h);
        mvc.perform(post(DONATION).header("Authorization",bearer(staffJwt)).contentType("application/json").content("{\"screeningId\":"+h+"}"))
                .andExpect(status().isConflict());
        assertEquals(1L,count("SELECT COUNT(*) FROM donation_record WHERE screening_id=?",h));
    }
    private int screen(int registrationId,String conclusion) throws Exception {
        mvc.perform(post(SCREEN).header("Authorization",bearer(staffJwt)).contentType("application/json").content(screenJson(registrationId,conclusion)))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.employeeId").value(employee));
        return jdbc.queryForObject("SELECT screening_id FROM health_screening WHERE registration_id=?",Integer.class,registrationId);
    }
    private String screenJson(int reg,String conclusion) {
        String valid=conclusion.equals("ELIGIBLE")?",\"validUntil\":\""+LocalDateTime.now(VN).plusHours(1).withNano(0)+"\"":"";
        return "{\"registrationId\":"+reg+",\"conclusion\":\""+conclusion+"\""+valid+"}";
    }
    private int start(int screeningId) throws Exception {
        mvc.perform(post(DONATION).header("Authorization",bearer(staffJwt)).contentType("application/json").content("{\"screeningId\":"+screeningId+"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.donationStatus").value("IN_PROGRESS"));
        return jdbc.queryForObject("SELECT donation_id FROM donation_record WHERE screening_id=?",Integer.class,screeningId);
    }
    private int checkedInFixture() {
        String name="IT-med05-"+UUID.randomUUID();
        LocalDateTime start=LocalDate.now(VN).plusDays(120).atTime(8,0);
        DonationLocation location=new DonationLocation(); location.setLocationName(name);
        location.setAddress("Synthetic IT 05"); location.setLocationStatus(LocationStatus.ACTIVE);
        int loc=locationRepo.saveAndFlush(location).getLocationId();
        int event=asUser(medical,()->eventService.createEvent(new CreateDonationEventRequest(name,"IT",start,start.plusHours(4),
                start.minusDays(1),DonationType.WHOLE_BLOOD,null))).eventId();
        int slot=asUser(medical,()->slotService.createSlot(new CreateEventTimeSlotRequest(event,loc,start,start.plusHours(1),1))).slotId();
        em.flush(); em.clear();
        assertEquals(1,jdbc.update("UPDATE donation_event SET approval_status='APPROVED',event_status='OPEN' WHERE event_id=? AND event_name=?",event,name));
        int reg=asUser(donorA,()->registrationService.register(new CreateEventRegistrationRequest(event,slot))).registrationId();
        asUser(staff,()->registrationService.reviewRegistration(reg,new ReviewEventRegistrationRequest(EventRegistrationReviewDecision.APPROVED,null)));
        String qr=asUser(donorA,registrationService::getMyRegistrations).stream().filter(x->x.registrationId().equals(reg)).findFirst().orElseThrow().qrCodeToken();
        assertNotNull(qr); em.flush(); em.clear();
        LocalDateTime current=LocalDateTime.now(VN).plusMinutes(5);
        assertEquals(1,jdbc.update("UPDATE donation_event SET start_date_time=?,end_date_time=?,registration_deadline=? WHERE event_id=? AND event_name=?",
                current,current.plusHours(1),current.minusMinutes(10),event,name));
        assertEquals(1,jdbc.update("UPDATE event_time_slot SET start_at=?,end_at=? WHERE slot_id=? AND event_id=?",current,current.plusMinutes(45),slot,event));
        var checked=asUser(staff,()->registrationService.checkIn(new CheckInRequest(qr)));
        assertEquals(EventRegistrationStatus.CHECKED_IN,checked.registrationStatus()); em.flush(); em.clear();
        return reg;
    }
    private String token(int id) { return jwtService.generateAccessToken(userRepo.findByIdWithRole(id).orElseThrow()); }
    private static String bearer(String jwt) { return "Bearer "+jwt; }
    private long count(String sql,Object... args) { return jdbc.queryForObject(sql,Long.class,args); }
    private static String env(String name) {
        String v=System.getenv(name); if (v==null || v.isBlank()) throw new IllegalStateException("Thiếu biến "+name); return v;
    }
    private static <T> T asUser(int id,Supplier<T> action) {
        Jwt jwt=Jwt.withTokenValue("fixture-it").header("alg","none").subject(Integer.toString(id)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,List.of()));
        try { return action.get(); } finally { SecurityContextHolder.clearContext(); }
    }
}