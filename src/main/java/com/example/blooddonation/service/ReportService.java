package com.example.blooddonation.service;

import com.example.blooddonation.dto.ReportDtos.Dashboard;
import java.time.LocalDate;

public interface ReportService {
    Dashboard adminDashboard(Integer actorId, LocalDate from, LocalDate to);
    Dashboard medicalDashboard(Integer actorId, LocalDate from, LocalDate to);
}
