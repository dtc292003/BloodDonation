package com.example.blooddonation.service;

import com.example.blooddonation.dto.MedicalWorkflowDtos.BloodTestRequest;
import com.example.blooddonation.dto.MedicalWorkflowDtos.FinishDonationRequest;
import com.example.blooddonation.enums.BloodTestConclusion;
import com.example.blooddonation.enums.BloodTestResult;
import com.example.blooddonation.enums.DonationStatus;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;

/** Quy tắc dữ liệu và trạng thái, không phải thuật toán chẩn đoán y tế. */
public final class MedicalWorkflowPolicy {

    private static final Set<String> BLOOD_TYPES =
            Set.of("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-");

    private MedicalWorkflowPolicy() {
    }

    public static String text(String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String cleaned = value.trim();
        if (cleaned.length() > max) {
            throw new IllegalArgumentException("Nội dung vượt quá độ dài cho phép");
        }
        return cleaned;
    }

    public static void finish(FinishDonationRequest r) {
        if (r == null || r.status() == null || r.status() == DonationStatus.IN_PROGRESS) {
            throw new IllegalArgumentException("Chỉ xác nhận COMPLETED hoặc ABORTED");
        }
        if (r.volumeMl() != null && r.volumeMl() < 0) {
            throw new IllegalArgumentException("Thể tích không hợp lệ");
        }

        String reason = text(r.abortReason(), 2000);

        if (r.status() == DonationStatus.COMPLETED
                && (r.volumeMl() == null || r.volumeMl() <= 0 || reason != null)) {
            throw new IllegalArgumentException(
                    "Hiến hoàn tất cần thể tích thực tế dương và không có lý do dừng");
        }
        if (r.status() == DonationStatus.ABORTED && reason == null) {
            throw new IllegalArgumentException("Hiến gián đoạn cần lý do");
        }

        text(r.healthStatus(), 30);
        text(r.notes(), 2000);
    }

    public static String bloodType(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String s = value.trim().toUpperCase(Locale.ROOT);
        if (!BLOOD_TYPES.contains(s)) {
            throw new IllegalArgumentException("Nhóm máu không hợp lệ");
        }
        return s;
    }

    public static void test(BloodTestRequest r) {
        if (r == null
                || r.conclusion() == null
                || r.hiv() == null
                || r.hepatitisB() == null
                || r.hepatitisC() == null
                || r.syphilis() == null) {
            throw new IllegalArgumentException("Thiếu trạng thái kết quả xét nghiệm");
        }

        bloodType(r.testBloodType());
        text(r.notes(), 2000);

        BigDecimal h = r.hemoglobin();
        if (h != null
                && (h.signum() <= 0
                || h.compareTo(new BigDecimal("999.99")) > 0
                || h.stripTrailingZeros().scale() > 2)) {
            throw new IllegalArgumentException("Hemoglobin không phù hợp kiểu dữ liệu");
        }

        // Không suy ra kết luận từ kết quả; chỉ từ chối tổ hợp QUALIFIED mâu thuẫn.
        if (r.conclusion() == BloodTestConclusion.QUALIFIED
                && (r.hiv() != BloodTestResult.NEGATIVE
                || r.hepatitisB() != BloodTestResult.NEGATIVE
                || r.hepatitisC() != BloodTestResult.NEGATIVE
                || r.syphilis() != BloodTestResult.NEGATIVE)) {
            throw new IllegalArgumentException(
                    "Kết luận QUALIFIED không nhất quán với các kết quả đã nhập");
        }
    }

    public static boolean requiresReviewAfterAbort(Integer volume) {
        return volume == null || volume > 0;
    }
}