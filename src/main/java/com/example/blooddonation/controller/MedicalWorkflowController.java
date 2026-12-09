package com.example.blooddonation.controller;

import com.example.blooddonation.dto.MedicalWorkflowDtos.*;
import com.example.blooddonation.service.MedicalWorkflowService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * API cho luồng nghiệp vụ y tế: sàng lọc sức khỏe, hiến máu, xét nghiệm máu.
 * Controller chỉ lấy id người dùng từ JWT rồi chuyển cho service; phân quyền theo endpoint
 * nằm ở SecurityConfig, kiểm tra nghiệp vụ nằm ở MedicalWorkflowService.
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MedicalWorkflowController {

    private final MedicalWorkflowService service;

    // Nhóm: sàng lọc sức khỏe

    // GET /api/health-screenings/queue: hàng đợi sàng lọc nhánh đăng ký sự kiện (người hiến đã check-in).
    @GetMapping("/health-screenings/queue")
    public List<RegistrationQueueItem> screeningQueue(@AuthenticationPrincipal Jwt jwt) {
        return service.screeningQueue(actor(jwt));
    }

    // POST /api/health-screenings: ghi nhận kết quả sàng lọc cho một lượt đăng ký, trả về 201.
    @PostMapping("/health-screenings")
    @ResponseStatus(HttpStatus.CREATED)
    public ScreeningView screen(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ScreeningRequest request
    ) {
        return service.screen(actor(jwt), request);
    }

    // GET /api/health-screenings/matches/queue: hàng đợi sàng lọc nhánh match (người hiến được ghép với yêu cầu máu).
    @GetMapping("/health-screenings/matches/queue")
    public List<MatchQueueItem> matchScreeningQueue(@AuthenticationPrincipal Jwt jwt) {
        return service.matchScreeningQueue(actor(jwt));
    }

    // POST /api/health-screenings/matches: ghi nhận kết quả sàng lọc cho một match, trả về 201.
    @PostMapping("/health-screenings/matches")
    @ResponseStatus(HttpStatus.CREATED)
    public ScreeningView screenMatch(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody MatchScreeningRequest request
    ) {
        return service.screenMatch(actor(jwt), request);
    }

    // Nhóm: lần hiến máu

    // GET /api/donation-records/queue: hàng đợi hiến máu của cơ sở y tế.
    @GetMapping("/donation-records/queue")
    public List<DonationQueueItem> donationQueue(@AuthenticationPrincipal Jwt jwt) {
        return service.donationQueue(actor(jwt));
    }

    // POST /api/donation-records: bắt đầu một lần hiến từ hồ sơ sàng lọc đạt, trả về 201.
    @PostMapping("/donation-records")
    @ResponseStatus(HttpStatus.CREATED)
    public DonationView start(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody StartDonationRequest request
    ) {
        return service.start(actor(jwt), request);
    }

    // PATCH /api/donation-records/{donationId}/finish: kết thúc lần hiến (COMPLETED hoặc ABORTED).
    @PatchMapping("/donation-records/{donationId}/finish")
    public DonationView finish(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer donationId,
            @Valid @RequestBody FinishDonationRequest request
    ) {
        return service.finish(actor(jwt), donationId, request);
    }

    // Nhóm: xét nghiệm máu

    // GET /api/blood-tests/queue: hàng đợi xét nghiệm (các lần hiến đã hoàn tất kèm phiếu xét nghiệm).
    @GetMapping("/blood-tests/queue")
    public List<TestQueueItem> testQueue(@AuthenticationPrincipal Jwt jwt) {
        return service.testQueue(actor(jwt));
    }

    // POST /api/blood-tests/donations/{donationId}: lập phiếu xét nghiệm (bản nháp) cho một lần hiến, trả về 201.
    @PostMapping("/blood-tests/donations/{donationId}")
    @ResponseStatus(HttpStatus.CREATED)
    public BloodTestView recordTest(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer donationId,
            @Valid @RequestBody BloodTestRequest request
    ) {
        return service.recordTest(actor(jwt), donationId, request);
    }

    // PUT /api/blood-tests/{testId}: sửa phiếu xét nghiệm khi chưa công bố.
    @PutMapping("/blood-tests/{testId}")
    public BloodTestView updateTest(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer testId,
            @Valid @RequestBody BloodTestRequest request
    ) {
        return service.updateTest(actor(jwt), testId, request);
    }

    // PATCH /api/blood-tests/{testId}/publish: công bố kết quả để người hiến xem được.
    @PatchMapping("/blood-tests/{testId}/publish")
    public BloodTestView publishTest(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer testId
    ) {
        return service.publishTest(actor(jwt), testId);
    }

    // Nhóm: dành cho người hiến (USER)

    // GET /api/donation-records/me: lịch sử các lần hiến của chính người đăng nhập.
    @GetMapping("/donation-records/me")
    public List<DonationView> myDonations(@AuthenticationPrincipal Jwt jwt) {
        return service.myDonations(actor(jwt));
    }

    // GET /api/blood-tests/me: các kết quả xét nghiệm đã công bố của chính người đăng nhập.
    @GetMapping("/blood-tests/me")
    public List<BloodTestView> myBloodTests(@AuthenticationPrincipal Jwt jwt) {
        return service.myBloodTests(actor(jwt));
    }

    // Nhóm: tiện ích

    // Lấy id người dùng từ subject của JWT. Subject phải là số nguyên dương viết chuẩn
    // (không có số 0 đứng đầu, không dấu +), nếu không trả về 401.
    // Integer.parseInt(null) ném NumberFormatException nên jwt hoặc subject null cũng rơi vào 401.
    private Integer actor(Jwt jwt) {
        try {
            String subject = jwt == null ? null : jwt.getSubject();
            int id = Integer.parseInt(subject);
            if (id <= 0 || !Integer.toString(id).equals(subject)) {
                throw new NumberFormatException();
            }
            return id;
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Token không hợp lệ");
        }
    }
}