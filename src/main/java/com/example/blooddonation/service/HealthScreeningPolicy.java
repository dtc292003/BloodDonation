package com.example.blooddonation.service;

import com.example.blooddonation.enums.ScreeningConclusion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public final class HealthScreeningPolicy {

    private static final BigDecimal MAX_DECIMAL_5_2 = new BigDecimal("999.99");

    private HealthScreeningPolicy() {
    }

    public static void validateSource(
            boolean hasRegistration,
            boolean hasMatch,
            boolean hasEmployee
    ) {
        if (hasRegistration == hasMatch) {
            throw new IllegalArgumentException(
                    "Khám sàng lọc phải thuộc đúng một đăng ký hoặc kết nối");
        }
        if (!hasEmployee) {
            throw new IllegalArgumentException("Thiếu nhân viên khám sàng lọc");
        }
    }

    public static void validateResult(
            LocalDateTime screeningDate,
            BigDecimal screeningWeight,
            String bloodPressure,
            Integer pulse,
            BigDecimal hemoglobin,
            ScreeningConclusion conclusion,
            LocalDateTime validUntil,
            LocalDate deferralUntil
    ) {
        if (screeningDate == null || conclusion == null) {
            throw new IllegalArgumentException("Thiếu thời điểm hoặc kết luận khám");
        }

        validateDecimal(screeningWeight, "Cân nặng khi khám");
        validateDecimal(hemoglobin, "Hemoglobin");

        if (pulse != null && pulse <= 0) {
            throw new IllegalArgumentException("Mạch phải lớn hơn 0");
        }

        if (bloodPressure != null
                && (bloodPressure.isBlank() || bloodPressure.length() > 30)) {
            throw new IllegalArgumentException(
                    "Huyết áp không hợp lệ về định dạng lưu trữ");
        }

        if (conclusion == ScreeningConclusion.ELIGIBLE) {
            if (validUntil == null || !validUntil.isAfter(screeningDate)) {
                throw new IllegalArgumentException(
                        "Kết luận đủ điều kiện cần hạn hiệu lực sau thời điểm khám");
            }
        } else if (validUntil != null) {
            throw new IllegalArgumentException(
                    "Kết luận không đủ điều kiện không có hạn hiệu lực hiến");
        }

        if (deferralUntil != null) {
            if (conclusion != ScreeningConclusion.DEFERRED) {
                throw new IllegalArgumentException(
                        "Chỉ kết luận trì hoãn có ngày trì hoãn");
            }
            if (deferralUntil.isBefore(screeningDate.toLocalDate())) {
                throw new IllegalArgumentException(
                        "Ngày trì hoãn không được trước ngày khám");
            }
        }
    }

    private static void validateDecimal(BigDecimal value, String field) {
        if (value == null) {
            return; // CDM cho phép bỏ trống.
        }
        if (value.signum() <= 0
                || value.compareTo(MAX_DECIMAL_5_2) > 0
                || value.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException(
                    field + " phải dương và vừa DECIMAL(5,2)");
        }
    }

    public static boolean isEligibleAt(
            ScreeningConclusion conclusion,
            LocalDateTime screeningDate,
            LocalDateTime validUntil,
            LocalDateTime at
    ) {
        return conclusion == ScreeningConclusion.ELIGIBLE
                && screeningDate != null
                && validUntil != null
                && at != null
                && validUntil.isAfter(screeningDate)
                && !at.isBefore(screeningDate)
                && at.isBefore(validUntil);
    }
}