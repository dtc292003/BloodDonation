package com.example.blooddonation.service;

import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.ReportRepository;
import com.example.blooddonation.service.impl.ReportServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReportServiceTest {
    @Mock ServiceAccessSupport access;
    @Mock PermissionService permissions;
    @Mock ReportRepository reports;
    @InjectMocks ReportServiceImpl service;
    private static final LocalDate FROM=LocalDate.of(2026,12,1), TO=FROM.plusDays(9);

    private User actor(RoleName name) {
        User u=new User(); Role role=new Role(); role.setRoleName(name); u.setRole(role);
        return u;
    }
    private User medical(int id) {
        User u=actor(RoleName.MEDICAL); MedicalUnit m=new MedicalUnit(); m.setMedicalUnitId(id);
        m.setApprovalStatus(ApprovalStatus.APPROVED); m.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE);
        u.setMedicalUnit(m); return u;
    }
    private void admin() {
        when(access.account(10)).thenReturn(actor(RoleName.ADMIN));
        when(permissions.hasPermission(10,PermissionCode.ADMIN_VIEW_REPORTS)).thenReturn(true);
    }
    @Test void adminWithPermissionUsesGlobalScope() {
        admin(); var r=service.adminDashboard(10,FROM,TO);
        assertEquals("ADMIN",r.scope()); assertNull(r.medicalUnitId());
        assertEquals(FROM,r.from()); assertEquals(TO,r.to());
        verify(reports).adminSnapshot(); verify(reports).period(0,FROM,TO);
        verifyNoMoreInteractions(reports);
    }
    @Test void adminWithoutPermissionIsDeniedBeforeQueries() {
        when(access.account(10)).thenReturn(actor(RoleName.ADMIN));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> service.adminDashboard(10,FROM,TO)).getStatusCode());
        verifyNoInteractions(reports);
    }
    @Test void userCannotAccessAdminReport() {
        when(access.account(10)).thenReturn(actor(RoleName.USER));
        assertEquals(HttpStatus.FORBIDDEN,assertThrows(ResponseStatusException.class,
                () -> service.adminDashboard(10,FROM,TO)).getStatusCode());
        verifyNoInteractions(permissions,reports);
    }
    @Test void medicalUsesOnlyOwnUnitFromAccount() {
        when(access.account(20)).thenReturn(medical(7));
        var r=service.medicalDashboard(20,FROM,TO);
        assertEquals("MEDICAL",r.scope()); assertEquals(7,r.medicalUnitId()); assertNull(r.adminSnapshot());
        verify(reports).medicalSnapshot(7); verify(reports).period(7,FROM,TO);
        verifyNoMoreInteractions(reports); verifyNoInteractions(permissions);
    }
    @Test void staffCannotAccessMedicalReport() {
        when(access.account(20)).thenReturn(actor(RoleName.STAFF));
        assertEquals(HttpStatus.FORBIDDEN,assertThrows(ResponseStatusException.class,
                () -> service.medicalDashboard(20,FROM,TO)).getStatusCode());
        verifyNoInteractions(reports);
    }
    @Test void suspendedMedicalUnitIsDenied() {
        var u=medical(7); u.getMedicalUnit().setMedicalUnitStatus(MedicalUnitStatus.SUSPENDED);
        when(access.account(20)).thenReturn(u);
        assertEquals(HttpStatus.FORBIDDEN,assertThrows(ResponseStatusException.class,
                () -> service.medicalDashboard(20,FROM,TO)).getStatusCode());
        verifyNoInteractions(reports);
    }
    @Test void invalidDateRangesRejectedBeforeQueries() {
        admin();
        for (var dates:new LocalDate[][]{{FROM,null},{null,TO},{TO,FROM},{FROM,FROM.plusDays(366)}}) {
            assertEquals(HttpStatus.BAD_REQUEST,assertThrows(ResponseStatusException.class,
                    () -> service.adminDashboard(10,dates[0],dates[1])).getStatusCode());
        }
        verifyNoInteractions(reports);
    }
    @Test void defaultThirtyInclusiveDaysVietnamTime() {
        admin(); var before=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        var r=service.adminDashboard(10,null,null);
        var after=LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        assertTrue(r.to().equals(before)||r.to().equals(after)); assertEquals(r.to().minusDays(29),r.from());
        assertEquals("Asia/Ho_Chi_Minh",r.timezone());
        verify(reports).period(0,r.from(),r.to());
    }
    @Test void maximumInclusiveRangeAccepted() {
        admin(); var end=FROM.plusDays(365); service.adminDashboard(10,FROM,end);
        verify(reports).period(0,FROM,end);
    }
}
