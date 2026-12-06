package com.example.blooddonation.service.impl;

import com.example.blooddonation.entity.DonorProfile;
import com.example.blooddonation.enums.DonationStatus;
import com.example.blooddonation.exception.ResourceNotFoundException;
import com.example.blooddonation.repository.DonationRecordRepository;
import com.example.blooddonation.repository.DonorProfileRepository;
import com.example.blooddonation.repository.HealthScreeningRepository;
import com.example.blooddonation.service.DonationCooldownPolicy;
import com.example.blooddonation.service.DonationCooldownService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
@RequiredArgsConstructor
public class DonationCooldownServiceImpl implements DonationCooldownService {
    private final DonationRecordRepository donationRecordRepo;
    private final DonorProfileRepository donorProfileRepo;
    private final HealthScreeningRepository healthScreeningRepo;
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Override
    @Transactional(readOnly = true)
    public CooldownResult checkCooldown(Integer donorProfileId) {
        if (donorProfileId == null || donorProfileId <= 0) {
            throw new IllegalArgumentException("DonorProfileID không hợp lệ");
        }
        DonorProfile donor = donorProfileRepo.findById(donorProfileId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hồ sơ người hiến"));
        var a = assess(donor);
        String message = a.requiresMedicalReview() ? "Cần nhân viên y tế xem xét"
                : a.meetsMinimumInterval() ? "Không còn ràng buộc khoảng nghỉ đã biết"
                : "Chưa đủ khoảng nghỉ hoặc còn thời hạn trì hoãn";
        return new CooldownResult(a.meetsMinimumInterval(), a.requiresMedicalReview(),
                a.lastDonationAt(), a.lastDonationType(), a.nextAllowedAt(), message);
    }

    @Override
    @Transactional(readOnly = true)
    public DonationCooldownPolicy.Assessment assess(DonorProfile donor) {
        if (donor == null || donor.getUser() == null || donor.getUser().getUserId() == null) {
            throw new IllegalArgumentException("Hồ sơ người hiến không hợp lệ");
        }
        List<DonationCooldownPolicy.DonationEvidence> completed = List.of();
        List<DonationCooldownPolicy.ScreeningEvidence> screenings = List.of();
        Integer id = donor.getDonorProfileId();
        if (id != null) {
            completed = donationRecordRepo
                    .findByDonorProfile_DonorProfileIdAndDonationStatusOrderByDonationDateDesc(id, DonationStatus.COMPLETED)
                    .stream().map(d -> new DonationCooldownPolicy.DonationEvidence(d.getDonationDate(), d.getDonationType()))
                    .toList();
            screenings = healthScreeningRepo.findAllForDonor(donor.getUser().getUserId(), id)
                    .stream().map(s -> new DonationCooldownPolicy.ScreeningEvidence(
                            s.getScreeningDate(), s.getScreeningConclusion(), s.getDeferralUntil()))
                    .toList();
        }
        return DonationCooldownPolicy.evaluate(donor.getDonorStatus(),
                donor.getSelfReportedLastDonationDate(), donor.getSelfReportedDonationType(),
                completed, screenings, LocalDateTime.now(VN));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void refreshOfficialStatus(DonorProfile donor) {
        var a = assess(donor);
        donor.setDonorStatus(a.officialStatus());
        donor.setLastDonationDate(a.lastDonationDate());
        donor.setNextEligibleDate(a.nextEligibleDate());
        // Không sửa availableForMatching, nhóm máu hoặc lịch sử tự khai.
    }
}