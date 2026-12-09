package com.example.blooddonation.controller;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.enums.EmploymentStatus;
import com.example.blooddonation.enums.PermissionCode;
import com.example.blooddonation.service.EmployeeService;
import com.example.blooddonation.service.StaffService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EmployeeControllerTest {
    private final EmployeeService employees = mock(EmployeeService.class);
    private final StaffService staff = mock(StaffService.class);
    private final EmployeeController controller = new EmployeeController(employees, staff);
    private Jwt token() { return Jwt.withTokenValue("unit-test").header("alg","none").subject("10").build(); }

    @Test void createUsesJwtSubjectAndReturnsCreated() {
        var request = new CreateStaffRequest("staff@example.com", List.of(PermissionCode.STAFF_CHECK_IN));
        assertEquals(HttpStatus.CREATED, controller.create(token(),request).getStatusCode());
        verify(staff).createStaff(10,request);
    }
    @Test void forwardsEmploymentStatus() {
        controller.status(token(),30,new EmployeeStatusRequest(EmploymentStatus.SUSPENDED));
        verify(employees).changeEmploymentStatus(10,30,EmploymentStatus.SUSPENDED);
    }
    @Test void rejectsMissingJwt() {
        assertThrows(AccessDeniedException.class, () -> controller.list(null));
        verifyNoInteractions(employees,staff);
    }
}