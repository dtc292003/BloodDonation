package com.example.blooddonation.dto;

import com.example.blooddonation.enums.BloodTestConclusion;
import com.example.blooddonation.enums.BloodTestResult;
import com.example.blooddonation.enums.DonationStatus;
import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.ScreeningConclusion;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Các DTO (record) cho luồng nghiệp vụ y tế: sàng lọc, hiến máu, xét nghiệm.
 * Nhóm Request là dữ liệu client gửi lên (có validation), nhóm View/QueueItem là dữ liệu trả về.
 */
public final class MedicalWorkflowDtos {

    private MedicalWorkflowDtos() {
    }

    // Nhóm: sàng lọc sức khỏe

    // Dữ liệu nhân viên nhập khi sàng lọc một người hiến đã check-in vào sự kiện (nhánh registration).
    // conclusion là kết luận do nhân viên quyết định, hệ thống không tự suy ra từ các chỉ số.
    public record ScreeningRequest(
            @NotNull @Positive Integer registrationId,
            @Positive @Digits(integer = 3, fraction = 2) BigDecimal screeningWeight,
            @Size(max = 30) String bloodPressure,
            @Positive Integer pulse,
            @Positive @Digits(integer = 3, fraction = 2) BigDecimal hemoglobin,
            @NotNull ScreeningConclusion conclusion,
            LocalDateTime validUntil,
            LocalDate deferralUntil,
            @Size(max = 2000) String notes
    ) {
    }

    // Dữ liệu sàng lọc cho nhánh match (người hiến được ghép với yêu cầu máu, Module 06).
    // Giống ScreeningRequest nhưng định danh bằng matchId và bắt buộc có identityConfirmed
    // (nhân viên xác nhận đã đối chiếu đúng người hiến).
    public record MatchScreeningRequest(
            @NotNull @Positive Integer matchId,
            @NotNull Boolean identityConfirmed,
            @Positive @Digits(integer = 3, fraction = 2) BigDecimal screeningWeight,
            @Size(max = 30) String bloodPressure,
            @Positive Integer pulse,
            @Positive @Digits(integer = 3, fraction = 2) BigDecimal hemoglobin,
            @NotNull ScreeningConclusion conclusion,
            LocalDateTime validUntil,
            LocalDate deferralUntil,
            @Size(max = 2000) String notes
    ) {
    }

    // Một dòng trong hàng đợi sàng lọc của nhánh match: thông tin match, người hiến
    // và hồ sơ sàng lọc (null nếu chưa sàng lọc).
    public record MatchQueueItem(
            Integer matchId,
            Integer requestId,
            Integer donorProfileId,
            Integer userId,
            String fullName,
            ScreeningView screening
    ) {
    }

    // Hồ sơ sàng lọc trả về cho client. Đúng một trong registrationId hoặc matchId có giá trị
    // (nguồn là đăng ký sự kiện hoặc là match).
    public record ScreeningView(
            Integer screeningId,
            Integer registrationId,
            Integer matchId,
            Integer employeeId,
            LocalDateTime screeningDate,
            BigDecimal screeningWeight,
            String bloodPressure,
            Integer pulse,
            BigDecimal hemoglobin,
            ScreeningConclusion conclusion,
            LocalDateTime validUntil,
            LocalDate deferralUntil,
            String notes
    ) {
    }

    // Một dòng trong hàng đợi sàng lọc của nhánh đăng ký sự kiện: người hiến đã check-in,
    // kèm hồ sơ sàng lọc nếu đã có.
    public record RegistrationQueueItem(
            Integer registrationId,
            Integer eventId,
            String eventName,
            Integer donorProfileId,
            Integer userId,
            String fullName,
            LocalDateTime checkedInAt,
            ScreeningView screening
    ) {
    }

    // Nhóm: lần hiến máu

    // Bắt đầu một lần hiến dựa trên hồ sơ sàng lọc đã đạt.
    public record StartDonationRequest(
            @NotNull @Positive Integer screeningId,
            @Size(max = 2000) String notes
    ) {
    }

    // Kết thúc lần hiến: status chỉ là COMPLETED hoặc ABORTED.
    // COMPLETED cần volumeMl > 0 và không có abortReason; ABORTED bắt buộc có abortReason
    // (các quy tắc này được kiểm tra trong MedicalWorkflowPolicy.finish).
    public record FinishDonationRequest(
            @NotNull DonationStatus status,
            @PositiveOrZero Integer volumeMl,
            @Size(max = 30) String healthStatus,
            @Size(max = 2000) String abortReason,
            @Size(max = 2000) String notes
    ) {
    }

    // Lần hiến máu trả về cho client, kèm nguồn (registration hoặc match) và người hiến.
    public record DonationView(
            Integer donationId,
            Integer screeningId,
            Integer employeeId,
            Integer registrationId,
            Integer matchId,
            Integer donorProfileId,
            Integer userId,
            LocalDateTime donationDate,
            LocalDateTime finishedAt,
            DonationType donationType,
            Integer volumeMl,
            DonationStatus donationStatus,
            String healthStatus,
            String abortReason,
            String notes,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    // Một dòng trong hàng đợi hiến máu: hồ sơ sàng lọc đạt, người hiến
    // và lần hiến (null nếu chưa bắt đầu).
    public record DonationQueueItem(
            ScreeningView screening,
            Integer donorProfileId,
            Integer userId,
            String fullName,
            DonationView donation
    ) {
    }

    // Nhóm: xét nghiệm máu

    // Dữ liệu nhập khi lập hoặc sửa phiếu xét nghiệm (bản nháp, chưa công bố).
    // Quy tắc nhất quán, ví dụ kết luận QUALIFIED chỉ hợp lệ khi cả 4 xét nghiệm là NEGATIVE,
    // được kiểm tra trong MedicalWorkflowPolicy.test.
    public record BloodTestRequest(
            @Positive @Digits(integer = 3, fraction = 2) BigDecimal hemoglobin,
            @Size(max = 10) String testBloodType,
            @NotNull BloodTestResult hiv,
            @NotNull BloodTestResult hepatitisB,
            @NotNull BloodTestResult hepatitisC,
            @NotNull BloodTestResult syphilis,
            @NotNull BloodTestConclusion conclusion,
            @Size(max = 2000) String notes
    ) {
    }

    // Phiếu xét nghiệm trả về cho client. publishedAt khác null nghĩa là kết quả đã công bố.
    public record BloodTestView(
            Integer testId,
            Integer donationId,
            Integer employeeId,
            LocalDateTime testDate,
            BigDecimal hemoglobin,
            String testBloodType,
            BloodTestResult hiv,
            BloodTestResult hepatitisB,
            BloodTestResult hepatitisC,
            BloodTestResult syphilis,
            BloodTestConclusion conclusion,
            LocalDateTime publishedAt,
            String notes,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    // Một dòng trong hàng đợi xét nghiệm: lần hiến đã hoàn tất kèm danh sách phiếu xét nghiệm của nó.
    public record TestQueueItem(
            DonationView donation,
            List<BloodTestView> tests
    ) {
    }
}