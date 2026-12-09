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
import com.example.blooddonation.repository.RefreshTokenRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named = "RUN_DB_TESTS", matches = "true")
@SpringBootTest
class UserServiceRollbackIntegrationTest {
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

    // Thay Repository này bằng Mockito trong bài test
    @MockitoBean
    private RefreshTokenRepository refreshTokenRepo;

    private Integer targetUserId;

    @Test
    void shouldRollbackUserStatusWhenTokenRevocationFails() {

        // 1. Lấy ROLE có sẵn
        Integer adminId = IntegrationTestDatabase.adminForUserManagement(jdbc);

        Role userRole = roleRepo.findByRoleName(RoleName.USER)
                .orElseThrow();

        // 2. Tạo hai tài khoản trong MySQL

        User targetUser = createTestUser(userRole, "User Rollback Test");
        targetUserId = targetUser.getUserId();

        // 3. Giả lập lỗi khi thu hồi refresh token
        doAnswer(invocation -> {

            // Đẩy lệnh UPDATE USER xuống MySQL
            entityManager.flush();

            throw new RuntimeException(
                    "Giả lập lỗi thu hồi refresh token"
            );

        }).when(refreshTokenRepo).revokeAllByUserId(eq(targetUserId), any(Instant.class));

        // 4. Gọi Service và xác nhận có Exception
        RuntimeException exception = assertThrows(
                RuntimeException.class,
                () -> userService.changeStatusByAdmin(
                        targetUserId,
                        adminId,
                        ActionType.LOCK,
                        "Kiểm thử rollback"
                )
        );

        assertEquals(
                "Giả lập lỗi thu hồi refresh token",
                exception.getMessage()
        );

        // 5. Đọc lại USER từ MySQL sau khi transaction rollback
        User reloadedUser = userRepo.findById(targetUserId)
                .orElseThrow();

        // 6. Trạng thái phải quay về ACTIVE
        assertEquals(
                UserStatus.ACTIVE,
                reloadedUser.getUserStatus()
        );

        assertEquals(0, reloadedUser.getTokenVersion());

        // 7. Kiểm tra đã thực hiện thao tác thu hồi token
        verify(refreshTokenRepo, times(1))
                .revokeAllByUserId(eq(targetUserId), any(Instant.class));

        System.out.println(
                "USER status sau rollback: "
                        + reloadedUser.getUserStatus()
        );
    }

    // Tạo dữ liệu kiểm thử
    private User createTestUser(Role role, String fullName) {

        User user = new User();

        user.setFullName(fullName);
        user.setEmail(
                "rollback-" + UUID.randomUUID() + "@example.com"
        );
        user.setPasswordHash("test-only-hash");
        user.setPhoneNumber("0980000000");
        user.setDateOfBirth(LocalDate.of(2000, 1, 1));
        user.setGender(Gender.NAM);
        user.setEmailVerified(true);
        user.setUserStatus(UserStatus.ACTIVE);
        user.setRole(role);
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());

        User saved = userRepo.saveAndFlush(user);
        targetUserId = saved.getUserId();
        Citizen citizen = new Citizen();
        citizen.setUser(saved);
        citizenRepo.saveAndFlush(citizen);
        return saved;
    }

    // Xóa dữ liệu thử nghiệm sau khi kiểm tra
    @AfterEach
    void cleanup() {
        IntegrationTestDatabase.assertTestSchema(jdbc);

        if (targetUserId != null
                && userRepo.existsById(targetUserId)) {
            citizenRepo.findByUser_UserId(targetUserId).ifPresent(citizenRepo::delete);
            userRepo.deleteById(targetUserId);
        }

    }
}
