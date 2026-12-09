package com.example.blooddonation.service;

import com.example.blooddonation.support.IntegrationTestDatabase;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import com.example.blooddonation.entity.Citizen;
import com.example.blooddonation.repository.CitizenRepository;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import com.example.blooddonation.entity.Role;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.RoleRepository;
import com.example.blooddonation.repository.UserRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RUN_DB_TESTS", matches = "true")
@SpringBootTest
@Transactional
class UserServiceIntegrationTest {
    @DynamicPropertySource
    static void testDatabase(DynamicPropertyRegistry registry) {
        IntegrationTestDatabase.configure(registry);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired CitizenRepository citizenRepo;


    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepo;

    @Autowired
    private RoleRepository roleRepo;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void shouldPersistUserStatusAndTokenVersionWhenAdminLocksUser() {

        // 1. Lấy ROLE có sẵn trong MySQL
        Integer adminId = IntegrationTestDatabase.adminForUserManagement(jdbc);

        Role userRole = roleRepo.findByRoleName(RoleName.USER)
                .orElseThrow();

        // 2. Tạo dữ liệu kiểm thử

        User targetUser = createTestUser(
                userRole, "User Test", "0980000002"
        );

        // 3. Thực hiện LOCK bằng Service thật
        userService.changeStatusByAdmin(
                targetUser.getUserId(),
                adminId,
                ActionType.LOCK,
                "Kiểm thử Integration Test"
        );

        // 4. Ghi SQL xuống database và xóa cache JPA
        entityManager.flush();
        entityManager.clear();

        // 5. Đọc lại trạng thái USER từ database
        User updatedUser = userRepo.findById(
                targetUser.getUserId()
        ).orElseThrow();

        assertEquals(
                UserStatus.LOCKED,
                updatedUser.getUserStatus()
        );

        assertEquals(1, updatedUser.getTokenVersion());

    }

    // Phương thức tạo tài khoản kiểm thử
    private User createTestUser(
            Role role,
            String fullName,
            String phoneNumber
    ) {
        User user = new User();

        user.setFullName(fullName);
        user.setEmail(
                "integration-" + UUID.randomUUID() + "@example.com"
        );
        user.setPasswordHash("test-only-hash");
        user.setPhoneNumber(phoneNumber);
        user.setDateOfBirth(LocalDate.of(2000, 1, 1));
        user.setGender(Gender.NAM);
        user.setEmailVerified(true);
        user.setUserStatus(UserStatus.ACTIVE);
        user.setRole(role);
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());

        User saved = userRepo.saveAndFlush(user);
        Citizen citizen = new Citizen();
        citizen.setUser(saved);
        citizenRepo.saveAndFlush(citizen);
        return saved;
    }
}
