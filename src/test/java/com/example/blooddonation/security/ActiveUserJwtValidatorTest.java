package com.example.blooddonation.security;

import com.example.blooddonation.entity.Employee;
import com.example.blooddonation.enums.EmploymentStatus;
import com.example.blooddonation.enums.MedicalUnitStatus;
import com.example.blooddonation.entity.MedicalUnit;
import com.example.blooddonation.entity.Role;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.ApprovalStatus;
import com.example.blooddonation.enums.RoleName;
import com.example.blooddonation.enums.UserStatus;
import com.example.blooddonation.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ActiveUserJwtValidatorTest {

    private UserRepository userRepo;
    private ActiveUserJwtValidator validator;

    @BeforeEach
    void setUp() {
        userRepo = mock(UserRepository.class);
        validator = new ActiveUserJwtValidator(userRepo);
    }

    private User activeUser(RoleName roleName) {
        Role role = new Role();
        role.setRoleName(roleName);
        User user = new User();
        user.setUserId(1);
        user.setRole(role);
        user.setEmailVerified(true);
        user.setUserStatus(UserStatus.ACTIVE);
        user.setMustChangePassword(false);
        user.setTokenVersion(2);
        if (roleName == RoleName.ADMIN || roleName == RoleName.STAFF) {
            Employee employee = new Employee();
            employee.setUser(user);
            employee.setEmploymentStatus(EmploymentStatus.ACTIVE);
            if (roleName == RoleName.STAFF) {
                MedicalUnit unit = new MedicalUnit();
                unit.setApprovalStatus(ApprovalStatus.APPROVED);
                unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
                employee.setMedicalUnit(unit);
            }
            user.setEmployee(employee);
        }
        return user;
    }

    private void stubUser(User user) {
        when(userRepo.findByIdWithRole(1)).thenReturn(Optional.of(user));
    }

    private Jwt token(String subject, Object role, Object version,
                      Object type, boolean withExpiry) {
        Instant now = Instant.now();
        Jwt.Builder builder = Jwt.withTokenValue("unit-test-token")
                .header("alg", "HS256")
                .issuer("blooddonation")
                .issuedAt(now);
        if (subject != null) builder.subject(subject);
        if (role != null) builder.claim("role", role);
        if (version != null) builder.claim("token_version", version);
        if (type != null) builder.claim("token_type", type);
        if (withExpiry) builder.expiresAt(now.plusSeconds(900));
        return builder.build();
    }

    private Jwt validToken(RoleName role) {
        return token("1", role.name(), 2, "access", true);
    }

    @Test
    void acceptsActiveUser() {
        stubUser(activeUser(RoleName.USER));
        assertFalse(validator.validate(validToken(RoleName.USER)).hasErrors());
    }

    @Test
    void acceptsActiveAdminWithEmployee() {
        stubUser(activeUser(RoleName.ADMIN));
        assertFalse(validator.validate(validToken(RoleName.ADMIN)).hasErrors());
    }

    @Test
    void acceptsActiveStaffWithOperationalUnit() {
        stubUser(activeUser(RoleName.STAFF));
        assertFalse(validator.validate(validToken(RoleName.STAFF)).hasErrors());
    }

    @Test
    void acceptsApprovedActiveMedical() {
        User user = activeUser(RoleName.MEDICAL);
        MedicalUnit unit = new MedicalUnit();
        unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        unit.setUser(user);
        user.setMedicalUnit(unit);
        stubUser(user);
        assertFalse(validator.validate(validToken(RoleName.MEDICAL)).hasErrors());
    }

    @Test
    void rejectsMedicalWithoutUnit() {
        stubUser(activeUser(RoleName.MEDICAL));
        assertTrue(validator.validate(validToken(RoleName.MEDICAL)).hasErrors());
    }

    @Test
    void rejectsMedicalPendingApproval() {
        User user = activeUser(RoleName.MEDICAL);
        MedicalUnit unit = new MedicalUnit();
        unit.setApprovalStatus(ApprovalStatus.PENDING);
        user.setMedicalUnit(unit);
        stubUser(user);
        assertTrue(validator.validate(validToken(RoleName.MEDICAL)).hasErrors());
    }

    @Test
    void rejectsMissingUser() {
        when(userRepo.findByIdWithRole(1)).thenReturn(Optional.empty());
        assertTrue(validator.validate(validToken(RoleName.USER)).hasErrors());
    }

    @Test
    void rejectsLockedUser() {
        User user = activeUser(RoleName.USER);
        user.setUserStatus(UserStatus.LOCKED);
        stubUser(user);
        assertTrue(validator.validate(validToken(RoleName.USER)).hasErrors());
    }

    @Test
    void rejectsUnverifiedEmail() {
        User user = activeUser(RoleName.USER);
        user.setEmailVerified(false);
        stubUser(user);
        assertTrue(validator.validate(validToken(RoleName.USER)).hasErrors());
    }

    @Test
    void rejectsStaffWithTemporaryPassword() {
        User user = activeUser(RoleName.STAFF);
        user.setMustChangePassword(true);
        stubUser(user);
        assertTrue(validator.validate(validToken(RoleName.STAFF)).hasErrors());
    }

    @Test
    void rejectsRoleMismatch() {
        stubUser(activeUser(RoleName.USER));
        assertTrue(validator.validate(validToken(RoleName.ADMIN)).hasErrors());
    }

    @Test
    void rejectsMissingRole() {
        stubUser(activeUser(RoleName.USER));
        assertTrue(validator.validate(
                token("1", null, 2, "access", true)).hasErrors());
    }

    @Test
    void rejectsRoleClaimWithWrongType() {
        stubUser(activeUser(RoleName.USER));
        assertTrue(validator.validate(
                token("1", java.util.List.of("USER"), 2, "access", true)).hasErrors());
    }

    @Test
    void rejectsOldTokenVersion() {
        stubUser(activeUser(RoleName.USER));
        assertTrue(validator.validate(
                token("1", "USER", 1, "access", true)).hasErrors());
    }

    @Test
    void rejectsMissingOrMalformedTokenVersion() {
        stubUser(activeUser(RoleName.USER));
        assertTrue(validator.validate(
                token("1", "USER", null, "access", true)).hasErrors());
        assertTrue(validator.validate(
                token("1", "USER", "2", "access", true)).hasErrors());
        assertTrue(validator.validate(
                token("1", "USER", 2.5, "access", true)).hasErrors());
    }

    @Test
    void acceptsLongTokenVersion() {
        stubUser(activeUser(RoleName.USER));
        assertFalse(validator.validate(
                token("1", "USER", 2L, "access", true)).hasErrors());
    }

    @Test
    void rejectsRefreshTokenOrMissingTypeBeforeDatabaseQuery() {
        assertTrue(validator.validate(
                token("1", "USER", 2, "refresh", true)).hasErrors());
        assertTrue(validator.validate(
                token("1", "USER", 2, null, true)).hasErrors());
        verifyNoInteractions(userRepo);
    }

    @Test
    void rejectsMissingExpiryBeforeDatabaseQuery() {
        assertTrue(validator.validate(
                token("1", "USER", 2, "access", false)).hasErrors());
        verifyNoInteractions(userRepo);
    }

    @Test
    void rejectsInvalidSubjectBeforeDatabaseQuery() {
        for (String subject : new String[]{null, "abc", "0", "-1", "01", "2147483648"}) {
            assertTrue(validator.validate(
                    token(subject, "USER", 2, "access", true)).hasErrors());
        }
        verifyNoInteractions(userRepo);
    }

    @Test
    void rejectsAdminWithoutEmployee() {
        User user = activeUser(RoleName.ADMIN);
        user.setEmployee(null);
        stubUser(user);
        assertTrue(validator.validate(validToken(RoleName.ADMIN)).hasErrors());
    }

    @Test
    void rejectsStaffWithoutEmployee() {
        User user = activeUser(RoleName.STAFF);
        user.setEmployee(null);
        stubUser(user);
        assertTrue(validator.validate(validToken(RoleName.STAFF)).hasErrors());
    }

    @Test
    void rejectsStaffFromSuspendedUnit() {
        User user = activeUser(RoleName.STAFF);
        user.getEmployee().getMedicalUnit()
                .setMedicalUnitStatus(MedicalUnitStatus.SUSPENDED);
        stubUser(user);
        assertTrue(validator.validate(validToken(RoleName.STAFF)).hasErrors());
    }

    @Test
    void rejectsSuspendedEmployee() {
        User user = activeUser(RoleName.ADMIN);
        user.getEmployee().setEmploymentStatus(EmploymentStatus.SUSPENDED);
        stubUser(user);
        assertTrue(validator.validate(validToken(RoleName.ADMIN)).hasErrors());
    }

    @Test
    void rejectsSuspendedMedicalUnit() {
        User user = activeUser(RoleName.MEDICAL);
        MedicalUnit unit = new MedicalUnit();
        unit.setApprovalStatus(ApprovalStatus.APPROVED);
        unit.setMedicalUnitStatus(MedicalUnitStatus.SUSPENDED);
        unit.setUser(user);
        user.setMedicalUnit(unit);
        stubUser(user);
        assertTrue(validator.validate(validToken(RoleName.MEDICAL)).hasErrors());
    }
}