package com.example.blooddonation.service;

import com.example.blooddonation.enums.PermissionCode;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.jpa.hibernate.ddl-auto=none","spring.sql.init.mode=never","spring.flyway.enabled=false"})
@EnabledIfEnvironmentVariable(named="BD_MATCH_IT",matches="true")
@Transactional
class BloodRequestMatchIntegrationTest {
    private static final ZoneId VN=ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String REQUEST="/api/blood-requests",MATCH="/api/matches",SCREEN="/api/health-screenings/matches",DONATION="/api/donation-records";
    @DynamicPropertySource static void db(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->"jdbc:mysql://localhost:3306/blooddonation_it?serverTimezone=Asia/Ho_Chi_Minh");
        r.add("spring.datasource.username",()->env("BD_IT_DB_USER"));r.add("spring.datasource.password",()->env("BD_IT_DB_PASSWORD"));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;
    @Autowired UserRepository userRepo;
    @Autowired JwtService jwtService;
    @Autowired PermissionService permissions;
    @Autowired WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") Filter security;
    MockMvc mvc;
    int medical,staff,donor,beneficiary,donorId,citizenId,unitId,employeeId;
    String donorJwt,beneficiaryJwt,staffJwt,medicalJwt;
    @BeforeEach void setup(){
        assertEquals("blooddonation_it",jdbc.queryForObject("SELECT DATABASE()",String.class));
        medical=Integer.parseInt(env("BD_IT_MEDICAL_USER_ID"));staff=Integer.parseInt(env("BD_IT_STAFF_USER_ID"));
        donor=Integer.parseInt(env("BD_IT_DONOR_USER_ID_1"));beneficiary=Integer.parseInt(env("BD_IT_DONOR_USER_ID_2"));assertNotEquals(donor,beneficiary);
        unitId=integer("SELECT medical_unit_id FROM medical_unit WHERE user_id=?",medical);
        employeeId=integer("SELECT employee_id FROM employee WHERE user_id=? AND medical_unit_id=?",staff,unitId);
        citizenId=integer("SELECT citizen_id FROM citizen WHERE user_id=?",beneficiary);
        donorId=integer("SELECT d.donor_profile_id FROM donor_profile d JOIN citizen c ON c.citizen_id=d.citizen_id WHERE c.user_id=?",donor);
        // Synthetic data and temporary grants are confined to the rollback-only test transaction.
        assertEquals(1,jdbc.update("UPDATE donor_profile SET blood_type_name='O+',blood_type_source='SELF_REPORTED',is_available_for_matching=1 WHERE donor_profile_id=?",donorId));
        for(PermissionCode p:List.of(PermissionCode.STAFF_MANAGE_BLOOD_REQUESTS,PermissionCode.STAFF_HEALTH_SCREENING,
                PermissionCode.STAFF_RECORD_DONATIONS,PermissionCode.STAFF_RECORD_BLOOD_TESTS,PermissionCode.STAFF_PUBLISH_BLOOD_TESTS)){
            assertEquals(1L,count("SELECT COUNT(*) FROM permission WHERE permission_code=? AND allowed_role='STAFF'",p.name()));
            jdbc.update("""
                INSERT INTO user_permission(user_id,permission_id)
                SELECT ?,p.permission_id FROM permission p WHERE p.permission_code=? AND p.allowed_role='STAFF'
                AND NOT EXISTS(SELECT 1 FROM user_permission up WHERE up.user_id=? AND up.permission_id=p.permission_id)
                """,staff,p.name(),staff);
            assertTrue(permissions.hasPermission(staff,p));
        }
        em.clear();donorJwt=token(donor);beneficiaryJwt=token(beneficiary);staffJwt=token(staff);medicalJwt=token(medical);
        mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
    }
    @Test void invitationScreenDonationAndTestCompleteRequest() throws Exception {
        int r=create(beneficiaryJwt,false,1);int m=invite(r,beneficiaryJwt);
        assertEquals(1L,count("SELECT COUNT(*) FROM notification WHERE user_id=? AND reference_type='MATCH' AND reference_id=? AND notification_type='MATCH_INVITATION'",donor,m));
        assertEquals(0L,count("SELECT COUNT(*) FROM notification WHERE user_id=? AND reference_type='MATCH' AND reference_id=? AND notification_type='MATCH_INVITATION'",beneficiary,m));
        mvc.perform(patch(MATCH+"/"+m+"/respond").header("Authorization",bearer(donorJwt)).contentType("application/json").content("{\"accept\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.matchStatus").value("ACCEPTED"));
        assertEquals("OPEN",str("SELECT request_status FROM blood_request WHERE request_id=?",r));
        mvc.perform(get(SCREEN+"/queue").header("Authorization",bearer(staffJwt))).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.matchId == "+m+")]").isNotEmpty());
        int h=screen(m,"ELIGIBLE");int d=start(h);
        mvc.perform(patch(DONATION+"/"+d+"/finish").header("Authorization",bearer(staffJwt)).contentType("application/json").content("{\"status\":\"COMPLETED\",\"volumeMl\":350}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.matchId").value(m));
        assertEquals("COMPLETED",str("SELECT match_status FROM blood_match WHERE match_id=?",m));
        assertEquals("FULFILLED",str("SELECT request_status FROM blood_request WHERE request_id=?",r));
        assertEquals(1L,count("SELECT COUNT(*) FROM notification WHERE user_id=? AND reference_type='BLOOD_REQUEST' AND reference_id=? AND notification_type='REQUEST_STATUS'",beneficiary,r));
        assertEquals(1L,count("SELECT COUNT(*) FROM notification WHERE user_id=? AND reference_type='DONATION_RECORD' AND reference_id=? AND notification_type='DONATION_STATUS'",donor,d));
        assertEquals("COOLDOWN",str("SELECT donor_status FROM donor_profile WHERE donor_profile_id=?",donorId));
        mvc.perform(get("/api/blood-tests/queue").header("Authorization",bearer(staffJwt))).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.donation.donationId == "+d+")]").isNotEmpty());
        mvc.perform(post("/api/blood-tests/donations/"+d).header("Authorization",bearer(staffJwt)).contentType("application/json")
                        .content("{\"testBloodType\":\"O+\",\"hiv\":\"NEGATIVE\",\"hepatitisB\":\"NEGATIVE\",\"hepatitisC\":\"NEGATIVE\",\"syphilis\":\"NEGATIVE\",\"conclusion\":\"QUALIFIED\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.employeeId").value(employeeId));
        int t=integer("SELECT test_id FROM blood_test WHERE donation_id=?",d);
        assertEquals(0L,count("SELECT COUNT(*) FROM notification WHERE reference_type='BLOOD_TEST' AND reference_id=?",t));
        mvc.perform(patch("/api/blood-tests/"+t+"/publish").header("Authorization",bearer(staffJwt))).andExpect(status().isOk());
        assertEquals(1L,count("SELECT COUNT(*) FROM notification WHERE user_id=? AND reference_type='BLOOD_TEST' AND reference_id=? AND notification_type='BLOOD_TEST_PUBLISHED'",donor,t));
        assertEquals(0L,count("SELECT COUNT(*) FROM notification WHERE user_id<>? AND reference_type='BLOOD_TEST' AND reference_id=?",donor,t));
        mvc.perform(get("/api/blood-tests/me").header("Authorization",bearer(donorJwt))).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.testId == "+t+")]").isNotEmpty());
        mvc.perform(get("/api/blood-tests/me").header("Authorization",bearer(beneficiaryJwt))).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.testId == "+t+")]").isEmpty());
    }
    @Test void applicationMustBeAnsweredByRequestSide() throws Exception {
        int r=create(beneficiaryJwt,false,2);int m=apply(r);
        mvc.perform(patch(MATCH+"/"+m+"/respond").header("Authorization",bearer(donorJwt)).contentType("application/json").content("{\"accept\":true}"))
                .andExpect(status().isForbidden());
        mvc.perform(patch(MATCH+"/"+m+"/respond").header("Authorization",bearer(staffJwt)).contentType("application/json").content("{\"accept\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.matchStatus").value("ACCEPTED"));
        screen(m,"INELIGIBLE");assertEquals("NOT_COMPLETED",str("SELECT match_status FROM blood_match WHERE match_id=?",m));
        assertEquals("OPEN",str("SELECT request_status FROM blood_request WHERE request_id=?",r));
    }
    @Test void noSelfMatchOrDuplicateAndNoPublicContact() throws Exception {
        int r=create(beneficiaryJwt,false,2);
        mvc.perform(get(REQUEST+"/"+r).header("Authorization",bearer(donorJwt))).andExpect(status().isOk())
                .andExpect(jsonPath("$.contactPhone").doesNotExist()).andExpect(jsonPath("$.reason").doesNotExist());
        mvc.perform(post(REQUEST+"/"+r+"/applications").header("Authorization",bearer(beneficiaryJwt)).contentType("application/json").content("{}"))
                .andExpect(status().isConflict());
        invite(r,beneficiaryJwt);
        mvc.perform(post(REQUEST+"/"+r+"/applications").header("Authorization",bearer(donorJwt)).contentType("application/json").content("{}"))
                .andExpect(status().isConflict());
        assertEquals(1L,count("SELECT COUNT(*) FROM blood_match WHERE request_id=?",r));
    }
    @Test void staffProxyCreationKeepsOriginalCreatorAndEnforcesConsentFlag() throws Exception {
        mvc.perform(post(REQUEST).header("Authorization",bearer(staffJwt)).contentType("application/json").content(body("no-consent",false,1)))
                .andExpect(status().isBadRequest());
        int r=create(staffJwt,true,1);
        assertEquals("STAFF",str("SELECT request_creator_type FROM blood_request WHERE request_id=?",r));
        assertEquals(employeeId,integer("SELECT creator_employee_id FROM blood_request WHERE request_id=?",r));
        int med=create(medicalJwt,true,1);
        assertEquals("MEDICAL",str("SELECT request_creator_type FROM blood_request WHERE request_id=?",med));
        assertEquals(1L,count("SELECT COUNT(*) FROM blood_request WHERE request_id=? AND creator_employee_id IS NULL",med));
    }
    @Test void cancelBeforeDonationClosesPendingMatches() throws Exception {
        int r=create(beneficiaryJwt,false,1);int m=invite(r,beneficiaryJwt);
        mvc.perform(patch(REQUEST+"/"+r+"/close").header("Authorization",bearer(beneficiaryJwt)).contentType("application/json").content("{\"reason\":\"Synthetic cancel\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requestStatus").value("CANCELLED"));
        assertEquals("CANCELLED",str("SELECT match_status FROM blood_match WHERE match_id=?",m));
        mvc.perform(patch(MATCH+"/"+m+"/respond").header("Authorization",bearer(donorJwt)).contentType("application/json").content("{\"accept\":true}"))
                .andExpect(status().isConflict());
    }
    @Test void permissionAndExpiryEnforced() throws Exception {
        int r=create(beneficiaryJwt,false,1);int m=invite(r,beneficiaryJwt);
        mvc.perform(get(REQUEST+"/"+r+"/candidates")).andExpect(status().isUnauthorized());
        mvc.perform(get(REQUEST+"/"+r+"/candidates").header("Authorization",bearer(donorJwt))).andExpect(status().isForbidden());
        jdbc.update("DELETE up FROM user_permission up JOIN permission p ON p.permission_id=up.permission_id WHERE up.user_id=? AND p.permission_code='STAFF_MANAGE_BLOOD_REQUESTS'",staff);
        em.clear();
        mvc.perform(get(REQUEST+"/"+r+"/candidates").header("Authorization",bearer(staffJwt))).andExpect(status().isForbidden());
        jdbc.update("UPDATE blood_request SET needed_time=? WHERE request_id=?",LocalDateTime.now(VN).minusMinutes(1),r);em.clear();
        mvc.perform(patch(MATCH+"/"+m+"/respond").header("Authorization",bearer(donorJwt)).contentType("application/json").content("{\"accept\":true}"))
                .andExpect(status().isConflict());
        mvc.perform(get(REQUEST+"/"+r).header("Authorization",bearer(beneficiaryJwt))).andExpect(status().isOk()).andExpect(jsonPath("$.requestStatus").value("EXPIRED"));
    }
    @Test void abortDoesNotFulfillAndCannotCancelInProgress() throws Exception {
        int r=create(beneficiaryJwt,false,1);int m=apply(r);
        mvc.perform(patch(MATCH+"/"+m+"/respond").header("Authorization",bearer(beneficiaryJwt)).contentType("application/json").content("{\"accept\":true}")).andExpect(status().isOk());
        int h=screen(m,"ELIGIBLE"),d=start(h);
        mvc.perform(patch(REQUEST+"/"+r+"/close").header("Authorization",bearer(beneficiaryJwt)).contentType("application/json").content("{\"reason\":\"cancel\"}"))
                .andExpect(status().isConflict());
        mvc.perform(patch(DONATION+"/"+d+"/finish").header("Authorization",bearer(staffJwt)).contentType("application/json").content("{\"status\":\"ABORTED\",\"volumeMl\":0,\"abortReason\":\"Synthetic\"}"))
                .andExpect(status().isOk());
        assertEquals("NOT_COMPLETED",str("SELECT match_status FROM blood_match WHERE match_id=?",m));
        assertEquals("OPEN",str("SELECT request_status FROM blood_request WHERE request_id=?",r));
    }
    private int create(String jwt,boolean consent,int capacity) throws Exception {
        String reason="IT06-"+UUID.randomUUID();mvc.perform(post(REQUEST).header("Authorization",bearer(jwt)).contentType("application/json").content(body(reason,consent,capacity)))
                .andExpect(status().isCreated());return integer("SELECT request_id FROM blood_request WHERE reason=?",reason);
    }
    private String body(String reason,boolean consent,int capacity){return """
        {"citizenId":%d,"medicalUnitId":%d,"requestedBloodType":"O+","donationType":"WHOLE_BLOOD","reason":"%s",
         "priorityLevel":"NORMAL","neededTime":"%s","contactName":"Synthetic IT","contactPhone":"0900000000","requiredDonors":%d,"beneficiaryConsent":%s}
        """.formatted(citizenId,unitId,reason,LocalDateTime.now(VN).plusHours(3).withNano(0),capacity,consent);}
    private int invite(int r,String jwt) throws Exception {mvc.perform(post(REQUEST+"/"+r+"/invitations").header("Authorization",bearer(jwt)).contentType("application/json").content("{\"donorProfileId\":"+donorId+"}"))
            .andExpect(status().isCreated());return integer("SELECT match_id FROM blood_match WHERE request_id=? AND donor_id=?",r,donorId);}
    private int apply(int r) throws Exception {mvc.perform(post(REQUEST+"/"+r+"/applications").header("Authorization",bearer(donorJwt)).contentType("application/json").content("{}"))
            .andExpect(status().isCreated());return integer("SELECT match_id FROM blood_match WHERE request_id=? AND donor_id=?",r,donorId);}
    private int screen(int m,String conclusion) throws Exception {String expiry=conclusion.equals("ELIGIBLE")?",\"validUntil\":\""+LocalDateTime.now(VN).plusHours(1).withNano(0)+"\"":"";
        mvc.perform(post(SCREEN).header("Authorization",bearer(staffJwt)).contentType("application/json").content("{\"matchId\":"+m+",\"identityConfirmed\":true,\"conclusion\":\""+conclusion+"\""+expiry+"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.matchId").value(m));return integer("SELECT screening_id FROM health_screening WHERE match_id=?",m);}
    private int start(int h) throws Exception {mvc.perform(post(DONATION).header("Authorization",bearer(staffJwt)).contentType("application/json").content("{\"screeningId\":"+h+"}"))
            .andExpect(status().isCreated());return integer("SELECT donation_id FROM donation_record WHERE screening_id=?",h);}
    private String token(int id){return jwtService.generateAccessToken(userRepo.findByIdWithRole(id).orElseThrow());}
    private static String bearer(String jwt){return "Bearer "+jwt;}
    private int integer(String q,Object... args){return jdbc.queryForObject(q,Integer.class,args);}
    private String str(String q,Object... args){return jdbc.queryForObject(q,String.class,args);}
    private long count(String q,Object... args){return jdbc.queryForObject(q,Long.class,args);}
    private static String env(String k){String v=System.getenv(k);if(v==null||v.isBlank())throw new IllegalStateException("Missing "+k);return v;}
}