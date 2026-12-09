package com.example.blooddonation.service;

import com.example.blooddonation.dto.MedicalWorkflowDtos.BloodTestRequest;
import com.example.blooddonation.dto.MedicalWorkflowDtos.BloodTestView;
import com.example.blooddonation.dto.MedicalWorkflowDtos.DonationQueueItem;
import com.example.blooddonation.dto.MedicalWorkflowDtos.DonationView;
import com.example.blooddonation.dto.MedicalWorkflowDtos.FinishDonationRequest;
import com.example.blooddonation.dto.MedicalWorkflowDtos.MatchQueueItem;
import com.example.blooddonation.dto.MedicalWorkflowDtos.MatchScreeningRequest;
import com.example.blooddonation.dto.MedicalWorkflowDtos.RegistrationQueueItem;
import com.example.blooddonation.dto.MedicalWorkflowDtos.ScreeningRequest;
import com.example.blooddonation.dto.MedicalWorkflowDtos.ScreeningView;
import com.example.blooddonation.dto.MedicalWorkflowDtos.StartDonationRequest;
import com.example.blooddonation.dto.MedicalWorkflowDtos.TestQueueItem;

import java.util.List;

public interface MedicalWorkflowService {

    // Nhóm: sàng lọc sức khỏe

   // người hiến đã check-in tại cơ sở của nhân viên.
    List<RegistrationQueueItem> screeningQueue(Integer actorId);

    // Hàng đợi sàng lọc nhánh match: người hiến đã được ghép với yêu cầu máu (Module 06).
    List<MatchQueueItem> matchScreeningQueue(Integer actorId);

    // Ghi nhận kết quả sàng lọc cho một match, kèm xác nhận đã đối chiếu danh tính người hiến.
    ScreeningView screenMatch(Integer actorId, MatchScreeningRequest request);

    // Ghi nhận kết quả sàng lọc cho một lượt đăng ký sự kiện đã check-in.
    ScreeningView screen(Integer actorId, ScreeningRequest request);

    // Nhóm: lần hiến máu

    // Hàng đợi hiến máu: các hồ sơ sàng lọc đạt (hoặc đã có lần hiến) của cơ sở.
    List<DonationQueueItem> donationQueue(Integer actorId);

    // Bắt đầu lần hiến dựa trên hồ sơ sàng lọc đạt, tạo bản ghi trạng thái IN_PROGRESS.
    DonationView start(Integer actorId, StartDonationRequest request);

    // Kết thúc lần hiến với trạng thái COMPLETED hoặc ABORTED.
    DonationView finish(Integer actorId, Integer donationId, FinishDonationRequest request);

    // Nhóm: xét nghiệm máu

    // Hàng đợi xét nghiệm: các lần hiến đã hoàn tất kèm danh sách phiếu xét nghiệm.
    List<TestQueueItem> testQueue(Integer actorId);

    // Lập phiếu xét nghiệm (bản nháp) cho một lần hiến đã hoàn tất.
    BloodTestView recordTest(Integer actorId, Integer donationId, BloodTestRequest request);

    // Sửa phiếu xét nghiệm khi chưa công bố.
    BloodTestView updateTest(Integer actorId, Integer testId, BloodTestRequest request);

    // Công bố kết quả xét nghiệm để người hiến xem được; sau khi công bố không sửa được nữa.
    BloodTestView publishTest(Integer actorId, Integer testId);

    // Nhóm: dành cho người hiến (USER)

    // Lịch sử các lần hiến của chính người đăng nhập.
    List<DonationView> myDonations(Integer actorId);

    // Các kết quả xét nghiệm đã công bố của chính người đăng nhập.
    List<BloodTestView> myBloodTests(Integer actorId);
}