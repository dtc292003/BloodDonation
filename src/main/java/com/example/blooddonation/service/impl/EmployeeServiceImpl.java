package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.EmployeeResponse;
import com.example.blooddonation.dto.EmployeeUpdateRequest;
import com.example.blooddonation.entity.Employee;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.EmploymentStatus;
import com.example.blooddonation.enums.RoleName;
import com.example.blooddonation.enums.UserStatus;
import com.example.blooddonation.exception.ResourceNotFoundException;
import com.example.blooddonation.repository.EmployeeRepository;
import com.example.blooddonation.repository.RefreshTokenRepository;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.security.AccountOperationalPolicy;
import com.example.blooddonation.service.EmployeeService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class EmployeeServiceImpl implements EmployeeService {

    private final EmployeeRepository employeeRepo;
    private final UserRepository userRepo;
    private final RefreshTokenRepository refreshTokenRepo;


    @Override
    @Transactional(readOnly = true)
    public List<EmployeeResponse> getStaff(Integer medicalUserId) {
        Integer unitId = requireMedical(loadActor(medicalUserId));

        return employeeRepo
                .findByMedicalUnit_MedicalUnitIdAndUser_Role_RoleNameOrderByEmployeeIdAsc(
                        unitId, RoleName.STAFF)
                .stream()
                .map(EmployeeResponse::from)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public EmployeeResponse getStaffById(Integer medicalUserId, Integer employeeId) {
        Integer unitId = requireMedical(loadActor(medicalUserId));

        Employee employee = employeeRepo.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân viên"));
        requireScopedStaff(employee, unitId);

        return EmployeeResponse.from(employee);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EmployeeResponse updateStaff(
            Integer medicalUserId,
            Integer employeeId,
            EmployeeUpdateRequest request
    ) {
        if (request == null
                || request.position() == null
                || request.position().isBlank()
                || request.position().length() > 100
                || (request.specialization() != null && request.specialization().length() > 150)) {
            throw new IllegalArgumentException("Thông tin chức vụ hoặc chuyên môn không hợp lệ");
        }

        Employee employee = lockScopedStaff(medicalUserId, employeeId);
        if (employee.getEmploymentStatus() == EmploymentStatus.LEFT) {
            throw new IllegalArgumentException("Không sửa hồ sơ nhân viên đã nghỉ việc");
        }

        employee.setPosition(request.position().trim());
        employee.setSpecialization(
                request.specialization() == null || request.specialization().isBlank()
                        ? null
                        : request.specialization().trim());

        // Chức vụ/chuyên môn không tự động cấp Permission.
        return EmployeeResponse.from(employeeRepo.save(employee));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EmployeeResponse changeEmploymentStatus(
            Integer medicalUserId,
            Integer employeeId,
            EmploymentStatus status
    ) {
        if (status == null) {
            throw new IllegalArgumentException("Thiếu trạng thái làm việc");
        }

        Employee employee = lockScopedStaff(medicalUserId, employeeId);
        EmploymentStatus old = employee.getEmploymentStatus();

        if (old == status) {
            return EmployeeResponse.from(employee);
        }
        if (old == null || old == EmploymentStatus.LEFT) {
            throw new IllegalArgumentException(
                    "Không thể đổi trạng thái nhân viên đã nghỉ việc hoặc không hợp lệ");
        }


        employee.setEmploymentStatus(status);
        User target = employee.getUser();

        if (status == EmploymentStatus.LEFT) {
            employee.setLeftAt(LocalDate.now());
            target.setUserStatus(UserStatus.LOCKED);
        }


        target.setTokenVersion(target.getTokenVersion() + 1);
        target.setUpdatedAt(LocalDateTime.now());

        employeeRepo.save(employee);
        userRepo.save(target);
        refreshTokenRepo.revokeAllByUserId(target.getUserId(), Instant.now());

        return EmployeeResponse.from(employee);
    }


    private User loadActor(Integer id) {
        if (id == null || id <= 0) {
            throw denied();
        }
        return userRepo.findByIdWithRole(id).orElseThrow(this::denied);
    }

    private Integer requireMedical(User actor) {
        if (actor == null
                || actor.getRole() == null
                || actor.getRole().getRoleName() != RoleName.MEDICAL
                || actor.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(actor.getEmailVerified())
                || actor.isMustChangePassword()
                || !AccountOperationalPolicy.allows(actor)
                || actor.getMedicalUnit().getMedicalUnitId() == null) {
            throw denied();
        }
        return actor.getMedicalUnit().getMedicalUnitId();
    }

    private void requireScopedStaff(Employee employee, Integer unitId) {
        User target = employee.getUser();

        if (target == null
                || target.getRole() == null
                || target.getRole().getRoleName() != RoleName.STAFF
                || employee.getMedicalUnit() == null
                || !Objects.equals(unitId, employee.getMedicalUnit().getMedicalUnitId())) {
            throw denied();
        }
    }

    private Employee lockScopedStaff(Integer medicalUserId, Integer employeeId) {
        if (medicalUserId == null || medicalUserId <= 0) {
            throw denied();
        }
        if (employeeId == null || employeeId <= 0) {
            throw new IllegalArgumentException("EmployeeID không hợp lệ");
        }

        // Dùng projection ID trước khi khóa để tránh load entity cũ vào persistence context.
        Integer targetId = employeeRepo.findUserIdByEmployeeId(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân viên"));
        if (medicalUserId.equals(targetId)) {
            throw denied();
        }

        int first = Math.min(medicalUserId, targetId);
        int second = Math.max(medicalUserId, targetId);

        User firstUser = userRepo.findByIdForUpdate(first).orElseThrow(this::denied);
        User secondUser = userRepo.findByIdForUpdate(second).orElseThrow(this::denied);

        User actor = first == medicalUserId ? firstUser : secondUser;
        User target = first == targetId ? firstUser : secondUser;

        Integer unitId = requireMedical(actor);

        Employee employee = employeeRepo.findByUser_UserId(targetId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhân viên"));

        if (!Objects.equals(employee.getEmployeeId(), employeeId)
                || !Objects.equals(employee.getUser().getUserId(), target.getUserId())) {
            throw denied();
        }

        requireScopedStaff(employee, unitId);
        return employee;
    }

    private AccessDeniedException denied() {
        return new AccessDeniedException("Không có quyền quản lý hồ sơ nhân viên này");
    }
}