package com.example.blooddonation.service;

import java.time.Instant;

import java.time.LocalDate;

import java.time.LocalDateTime;

import com.example.blooddonation.enums.ApprovalStatus;

import com.example.blooddonation.entity.Employee;
import com.example.blooddonation.enums.EmploymentStatus;
import com.example.blooddonation.enums.MedicalUnitStatus;
import com.example.blooddonation.entity.MedicalUnit;

import com.example.blooddonation.enums.Gender;

import com.example.blooddonation.dto.RegisterRequest;

import com.example.blooddonation.dto.ChangeTemporaryPasswordRequest;

import com.example.blooddonation.repository.RefreshTokenRepository;

import com.example.blooddonation.service.impl.AuthServiceImpl;

import com.example.blooddonation.dto.LoginRequest;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.UserStatus;
import com.example.blooddonation.repository.RoleRepository;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.dto.LoginResponse;
import com.example.blooddonation.entity.Role;
import com.example.blooddonation.enums.RoleName;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepo;

    @Mock
    private RoleRepository roleRepo;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private EmailOtpService emailOtpService;

    @Mock
    private JwtService jwtService;

    @Mock
    private RefreshTokenService refreshTokenService;

    @Mock
    private RefreshTokenRepository refreshTokenRepo;

    @InjectMocks
    private AuthServiceImpl authService;

    // Tạo USER giả lập để tái sử dụng
    private User createTestUser(
            UserStatus status,
            boolean emailVerified
    ) {
        User user = new User();

        user.setUserId(1);
        user.setEmail("test@gmail.com");
        user.setPasswordHash("hashed-password");
        user.setEmailVerified(emailVerified);
        user.setUserStatus(status);
        Role role = new Role();
        role.setRoleName(RoleName.USER);
        user.setRole(role);

        return user;
    }

    // TEST 1: Đăng nhập thành công
    @Test
    void shouldAuthenticateUserWithValidCredentials() {

        User user = createTestUser(
                UserStatus.ACTIVE, true
        );

        LoginRequest request = new LoginRequest(
                "test@gmail.com", "Test@123456"
        );

        when(userRepo.findByEmail("test@gmail.com"))
                .thenReturn(Optional.of(user));

        when(passwordEncoder.matches(
                "Test@123456", "hashed-password"
        )).thenReturn(true);

        User result = authService.authenticateUser(request);

        assertNotNull(result);
        assertEquals(1, result.getUserId());
        assertEquals(UserStatus.ACTIVE, result.getUserStatus());

        verify(passwordEncoder, times(1))
                .matches("Test@123456", "hashed-password");
    }

    // TEST 2: Sai mật khẩu
    @Test
    void shouldRejectLoginWithWrongPassword() {

        User user = createTestUser(
                UserStatus.ACTIVE, true
        );

        LoginRequest request = new LoginRequest(
                "test@gmail.com", "WrongPassword"
        );

        when(userRepo.findByEmail("test@gmail.com"))
                .thenReturn(Optional.of(user));

        when(passwordEncoder.matches(
                "WrongPassword", "hashed-password"
        )).thenReturn(false);

        BadCredentialsException exception = assertThrows(
                BadCredentialsException.class,
                () -> authService.authenticateUser(request)
        );

        assertEquals(
                "Email hoặc mật khẩu không đúng",
                exception.getMessage()
        );
    }

    // TEST 3: Email không tồn tại
    @Test
    void shouldRejectLoginWithUnknownEmail() {

        LoginRequest request = new LoginRequest(
                "unknown@gmail.com", "Test@123456"
        );

        when(userRepo.findByEmail("unknown@gmail.com"))
                .thenReturn(Optional.empty());

        BadCredentialsException exception = assertThrows(
                BadCredentialsException.class,
                () -> authService.authenticateUser(request)
        );

        assertEquals(
                "Email hoặc mật khẩu không đúng",
                exception.getMessage()
        );

        verifyNoInteractions(passwordEncoder);
    }

    // TEST 4: Email chưa xác minh
    @Test
    void shouldRejectLoginWhenEmailNotVerified() {

        User user = createTestUser(
                UserStatus.PENDING_EMAIL, false
        );

        LoginRequest request = new LoginRequest(
                "test@gmail.com", "Test@123456"
        );

        when(userRepo.findByEmail("test@gmail.com"))
                .thenReturn(Optional.of(user));

        when(passwordEncoder.matches(
                "Test@123456", "hashed-password"
        )).thenReturn(true);

        DisabledException exception = assertThrows(
                DisabledException.class,
                () -> authService.authenticateUser(request)
        );

        assertEquals(
                "Tài khoản chưa được phép đăng nhập",
                exception.getMessage()
        );
    }

    // TEST 5: Tài khoản bị khóa
    @Test
    void shouldRejectLoginWhenUserLocked() {

        User user = createTestUser(
                UserStatus.LOCKED, true
        );

        LoginRequest request = new LoginRequest(
                "test@gmail.com", "Test@123456"
        );

        when(userRepo.findByEmail("test@gmail.com"))
                .thenReturn(Optional.of(user));

        when(passwordEncoder.matches(
                "Test@123456", "hashed-password"
        )).thenReturn(true);

        LockedException exception = assertThrows(
                LockedException.class,
                () -> authService.authenticateUser(request)
        );

        assertEquals(
                "Tài khoản đã bị khóa",
                exception.getMessage()
        );
    }

    // TEST 6: MEDICAL chưa được duyệt
    @Test
    void shouldRejectLoginWhenMedicalPendingApproval() {

        User user = createTestUser(
                UserStatus.PENDING_APPROVAL, true
        );
        user.getRole().setRoleName(RoleName.MEDICAL);

        LoginRequest request = new LoginRequest(
                "test@gmail.com", "Test@123456"
        );

        when(userRepo.findByEmail("test@gmail.com"))
                .thenReturn(Optional.of(user));

        when(passwordEncoder.matches(
                "Test@123456", "hashed-password"
        )).thenReturn(true);

        DisabledException exception = assertThrows(
                DisabledException.class,
                () -> authService.authenticateUser(request)
        );

        assertNotNull(exception.getMessage());
        assertFalse(exception.getMessage().isBlank());
    }



    @Test
    void shouldLoginAndReturnAccessToken() {

        // 1. Tạo Role USER
        Role role = new Role();
        role.setRoleName(RoleName.USER);

        // 2. Tạo tài khoản hợp lệ
        User user = createTestUser(UserStatus.ACTIVE, true);
        user.setFullName("Nguyễn Văn Test");
        user.setRole(role);

        LoginRequest request = new LoginRequest(
                "test@gmail.com",
                "Test@123456"
        );

        // 3. Giả lập tìm người dùng
        when(userRepo.findByEmailForUpdate("test@gmail.com"))
                .thenReturn(Optional.of(user));

        // 4. Giả lập xác thực mật khẩu thành công
        when(passwordEncoder.matches(
                "Test@123456",
                "hashed-password"
        )).thenReturn(true);

        // 5. Giả lập tạo Access Token
        when(jwtService.generateAccessToken(user))
                .thenReturn("test-access-token");

        when(jwtService.getAccessTokenLifetimeSeconds())
                .thenReturn(900L);

        // 6. Giả lập tạo Refresh Token
        when(refreshTokenService.issue(user))
                .thenReturn("test-refresh-token");

        // 7. Gọi AuthService.login()
        LoginResponse response = authService.login(request);

        // 8. Kiểm tra kết quả trả về
        assertNotNull(response);

        assertEquals(
                "test-access-token",
                response.accessToken()
        );

        assertEquals(
                "test-refresh-token",
                response.refreshToken()
        );

        assertEquals("Bearer", response.tokenType());
        assertEquals(900L, response.expiresInSeconds());
        assertEquals(1, response.userId());
        assertEquals("Nguyễn Văn Test", response.fullName());
        assertEquals("test@gmail.com", response.email());
        assertEquals("USER", response.role());
        assertFalse(response.mustChangePassword());
        assertNotNull(user.getLastLoginAt());
        verify(userRepo).save(user);

        // 9. Kiểm tra các Service đã được gọi
        verify(jwtService, times(1))
                .generateAccessToken(user);

        verify(refreshTokenService, times(1))
                .issue(user);
    }


    @Test
    void shouldNotGenerateTokenWhenPasswordIsWrong() {

        User user = createTestUser(UserStatus.ACTIVE, true);

        LoginRequest request = new LoginRequest(
                "test@gmail.com",
                "WrongPassword"
        );

        when(userRepo.findByEmailForUpdate("test@gmail.com"))
                .thenReturn(Optional.of(user));

        when(passwordEncoder.matches(
                "WrongPassword",
                "hashed-password"
        )).thenReturn(false);

        // Đăng nhập phải thất bại
        assertThrows(
                BadCredentialsException.class,
                () -> authService.login(request)
        );

        // Không được cấp JWT khi sai mật khẩu
        verifyNoInteractions(jwtService);
    }

    private User createPendingStaff() {
        User user = createTestUser(UserStatus.PENDING_EMAIL, false);
        user.getRole().setRoleName(RoleName.STAFF);
        user.setMustChangePassword(true);
        user.setTemporaryPasswordExpiresAt(LocalDateTime.now().plusHours(1));
        MedicalUnit unit = new MedicalUnit();
        unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);

        Employee employee = new Employee();
        employee.setUser(user);
        employee.setEmploymentStatus(EmploymentStatus.ACTIVE);
        employee.setMedicalUnit(unit);
        user.setEmployee(employee);
        return user;
    }

    @Test
    void staffFirstLoginShouldNotIssueTokens() {
        User user = createPendingStaff();
        when(userRepo.findByEmailForUpdate(user.getEmail())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Temporary@123", user.getPasswordHash())).thenReturn(true);

        LoginResponse result = authService.login(new LoginRequest(user.getEmail(), "Temporary@123"));

        assertTrue(result.mustChangePassword());
        assertEquals("STAFF", result.role());
        assertNull(result.accessToken());
        assertNull(result.refreshToken());
        assertEquals(0L, result.expiresInSeconds());
        assertEquals(UserStatus.PENDING_EMAIL, user.getUserStatus());
        assertFalse(user.getEmailVerified());
        verifyNoInteractions(jwtService, refreshTokenService);
        verify(userRepo, never()).save(any(User.class));
    }

    @Test
    void expiredTemporaryPasswordShouldBeRejected() {
        User user = createPendingStaff();
        user.setTemporaryPasswordExpiresAt(LocalDateTime.now().minusMinutes(1));
        when(userRepo.findByEmailForUpdate(user.getEmail())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Temporary@123", user.getPasswordHash())).thenReturn(true);

        assertThrows(DisabledException.class,
                () -> authService.login(new LoginRequest(user.getEmail(), "Temporary@123")));
        verifyNoInteractions(jwtService, refreshTokenService);
    }

    @Test
    void changingTemporaryPasswordShouldActivateStaffAndRevokeTokens() {
        User user = createPendingStaff();
        user.setTokenVersion(0);
        when(userRepo.findByEmailForUpdate(user.getEmail())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Temporary@123", "hashed-password")).thenReturn(true);
        when(passwordEncoder.matches("NewPassword@123", "hashed-password")).thenReturn(false);
        when(passwordEncoder.encode("NewPassword@123")).thenReturn("new-hash");

        authService.changeTemporaryPassword(new ChangeTemporaryPasswordRequest(
                user.getEmail(), "Temporary@123", "NewPassword@123"));

        assertEquals("new-hash", user.getPasswordHash());
        assertEquals(UserStatus.ACTIVE, user.getUserStatus());
        assertTrue(user.getEmailVerified());
        assertFalse(user.isMustChangePassword());
        assertNull(user.getTemporaryPasswordExpiresAt());
        assertEquals(1, user.getTokenVersion());
        verify(userRepo).save(user);
        verify(refreshTokenRepo).revokeAllByUserId(eq(user.getUserId()), any(Instant.class));
        verifyNoInteractions(jwtService, refreshTokenService);
    }

    @Test
    void sameTemporaryPasswordShouldBeRejected() {
        User user = createPendingStaff();
        when(userRepo.findByEmailForUpdate(user.getEmail())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Temporary@123", "hashed-password")).thenReturn(true);

        assertThrows(IllegalArgumentException.class,
                () -> authService.changeTemporaryPassword(new ChangeTemporaryPasswordRequest(
                        user.getEmail(), "Temporary@123", "Temporary@123")));
        assertTrue(user.isMustChangePassword());
        verify(userRepo, never()).save(any(User.class));
        verifyNoInteractions(refreshTokenRepo);
    }

    @Test
    void wrongTemporaryPasswordShouldNotActivateStaff() {
        User user = createPendingStaff();
        when(userRepo.findByEmailForUpdate(user.getEmail())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("WrongPassword", "hashed-password")).thenReturn(false);

        assertThrows(BadCredentialsException.class,
                () -> authService.changeTemporaryPassword(new ChangeTemporaryPasswordRequest(
                        user.getEmail(), "WrongPassword", "NewPassword@123")));
        assertEquals(UserStatus.PENDING_EMAIL, user.getUserStatus());
        verify(userRepo, never()).save(any(User.class));
        verifyNoInteractions(refreshTokenRepo);
    }

    @Test
    void medicalWithoutApprovedUnitCannotLogin() {
        User user = createTestUser(UserStatus.ACTIVE, true);
        user.getRole().setRoleName(RoleName.MEDICAL);
        MedicalUnit unit = new MedicalUnit();
        unit.setApprovalStatus(ApprovalStatus.PENDING);
        user.setMedicalUnit(unit);
        when(userRepo.findByEmailForUpdate(user.getEmail())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Test@123456", user.getPasswordHash())).thenReturn(true);

        assertThrows(DisabledException.class,
                () -> authService.login(new LoginRequest(user.getEmail(), "Test@123456")));
        verifyNoInteractions(jwtService, refreshTokenService);
    }

    @Test
    void publicRegistrationShouldRejectStaffAndAdmin() {
        for (RoleName role : new RoleName[]{RoleName.STAFF, RoleName.ADMIN}) {
            RegisterRequest request = new RegisterRequest("Test User", "staff@example.com",
                    "Test@123456", "0900000000", LocalDate.of(2000, 1, 1),
                    Gender.NAM, "Test", role);
            assertThrows(IllegalArgumentException.class, () -> authService.register(request));
        }
        verifyNoInteractions(userRepo, roleRepo, emailOtpService, passwordEncoder);
    }
}