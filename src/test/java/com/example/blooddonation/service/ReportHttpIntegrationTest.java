package com.example.blooddonation.service;

import com.example.blooddonation.dto.ReportDtos.PeriodSummary;
import com.example.blooddonation.repository.ReportRepository;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.support.IntegrationTestDatabase;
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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.jpa.hibernate.ddl-auto=none","spring.sql.init.mode=never","spring.flyway.enabled=false"})
@EnabledIfEnvironmentVariable(named="BD_REPORT_IT",matches="true")
@Transactional
class ReportHttpIntegrationTest {
    private static final String A="/api/reports/admin/dashboard", M="/api/reports/medical/dashboard";
    private static final LocalDate DAY=LocalDate.of(2090,5,3);
    @DynamicPropertySource static void db(DynamicPropertyRegistry r) { IntegrationTestDatabase.configure(r); }
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager em;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired ReportRepository reports;
    @Autowired WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") Filter security;
    MockMvc mvc;
    int admin,medical,staff,donor,unit,employee,profile,citizen;
    String adminToken,medicalToken,staffToken,donorToken;

    @BeforeEach void setup() {
        IntegrationTestDatabase.assertTestSchema(jdbc);
        admin=IntegrationTestDatabase.adminForUserManagement(jdbc);
        medical=envId("BD_IT_MEDICAL_USER_ID"); staff=envId("BD_IT_STAFF_USER_ID"); donor=envId("BD_IT_DONOR_USER_ID_1");
        unit=id("SELECT medical_unit_id FROM medical_unit WHERE user_id=?",medical);
        employee=id("SELECT employee_id FROM employee WHERE user_id=? AND medical_unit_id=?",staff,unit);
        citizen=id("SELECT citizen_id FROM citizen WHERE user_id=?",donor);
        profile=id("SELECT donor_profile_id FROM donor_profile WHERE citizen_id=?",citizen);
        assertEquals(1L,n("SELECT COUNT(*) FROM permission WHERE permission_code='ADMIN_VIEW_REPORTS' AND allowed_role='ADMIN'"));
        jdbc.update("""
                INSERT INTO user_permission(user_id,permission_id)
                SELECT ?,p.permission_id FROM permission p WHERE p.permission_code='ADMIN_VIEW_REPORTS' AND p.allowed_role='ADMIN'
                AND NOT EXISTS (SELECT 1 FROM user_permission up WHERE up.user_id=? AND up.permission_id=p.permission_id)
                """,admin,admin);
        em.clear();
        adminToken=token(admin); medicalToken=token(medical); staffToken=token(staff); donorToken=token(donor);
        mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
    }

    @Test void dashboardHttpAuthorizationAndScope() throws Exception {
        mvc.perform(get(A)).andExpect(status().isUnauthorized());
        mvc.perform(get(M)).andExpect(status().isUnauthorized());
        mvc.perform(get(A).header("Authorization",adminToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("ADMIN")).andExpect(jsonPath("$.adminSnapshot.accountsByRole.ADMIN").isNumber());
        mvc.perform(get(M).header("Authorization",medicalToken).param("medicalUnitId","999999"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scope").value("MEDICAL"))
                .andExpect(jsonPath("$.medicalUnitId").value(unit)).andExpect(jsonPath("$.adminSnapshot").doesNotExist());
        mvc.perform(get(A).header("Authorization",medicalToken)).andExpect(status().isForbidden());
        mvc.perform(get(M).header("Authorization",adminToken)).andExpect(status().isForbidden());
        for(String token:new String[]{staffToken,donorToken}) {
            mvc.perform(get(A).header("Authorization",token)).andExpect(status().isForbidden());
            mvc.perform(get(M).header("Authorization",token)).andExpect(status().isForbidden());
        }
        mvc.perform(post(M).header("Authorization",medicalToken)).andExpect(status().isForbidden());
    }

    @Test void revokedReportPermissionTakesEffectWithoutNewToken() throws Exception {
        jdbc.update("DELETE up FROM user_permission up JOIN permission p ON p.permission_id=up.permission_id WHERE up.user_id=? AND p.permission_code='ADMIN_VIEW_REPORTS'",admin);
        em.clear();
        mvc.perform(get(A).header("Authorization",adminToken)).andExpect(status().isForbidden());
    }

    @Test void datesAndZeroFilledSeries() throws Exception {
        mvc.perform(get(M).header("Authorization",medicalToken).param("from",DAY.toString()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(M).header("Authorization",medicalToken).param("from","bad-date").param("to",DAY.toString()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(M).header("Authorization",medicalToken).param("from",DAY.toString()).param("to",DAY.minusDays(1).toString()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(M).header("Authorization",medicalToken).param("from",DAY.toString()).param("to",DAY.plusDays(366).toString()))
                .andExpect(status().isBadRequest());
        mvc.perform(get(M).header("Authorization",medicalToken).param("from",DAY.toString()).param("to",DAY.plusDays(2).toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.period.dailyDonations.length()").value(3))
                .andExpect(jsonPath("$.period.dailyDonations[0].date").value(DAY.toString()));
    }

    @Test void countsBothDonationSourcesWithoutMixingUnitsOrMultiplyingTests() throws Exception {
        // Baseline deltas avoid assuming an empty test database. All fixture writes roll back.
        var ownBefore=reports.period(unit,DAY,DAY);
        var allBefore=reports.period(0,DAY,DAY);
        int otherUnit=createOtherUnit();
        int otherEmployee=createOtherEmployee(otherUnit);
        // Boundary: start of selected date included, next-day midnight excluded.
        int ownEvent=event(unit,DAY.atStartOfDay());
        int reg=registration(ownEvent,employee,DAY.atStartOfDay());
        int eventDonation=donation(screen(reg,null,employee,DAY.atStartOfDay()),employee,DAY.atStartOfDay(),"WHOLE_BLOOD","COMPLETED",350);
        bloodTest(eventDonation,employee,DAY.atTime(10,0));
        bloodTest(eventDonation,employee,DAY.atTime(11,0));
        int ownMatch=match(unit,DAY.atTime(12,0),"COMPLETED");
        donation(screen(null,ownMatch,employee,DAY.atTime(12,0)),employee,DAY.atTime(12,0),"PLATELETS","COMPLETED",250);
        int abortedMatch=match(unit,DAY.atTime(13,0),"NOT_COMPLETED");
        donation(screen(null,abortedMatch,employee,DAY.atTime(13,0)),employee,DAY.atTime(13,0),"WHOLE_BLOOD","ABORTED",100);
        int foreignMatch=match(otherUnit,DAY.atTime(14,0),"COMPLETED");
        donation(screen(null,foreignMatch,otherEmployee,DAY.atTime(14,0)),otherEmployee,DAY.atTime(14,0),"WHOLE_BLOOD","COMPLETED",450);
        int tomorrowMatch=match(unit,DAY.plusDays(1).atStartOfDay(),"COMPLETED");
        donation(screen(null,tomorrowMatch,employee,DAY.plusDays(1).atStartOfDay()),employee,DAY.plusDays(1).atStartOfDay(),"WHOLE_BLOOD","COMPLETED",300);
        var own=reports.period(unit,DAY,DAY); var all=reports.period(0,DAY,DAY);
        assertEquals(2,own.completedDonations()-ownBefore.completedDonations());
        assertEquals(600,own.collectedVolumeMl()-ownBefore.collectedVolumeMl());
        assertEquals(1,own.checkIns()-ownBefore.checkIns());
        assertEquals(3,own.screenings()-ownBefore.screenings());
        assertEquals(2,own.publishedBloodTests()-ownBefore.publishedBloodTests());
        assertEquals(1,own.completedMatches()-ownBefore.completedMatches());
        assertEquals(2,own.requestsByStatus().get("FULFILLED")+own.requestsByStatus().get("OPEN")-
                ownBefore.requestsByStatus().get("FULFILLED")-ownBefore.requestsByStatus().get("OPEN"));
        assertEquals(350,volume(own,"EVENT",false)-volume(ownBefore,"EVENT",false));
        assertEquals(250,volume(own,"MATCH",false)-volume(ownBefore,"MATCH",false));
        assertEquals(250,volume(own,"PLATELETS",true)-volume(ownBefore,"PLATELETS",true));
        assertEquals(3,all.completedDonations()-allBefore.completedDonations());
        assertEquals(1050,all.collectedVolumeMl()-allBefore.collectedVolumeMl());
        assertEquals(450,reports.period(otherUnit,DAY,DAY).collectedVolumeMl());
        assertEquals(own.collectedVolumeMl(),own.dailyDonations().get(0).collectedVolumeMl());
        em.clear();
        mvc.perform(get(M).header("Authorization",medicalToken).param("medicalUnitId",String.valueOf(otherUnit))
                        .param("from",DAY.toString()).param("to",DAY.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.medicalUnitId").value(unit))
                .andExpect(jsonPath("$.period.collectedVolumeMl").value(own.collectedVolumeMl()));
    }
    private long volume(PeriodSummary summary,String key,boolean type) {
        return (type?summary.donationsByType():summary.donationsBySource()).get(key).collectedVolumeMl();
    }
    private int createUser(String role) {
        String email="report-it-"+UUID.randomUUID()+"@example.invalid";
        jdbc.update("""
                INSERT INTO users(full_name,email,password_hash,email_verified,user_status,created_at,updated_at,token_version,must_change_password,role_id)
                SELECT 'Report IT',?,'fixture-not-login',1,'ACTIVE',NOW(6),NOW(6),0,0,role_id FROM roles WHERE role_name=?
                """,email,role);
        return id("SELECT user_id FROM users WHERE email=?",email);
    }
    private int createOtherUnit() {
        int uid=createUser("MEDICAL"); String license="IT-"+UUID.randomUUID();
        jdbc.update("""
                INSERT INTO medical_unit(medical_unit_name,medical_unit_type,license_number,representative_name,unit_phone,unit_address,
                    approval_status,medical_unit_status,created_at,updated_at,user_id)
                VALUES('Report foreign unit','HOSPITAL',?,'Report IT','0900000000','Synthetic test','APPROVED','ACTIVE',NOW(6),NOW(6),?)
                """,license,uid);
        return id("SELECT medical_unit_id FROM medical_unit WHERE user_id=?",uid);
    }
    private int createOtherEmployee(int unitId) {
        int uid=createUser("STAFF");
        jdbc.update("""
                INSERT INTO employee(employee_code,position,employment_status,joined_at,user_id,medical_unit_id)
                VALUES(?,'Report fixture','ACTIVE',CURDATE(),?,?)
                ""","IT-"+UUID.randomUUID(),uid,unitId);
        return id("SELECT employee_id FROM employee WHERE user_id=?",uid);
    }
    private int event(int unitId,LocalDateTime t) {
        String name="Report IT "+UUID.randomUUID();
        jdbc.update("""
                INSERT INTO donation_event(event_name,medical_unit_id,donation_type,start_date_time,end_date_time,registration_deadline,
                    approval_status,event_status,created_at,updated_at)
                VALUES(?,?,'WHOLE_BLOOD',?,?,?,'APPROVED','COMPLETED',?,?)
                """,name,unitId,t,t.plusHours(4),t.minusDays(1),t.minusDays(5),t);
        return id("SELECT event_id FROM donation_event WHERE event_name=?",name);
    }
    private int registration(int eventId,int emp,LocalDateTime t) {
        String loc="Report IT "+UUID.randomUUID();
        jdbc.update("INSERT INTO donation_location(location_name,address,location_status) VALUES(?,'Synthetic IT','ACTIVE')",loc);
        int locId=id("SELECT location_id FROM donation_location WHERE location_name=?",loc);
        jdbc.update("INSERT INTO event_time_slot(event_id,location_id,start_at,end_at,capacity,slot_status) VALUES(?,?,?,?,10,'OPEN')",eventId,locId,t,t.plusHours(1));
        int slot=id("SELECT slot_id FROM event_time_slot WHERE event_id=?",eventId);
        jdbc.update("""
                INSERT INTO event_registration(event_id,slot_id,donor_profile_id,registration_status,registered_at,checked_in_at,qr_code_token,
                    checked_in_by_employee_id,reviewed_by_employee_id,reviewed_at,created_at,updated_at)
                VALUES(?,?,?,'CHECKED_IN',?,?,?,?,?,?,?,?)
                """,eventId,slot,profile,t.minusDays(2),t,UUID.randomUUID().toString(),emp,emp,t.minusDays(1),t.minusDays(2),t);
        return id("SELECT registration_id FROM event_registration WHERE event_id=? AND donor_profile_id=?",eventId,profile);
    }
    private int match(int unitId,LocalDateTime t,String status) {
        String reason="Report IT "+UUID.randomUUID();
        jdbc.update("""
                INSERT INTO blood_request(citizen_id,medical_unit_id,requested_blood_type,donation_type,reason,priority_level,
                    needed_time,request_status,contact_name,contact_phone,required_donors,request_creator_type,created_at,updated_at)
                VALUES(?,?,'O+',?,?,'NORMAL',?,?,'Synthetic IT','0900000000',1,'MEDICAL',?,?)
                """,citizen,unitId,t.getHour()==12?"PLATELETS":"WHOLE_BLOOD",reason,t.plusDays(1),
                status.equals("COMPLETED")?"FULFILLED":"OPEN",t,t);
        int req=id("SELECT request_id FROM blood_request WHERE reason=?",reason);
        jdbc.update("""
                INSERT INTO blood_match(request_id,donor_id,match_type,match_status,match_date,responded_at,accepted_date,closed_at,close_reason,created_at,updated_at)
                VALUES(?,?,'APPLICATION',?,?,?,?,?,?,?,?)
                """,req,profile,status,t,t,t,t.plusMinutes(30),status.equals("COMPLETED")?null:"Fixture aborted",t,t);
        return id("SELECT match_id FROM blood_match WHERE request_id=?",req);
    }
    private int screen(Integer reg,Integer match,int emp,LocalDateTime t) {
        jdbc.update("""
                INSERT INTO health_screening(registration_id,match_id,employee_id,screening_date,screening_weight,blood_pressure,pulse,hemoglobin,screening_conclusion,valid_until)
                VALUES(?,?,?,?,60,'120/80',75,14,'ELIGIBLE',?)
                """,reg,match,emp,t,t.plusHours(2));
        return reg!=null?id("SELECT screening_id FROM health_screening WHERE registration_id=?",reg):id("SELECT screening_id FROM health_screening WHERE match_id=?",match);
    }
    private int donation(int h,int emp,LocalDateTime t,String type,String status,int ml) {
        jdbc.update("""
                INSERT INTO donation_record(screening_id,employee_id,donation_date,finished_at,donation_type,volume_ml,donation_status,abort_reason,created_at,updated_at)
                VALUES(?,?,?,?,?,?,?,?,?,?)
                """,h,emp,t,t.plusMinutes(30),type,ml,status,status.equals("ABORTED")?"Fixture aborted":null,t,t.plusMinutes(30));
        return id("SELECT donation_id FROM donation_record WHERE screening_id=?",h);
    }
    private void bloodTest(int d,int emp,LocalDateTime t) {
        jdbc.update("""
                INSERT INTO blood_test(donation_id,employee_id,hemoglobin,hiv,hepatitis_b,hepatitis_c,syphilis,conclusion,test_date,test_blood_type,published_at,created_at,updated_at)
                VALUES(?,?,14,'NEGATIVE','NEGATIVE','NEGATIVE','NEGATIVE','QUALIFIED',?,'O+',?,?,?)
                """,d,emp,t,t,t,t);
    }
    private String token(int userId) { return "Bearer "+jwt.generateAccessToken(users.findByIdWithRole(userId).orElseThrow()); }
    private int id(String sql,Object... args) { return jdbc.queryForObject(sql,Integer.class,args); }
    private long n(String sql,Object... args) { return jdbc.queryForObject(sql,Long.class,args); }
    private static int envId(String key) { String v=System.getenv(key); if(v==null||v.isBlank())throw new IllegalStateException("Missing "+key); return Integer.parseInt(v); }
}
