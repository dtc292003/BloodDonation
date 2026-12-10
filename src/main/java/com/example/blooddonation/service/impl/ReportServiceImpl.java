package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.ReportDtos.Dashboard;
import com.example.blooddonation.enums.PermissionCode;
import com.example.blooddonation.enums.RoleName;
import com.example.blooddonation.repository.ReportRepository;
import com.example.blooddonation.service.PermissionService;
import com.example.blooddonation.service.ReportService;
import com.example.blooddonation.service.ServiceAccessSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ReportServiceImpl implements ReportService {
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private final ServiceAccessSupport access;
    private final PermissionService permissions;
    private final ReportRepository reports;

    @Override
    public Dashboard adminDashboard(Integer actorId, LocalDate from, LocalDate to) {
        var user = access.account(actorId);
        if (user.getRole().getRoleName()!=RoleName.ADMIN ||
                !permissions.hasPermission(actorId, PermissionCode.ADMIN_VIEW_REPORTS)) {
            throw ServiceAccessSupport.denied();
        }
        var range = range(from, to);
        return new Dashboard("ADMIN", null, range.from(), range.to(), VN.getId(),
                reports.adminSnapshot(), null, reports.period(0, range.from(), range.to()));
    }

    @Override
    public Dashboard medicalDashboard(Integer actorId, LocalDate from, LocalDate to) {
        var user = access.account(actorId);
        if (user.getRole().getRoleName()!=RoleName.MEDICAL || user.getMedicalUnit()==null ||
                !user.getMedicalUnit().isOperational()) throw ServiceAccessSupport.denied();
        Integer unitId = user.getMedicalUnit().getMedicalUnitId();
        if (unitId==null || unitId<=0) throw ServiceAccessSupport.denied();
        var range = range(from, to);
        return new Dashboard("MEDICAL", unitId, range.from(), range.to(), VN.getId(),
                null, reports.medicalSnapshot(unitId), reports.period(unitId, range.from(), range.to()));
    }

    private static Range range(LocalDate from, LocalDate to) {
        if (from==null && to==null) {
            to=LocalDate.now(VN); from=to.minusDays(29);
        }
        if (from==null || to==null || from.getYear()<1900 || to.getYear()>9998 ||
                from.isAfter(to) || ChronoUnit.DAYS.between(from,to)>365) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Cần cả from và to hợp lệ, from <= to, tối đa 366 ngày");
        }
        return new Range(from,to);
    }
    private record Range(LocalDate from, LocalDate to) {}
}
