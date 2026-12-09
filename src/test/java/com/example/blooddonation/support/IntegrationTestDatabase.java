package com.example.blooddonation.support;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;

import static org.junit.jupiter.api.Assertions.*;

/** Chỉ dùng database test, không fallback sang database chính. */
public final class IntegrationTestDatabase {
    private IntegrationTestDatabase() {}

    public static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () ->
                "jdbc:mysql://localhost:3306/blooddonation_it?serverTimezone=Asia/Ho_Chi_Minh");
        registry.add("spring.datasource.username", () -> env("BD_IT_DB_USER"));
        registry.add("spring.datasource.password", () -> env("BD_IT_DB_PASSWORD"));
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "none");
        registry.add("spring.sql.init.mode", () -> "never");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing " + name);
        return value;
    }

    public static void assertTestSchema(JdbcTemplate jdbc) {
        assertEquals("blooddonation_it", jdbc.queryForObject("SELECT DATABASE()", String.class));
    }

    public static Integer adminForUserManagement(JdbcTemplate jdbc) {
        assertTestSchema(jdbc);
        var ids = jdbc.queryForList("""
                SELECT DISTINCT u.user_id FROM users u
                JOIN roles r ON r.role_id=u.role_id
                JOIN employee e ON e.user_id=u.user_id
                JOIN user_permission up ON up.user_id=u.user_id
                JOIN permission p ON p.permission_id=up.permission_id
                WHERE r.role_name='ADMIN' AND u.user_status='ACTIVE'
                  AND u.email_verified=1 AND u.must_change_password=0
                  AND e.employment_status='ACTIVE' AND e.medical_unit_id IS NULL
                  AND p.permission_code='ADMIN_MANAGE_USERS' AND p.allowed_role='ADMIN'
                ORDER BY u.user_id
                """, Integer.class);
        assertFalse(ids.isEmpty(), "Cần ADMIN test đang hoạt động có ADMIN_MANAGE_USERS");
        return ids.get(0);
    }
}
