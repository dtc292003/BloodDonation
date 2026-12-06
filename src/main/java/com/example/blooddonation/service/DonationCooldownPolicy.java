package com.example.blooddonation.service;

import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.DonorStatus;
import com.example.blooddonation.enums.ScreeningConclusion;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/** Tham số nghiệp vụ đồ án; không phải kết luận đủ điều kiện hiến. */
public final class DonationCooldownPolicy {
    private DonationCooldownPolicy() {}
    private static final long WHOLE_BLOOD_DAYS = 84;
    private static final long PLATELET_DAYS = 21;

    public record DonationEvidence(LocalDateTime at, DonationType type) {}
    public record ScreeningEvidence(LocalDateTime at, ScreeningConclusion conclusion,
                                    LocalDate deferralUntil) {}
    public record Assessment(DonorStatus officialStatus,
                             LocalDateTime lastDonationAt, DonationType lastDonationType,
                             LocalDateTime officialNextAllowedAt,
                             LocalDateTime nextAllowedAt, boolean requiresMedicalReview,
                             boolean meetsMinimumInterval) {
        public LocalDate lastDonationDate() {
            return lastDonationAt == null ? null : lastDonationAt.toLocalDate();
        }
        public LocalDate nextEligibleDate() {
            return officialNextAllowedAt == null ? null : officialNextAllowedAt.toLocalDate();
        }
    }

    public static Assessment evaluate(DonorStatus storedStatus,
                                      LocalDate selfDate, DonationType selfType,
                                      List<DonationEvidence> completed, List<ScreeningEvidence> screenings,
                                      LocalDateTime now) {
        Objects.requireNonNull(now, "Thiếu thời điểm đánh giá");
        Objects.requireNonNull(completed, "Thiếu danh sách lịch sử");
        Objects.requireNonNull(screenings, "Thiếu danh sách khám");
        boolean officialReview = storedStatus == null || storedStatus == DonorStatus.BLOCKED;
        LocalDateTime lastAt = null;
        DonationType lastType = null;
        LocalDateTime officialBound = null;
        boolean sameConfirmed = false;
        // Không chỉ lấy record đầu tiên: một lần hiến cũ hơn có thể còn ràng buộc.
        for (DonationEvidence d : completed) {
            if (d == null || d.at() == null || d.at().isAfter(now)) {
                officialReview = true;
                continue;
            }
            if (lastAt == null || d.at().isAfter(lastAt)) {
                lastAt = d.at();
                lastType = d.type();
            }
            if (selfDate != null && selfDate.equals(d.at().toLocalDate()) && selfType == d.type()) {
                sameConfirmed = true;
            }
            Long days = minimumDays(d.type());
            if (days == null) officialReview = true;
            else officialBound = later(officialBound, d.at().plusDays(days));
        }
        for (ScreeningEvidence s : screenings) {
            if (s == null || s.at() == null || s.at().isAfter(now) || s.conclusion() == null) {
                officialReview = true;
                continue;
            }
            switch (s.conclusion()) {
                case ELIGIBLE -> { /* Không tự động xóa chặn hoặc khoảng nghỉ cũ. */ }
                case INELIGIBLE -> officialReview = true;
                case DEFERRED -> {
                    if (s.deferralUntil() == null || s.deferralUntil().isBefore(s.at().toLocalDate())) {
                        officialReview = true;
                    } else {
                        // Quy ước: trì hoãn hết ngày DeferralUntil (múi giờ VN).
                        officialBound = later(officialBound, s.deferralUntil().plusDays(1).atStartOfDay());
                    }
                }
            }
        }
        DonorStatus officialStatus = officialReview ? DonorStatus.BLOCKED
                : officialBound != null && now.isBefore(officialBound)
                ? DonorStatus.COOLDOWN : DonorStatus.AVAILABLE;
        // Bản tự khai chỉ là căn cứ kiểm tra bổ sung, không ghi vào ngày hiến chính thức.
        boolean selfReview = (selfDate == null) != (selfType == null);
        LocalDateTime effectiveBound = officialBound;
        if (selfDate != null && selfType != null) {
            Long days = minimumDays(selfType);
            if (selfDate.isAfter(now.toLocalDate()) || days == null) {
                selfReview = true;
            } else if (!sameConfirmed) {
                // Chỉ biết ngày, không biết giờ: lấy mốc bảo thủ là đầu ngày kế tiếp.
                effectiveBound = later(effectiveBound, selfDate.plusDays(days + 1).atStartOfDay());
            }
        }
        boolean review = officialReview || selfReview;
        return new Assessment(officialStatus, lastAt, lastType,
                officialReview ? null : officialBound,
                review ? null : effectiveBound, review,
                !review && (effectiveBound == null || !now.isBefore(effectiveBound)));
    }

    private static Long minimumDays(DonationType type) {
        if (type == null) return null;
        return switch (type) {
            case WHOLE_BLOOD -> WHOLE_BLOOD_DAYS;
            case PLATELETS -> PLATELET_DAYS;
            case PLASMA, OTHER -> null; // Chưa chốt quy tắc: yêu cầu xem xét.
        };
    }
    private static LocalDateTime later(LocalDateTime a, LocalDateTime b) {
        return a == null || b.isAfter(a) ? b : a;
    }
}