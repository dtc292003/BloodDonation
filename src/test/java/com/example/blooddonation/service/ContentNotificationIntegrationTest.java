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
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.jpa.hibernate.ddl-auto=none","spring.sql.init.mode=never","spring.flyway.enabled=false"})
@EnabledIfEnvironmentVariable(named="BD_CONTENT_IT",matches="true")
@Transactional
class ContentNotificationIntegrationTest {
    private static final String C="/api/contents",N="/api/notifications";
    @DynamicPropertySource static void db(DynamicPropertyRegistry r) {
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
    int medical,staff,donor,other,admin,adminEmployee;
    String medicalJwt,staffJwt,donorJwt,otherJwt,adminJwt;
    @BeforeEach void setup() {
        assertEquals("blooddonation_it",jdbc.queryForObject("SELECT DATABASE()",String.class));
        medical=Integer.parseInt(env("BD_IT_MEDICAL_USER_ID"));staff=Integer.parseInt(env("BD_IT_STAFF_USER_ID"));
        donor=Integer.parseInt(env("BD_IT_DONOR_USER_ID_1"));other=Integer.parseInt(env("BD_IT_DONOR_USER_ID_2"));assertNotEquals(donor,other);
        List<Integer> admins=jdbc.queryForList("""
            SELECT u.user_id FROM users u JOIN roles r ON r.role_id=u.role_id JOIN employee e ON e.user_id=u.user_id
            WHERE r.role_name='ADMIN' AND u.user_status='ACTIVE' AND u.email_verified=1 AND u.must_change_password=0
            AND e.employment_status='ACTIVE' AND e.medical_unit_id IS NULL ORDER BY u.user_id
            """,Integer.class);
        assertFalse(admins.isEmpty(),"Missing active ADMIN fixture");admin=admins.get(0);
        adminEmployee=integer("SELECT employee_id FROM employee WHERE user_id=?",admin);
        assertEquals(1L,count("SELECT COUNT(*) FROM permission WHERE permission_code='ADMIN_MANAGE_CONTENT' AND allowed_role='ADMIN'"));
        // Grant chỉ trong transaction test và rollback; không cấp quyền trên database chính.
        jdbc.update("""
            INSERT INTO user_permission(user_id,permission_id)
            SELECT ?,p.permission_id FROM permission p WHERE p.permission_code='ADMIN_MANAGE_CONTENT' AND p.allowed_role='ADMIN'
              AND NOT EXISTS(SELECT 1 FROM user_permission up WHERE up.user_id=? AND up.permission_id=p.permission_id)
            """,admin,admin);
        em.clear();assertTrue(permissions.hasPermission(admin,PermissionCode.ADMIN_MANAGE_CONTENT));
        medicalJwt=token(medical);staffJwt=token(staff);donorJwt=token(donor);otherJwt=token(other);adminJwt=token(admin);
        mvc=MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
    }
    @Test void medicalPublishesWithoutApprovalAdminHidesAndNotifies() throws Exception {
        int id=create(medicalJwt,medical);
        mvc.perform(get(C+"/"+id).header("Authorization",donorJwt)).andExpect(status().isNotFound());
        mvc.perform(patch(C+"/"+id+"/publish").header("Authorization",medicalJwt)).andExpect(status().isOk()).andExpect(jsonPath("$.contentStatus").value("PUBLISHED"));
        assertEquals(1L,count("SELECT COUNT(*) FROM content WHERE content_id=? AND moderator_employee_id IS NULL AND published_at IS NOT NULL",id));
        mvc.perform(get(C+"/"+id).header("Authorization",donorJwt)).andExpect(status().isOk()).andExpect(jsonPath("$.contentId").value(id));
        mvc.perform(patch(C+"/"+id+"/hide").header("Authorization",medicalJwt)).andExpect(status().isForbidden());
        mvc.perform(patch(C+"/"+id+"/hide").header("Authorization",adminJwt)).andExpect(status().isOk()).andExpect(jsonPath("$.moderatorId").value(adminEmployee));
        mvc.perform(get(C+"/"+id).header("Authorization",donorJwt)).andExpect(status().isNotFound());
        mvc.perform(patch(C+"/"+id+"/publish").header("Authorization",medicalJwt)).andExpect(status().isConflict());
        assertEquals(1L,count("SELECT COUNT(*) FROM notification WHERE user_id=? AND reference_type='CONTENT' AND reference_id=? AND notification_type='CONTENT_HIDDEN'",medical,id));
    }
    @Test void contentOwnershipAndRoleEnforced() throws Exception {
        int id=create(adminJwt,admin);
        mvc.perform(get(C+"/manage/"+id).header("Authorization",medicalJwt)).andExpect(status().isForbidden());
        mvc.perform(put(C+"/"+id).header("Authorization",medicalJwt).contentType("application/json").content(body("attempt"))).andExpect(status().isForbidden());
        mvc.perform(post(C).header("Authorization",donorJwt).contentType("application/json").content(body("attempt"))).andExpect(status().isForbidden());
        mvc.perform(post(C).header("Authorization",staffJwt).contentType("application/json").content(body("attempt"))).andExpect(status().isForbidden());
        mvc.perform(get(C+"/manage").header("Authorization",donorJwt)).andExpect(status().isForbidden());
        mvc.perform(get(C)).andExpect(status().isUnauthorized());
    }
    @Test void revokedAdminPermissionDeniesManagement() throws Exception {
        jdbc.update("DELETE up FROM user_permission up JOIN permission p ON p.permission_id=up.permission_id WHERE up.user_id=? AND p.permission_code='ADMIN_MANAGE_CONTENT'",admin);em.clear();
        mvc.perform(post(C).header("Authorization",adminJwt).contentType("application/json").content(body("attempt"))).andExpect(status().isForbidden());
        mvc.perform(get(C).header("Authorization",adminJwt)).andExpect(status().isOk());
    }
    @Test void inboxOwnerOnlyAndReadOperationsIdempotent() throws Exception {
        int own=fixture(donor),foreign=fixture(other);
        mvc.perform(get(N).header("Authorization",donorJwt)).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.notificationId == "+own+")]").isNotEmpty()).andExpect(jsonPath("$[?(@.notificationId == "+foreign+")]").isEmpty());
        mvc.perform(patch(N+"/"+foreign+"/read").header("Authorization",donorJwt)).andExpect(status().isNotFound());
        mvc.perform(patch(N+"/"+own+"/read").header("Authorization",donorJwt)).andExpect(status().isOk());
        String at=jdbc.queryForObject("SELECT CAST(read_at AS CHAR) FROM notification WHERE notification_id=?",String.class,own);
        mvc.perform(patch(N+"/"+own+"/read").header("Authorization",donorJwt)).andExpect(status().isOk());
        assertEquals(at,jdbc.queryForObject("SELECT CAST(read_at AS CHAR) FROM notification WHERE notification_id=?",String.class,own));
        fixture(donor);mvc.perform(patch(N+"/read-all").header("Authorization",donorJwt)).andExpect(status().isOk());
        mvc.perform(get(N+"/unread-count").header("Authorization",donorJwt)).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(0));
        assertEquals(1L,count("SELECT COUNT(*) FROM notification WHERE notification_id=? AND is_read=0 AND read_at IS NULL",foreign));
        mvc.perform(post(N).header("Authorization",donorJwt).contentType("application/json").content("{}")).andExpect(status().isForbidden());
    }
    private int create(String jwt,int uid) throws Exception {
        String title="it-"+UUID.randomUUID();mvc.perform(post(C).header("Authorization",jwt).contentType("application/json").content(body(title))).andExpect(status().isCreated());
        return integer("SELECT content_id FROM content WHERE created_by_user_id=? AND title=?",uid,title);
    }
    private int fixture(int uid) {
        String title="it-"+UUID.randomUUID();jdbc.update("INSERT INTO notification(user_id,title,content,notification_type,is_read,created_at) VALUES(?,?,?,'TEST',0,NOW(6))",uid,title,"Synthetic notification");
        return integer("SELECT notification_id FROM notification WHERE user_id=? AND title=?",uid,title);
    }
    private String body(String title){return "{\"title\":\""+title+"\",\"body\":\"Synthetic content\",\"contentType\":\"NEWS\"}";}
    private String token(int id){return "Bearer "+jwtService.generateAccessToken(userRepo.findByIdWithRole(id).orElseThrow());}
    private int integer(String sql,Object... args){return jdbc.queryForObject(sql,Integer.class,args);}
    private long count(String sql,Object... args){return jdbc.queryForObject(sql,Long.class,args);}
    private static String env(String k){String v=System.getenv(k);if(v==null||v.isBlank())throw new IllegalStateException("Missing "+k);return v;}
}