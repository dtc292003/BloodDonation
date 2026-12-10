package com.example.blooddonation.controller;

import com.example.blooddonation.dto.ReportDtos.Dashboard;
import com.example.blooddonation.service.ReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {
    private final ReportService reports;

    @GetMapping("/admin/dashboard")
    public Dashboard admin(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(name="from", required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name="to", required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.adminDashboard(ContentController.actor(jwt), from, to);
    }

    @GetMapping("/medical/dashboard")
    public Dashboard medical(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(name="from", required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name="to", required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.medicalDashboard(ContentController.actor(jwt), from, to);
    }
}
