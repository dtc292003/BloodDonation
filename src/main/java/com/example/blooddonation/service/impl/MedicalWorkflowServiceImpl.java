package com.example.blooddonation.service.impl;

import com.example.blooddonation.service.NotificationWriter;

import com.example.blooddonation.dto.MedicalWorkflowDtos.*;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.security.AccountOperationalPolicy;
import com.example.blooddonation.service.*;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import static com.example.blooddonation.enums.PermissionCode.*;

/**
 * Nghiệp vụ y tế (Module 05): sàng lọc sức khỏe -> hiến máu -> xét nghiệm máu.
 *
 * Mỗi hồ sơ sàng lọc có đúng một nguồn:
 * - Nhánh registration: người hiến đăng ký và check-in một sự kiện hiến máu.
 * - Nhánh match: người hiến được ghép với một yêu cầu máu (Module 06) và đã được ACCEPTED.
 *
 * Mặc định mọi method chỉ đọc (readOnly = true); method ghi dữ liệu tự khai báo @Transactional
 * riêng và khóa bi quan theo thứ tự cố định để tránh hai thao tác song song trên cùng một người hiến.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MedicalWorkflowServiceImpl implements MedicalWorkflowService {

    // Múi giờ Việt Nam, dùng cho mọi phép so sánh thời gian.
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Logger LOG = LoggerFactory.getLogger(MedicalWorkflowServiceImpl.class);

    private final UserRepository userRepo;
    private final NotificationWriter notifications;
    private final PermissionService permissionService;
    private final DonationEventRepository eventRepo;
    private final EventRegistrationRepository registrationRepo;
    private final HealthScreeningRepository screeningRepo;
    private final DonationRecordRepository donationRepo;
    private final BloodTestRepository testRepo;
    private final DonationCooldownService cooldownService;
    private final EntityManager em;
    private final MatchRepository matchRepo;
    private final BloodRequestRepository requestRepo;

    // Nhóm: sàng lọc sức khỏe - nhánh đăng ký sự kiện

    // Hàng đợi sàng lọc: các đăng ký đã check-in thuộc cơ sở của nhân viên,
    // kèm hồ sơ sàng lọc nếu đã có.
    @Override
    public List<RegistrationQueueItem> screeningQueue(Integer actorId) {
        Employee actor = staff(actorId, STAFF_HEALTH_SCREENING);
        return screeningRepo
                .findRegistrationsForUnit(unit(actor), EventRegistrationStatus.CHECKED_IN)
                .stream()
                .map(r -> {
                    var d = r.getDonorProfile();
                    var u = donorUser(d);
                    var h = screeningRepo
                            .findByRegistration_RegistrationId(r.getRegistrationId())
                            .orElse(null);
                    return new RegistrationQueueItem(
                            r.getRegistrationId(),
                            r.getEvent().getEventId(),
                            r.getEvent().getEventName(),
                            d.getDonorProfileId(),
                            u.getUserId(),
                            u.getFullName(),
                            r.getCheckedInAt(),
                            h == null ? null : screeningView(h)
                    );
                })
                .toList();
    }

    // Ghi nhận sàng lọc cho một đăng ký đã check-in.
    // Khóa theo thứ tự Event -> USER của người hiến, kiểm tra sự kiện đang diễn ra
    // và đăng ký chưa có hồ sơ sàng lọc.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ScreeningView screen(Integer actorId, ScreeningRequest request) {
        Employee actor = staff(actorId, STAFF_HEALTH_SCREENING);
        if (request == null) {
            throw bad("Thiếu dữ liệu khám");
        }

        EventRegistration r = lockRegistration(actor, request.registrationId());
        LocalDateTime now = now();
        requireOngoing(r, now);

        if (screeningRepo.existsByRegistration_RegistrationId(r.getRegistrationId())) {
            throw conflict("Đăng ký đã có hồ sơ sàng lọc");
        }

        HealthScreening h = new HealthScreening();
        h.setRegistration(r);
        h.setEmployee(actor);
        h.setScreeningDate(now);
        h.setScreeningWeight(request.screeningWeight());
        h.setBloodPressure(MedicalWorkflowPolicy.text(request.bloodPressure(), 30));
        h.setPulse(request.pulse());
        h.setHemoglobin(request.hemoglobin());
        h.setScreeningConclusion(request.conclusion());
        h.setValidUntil(request.validUntil());
        h.setDeferralUntil(request.deferralUntil());
        h.setNotes(MedicalWorkflowPolicy.text(request.notes(), 2000));
        h.validate(); // Tận dụng HealthScreeningPolicy Module 03.

        // Không tự kết luận ELIGIBLE từ chỉ số. Nhân viên chịu trách nhiệm kết luận.
        HealthScreening saved = screeningRepo.saveAndFlush(h);
        cooldownService.refreshOfficialStatus(r.getDonorProfile());
        em.flush();
        return screeningView(saved);
    }

    // Nhóm: sàng lọc sức khỏe - nhánh match (Module 06)

    // Hàng đợi sàng lọc nhánh match: các match ACCEPTED của cơ sở mà yêu cầu máu còn mở và chưa quá hạn.
    // Khóa theo thứ tự Request -> USER của người hiến (USER là cùng khóa với nhánh sự kiện).
    @Override
    public List<MatchQueueItem> matchScreeningQueue(Integer actorId) {
        Employee actor = staff(actorId, STAFF_HEALTH_SCREENING);
        return matchRepo.findForUnit(unit(actor), MatchStatus.ACCEPTED).stream()
                .filter(m -> m.getRequest().getRequestStatus() == BloodRequestStatus.OPEN
                        && m.getRequest().getNeededTime().isAfter(now()))
                .map(m -> {
                    DonorProfile d = m.getDonorProfile();
                    User u = donorUser(d);
                    HealthScreening h = screeningRepo.findByMatch_MatchId(m.getMatchId()).orElse(null);
                    return new MatchQueueItem(
                            m.getMatchId(),
                            m.getRequest().getRequestId(),
                            d.getDonorProfileId(),
                            u.getUserId(),
                            u.getFullName(),
                            h == null ? null : screeningView(h)
                    );
                })
                .toList();
    }

    // Ghi nhận sàng lọc cho một match. Nhân viên bắt buộc xác nhận đã đối chiếu danh tính người hiến.
    // Nếu kết luận không phải ELIGIBLE thì match bị đóng với trạng thái NOT_COMPLETED.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ScreeningView screenMatch(Integer actorId, MatchScreeningRequest request) {
        Employee actor = staff(actorId, STAFF_HEALTH_SCREENING);
        if (request == null || !Boolean.TRUE.equals(request.identityConfirmed())) {
            throw bad("Staff must confirm donor identity before screening");
        }

        Match m = lockMatchSource(actor, request.matchId());
        LocalDateTime at = now();
        requireMatchOpen(m, at);

        if (screeningRepo.existsByMatch_MatchId(m.getMatchId())) {
            throw conflict("Match already screened");
        }

        HealthScreening h = new HealthScreening();
        h.setMatch(m);
        h.setEmployee(actor);
        h.setScreeningDate(at);
        h.setScreeningWeight(request.screeningWeight());
        h.setBloodPressure(MedicalWorkflowPolicy.text(request.bloodPressure(), 30));
        h.setPulse(request.pulse());
        h.setHemoglobin(request.hemoglobin());
        h.setScreeningConclusion(request.conclusion());
        h.setValidUntil(request.validUntil());
        h.setDeferralUntil(request.deferralUntil());
        h.setNotes(MedicalWorkflowPolicy.text(request.notes(), 2000));
        h.validate();

        HealthScreening saved = screeningRepo.saveAndFlush(h);

        // Không đạt sàng lọc thì kết nối này không thể hoàn tất, đóng match để nhả chỗ cho người khác.
        if (request.conclusion() != ScreeningConclusion.ELIGIBLE) {
            closeMedicalMatch(m, MatchStatus.NOT_COMPLETED, "Connection not completed", at);
        }
        cooldownService.refreshOfficialStatus(m.getDonorProfile());
        em.flush();
        return screeningView(saved);
    }

    // Khóa nguồn của nhánh match theo thứ tự: BloodRequest -> USER của người hiến.
    // Khớp thứ tự khóa trong BloodRequestServiceImpl (request rồi donor), tránh deadlock.
    private Match lockMatchSource(Employee actor, Integer matchId) {
        validateId(matchId);
        Match m = matchRepo.findById(matchId).orElseThrow(() -> missing("Match"));
        requireMatchUnit(actor, m);

        BloodRequest r = requestRepo.findByIdForUpdate(m.getRequest().getRequestId())
                .orElseThrow(() -> missing("Request"));
        em.refresh(r);
        em.refresh(m);
        requireMatchUnit(actor, m);

        DonorProfile d = m.getDonorProfile();
        userRepo.findByIdForUpdate(donorUser(d).getUserId())
                .orElseThrow(() -> missing("Donor account"));
        em.refresh(d);
        em.refresh(donorUser(d));
        return m;
    }

    // Nhân viên chỉ được thao tác trên match thuộc yêu cầu máu của chính cơ sở mình.
    private void requireMatchUnit(Employee actor, Match m) {
        if (m == null
                || m.getRequest() == null
                || m.getRequest().getMedicalUnit() == null
                || !Objects.equals(unit(actor), m.getRequest().getMedicalUnit().getMedicalUnitId())) {
            throw denied("Wrong receiving unit");
        }
    }

    // Match phải còn "mở" để bắt đầu một thủ thuật y tế mới (sàng lọc hoặc bắt đầu hiến):
    // match đang ACCEPTED, yêu cầu còn OPEN và chưa quá hạn, cơ sở còn hoạt động.
    // Đồng thời kiểm tra lại người hiến (tài khoản, opt-in ghép nối, không tự ghép, nhóm máu tương thích).
    private void requireMatchOpen(Match m, LocalDateTime at) {
        BloodRequest r = m.getRequest();
        if (m.getMatchStatus() != MatchStatus.ACCEPTED
                || r.getRequestStatus() != BloodRequestStatus.OPEN
                || r.getNeededTime() == null
                || !r.getNeededTime().isAfter(at)
                || !r.getMedicalUnit().isOperational()) {
            throw conflict("Match not accepted or request closed");
        }

        DonorProfile d = m.getDonorProfile();
        User u = donorUser(d);
        if (u.getRole() == null
                || u.getRole().getRoleName() != RoleName.USER
                || u.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(u.getEmailVerified())
                || u.isMustChangePassword()
                || !Boolean.TRUE.equals(d.getAvailableForMatching())
                || Objects.equals(d.getCitizen().getCitizenId(), r.getCitizen().getCitizenId())
                || !BloodMatchingPolicy.compatible(d.getBloodTypeName(), r.getRequestedBloodType(), r.getDonationType())) {
            throw conflict("Donor no longer available for this match");
        }
    }

    // Đóng match từ phía y tế (không đạt sàng lọc, hiến gián đoạn hoặc hiến hoàn tất).
    // Chỉ đóng được match đang ACCEPTED, tránh đóng hai lần.
    private void closeMedicalMatch(Match m, MatchStatus status, String reason, LocalDateTime at) {
        if (m.getMatchStatus() != MatchStatus.ACCEPTED) {
            throw conflict("Match already closed");
        }
        m.setMatchStatus(status);
        m.setClosedAt(at);
        m.setCloseReason(reason);
        notifications.matchChanged(m);
    }

    // Sau khi một match hoàn tất: nếu số người đã hiến xong đạt số cần thì đánh dấu yêu cầu FULFILLED
    // và hủy các match còn PENDING (chưa dùng đến chỗ nào).
    // Chỗ của match ACCEPTED đã được giữ từ lúc phản hồi nên không cần đụng tới.
    private void fulfillIfReady(BloodRequest r, LocalDateTime at) {
        em.flush();
        long completed = matchRepo.countByRequest_RequestIdAndMatchStatusIn(
                r.getRequestId(), List.of(MatchStatus.COMPLETED));
        if (completed >= r.getRequiredDonors()) {
            r.setRequestStatus(BloodRequestStatus.FULFILLED);
            notifications.requestChanged(r);
            for (Match other : matchRepo.findByRequest_RequestIdOrderByMatchDateDesc(r.getRequestId())) {
                if (other.getMatchStatus() == MatchStatus.PENDING) {
                    other.setMatchStatus(MatchStatus.CANCELLED);
                    other.setClosedAt(at);
                    other.setCloseReason("Request fulfilled");
                    notifications.matchChanged(other);
                }
            }
        }
    }

    // Nhóm: lần hiến máu

    // Hàng đợi hiến máu của cơ sở, gồm cả hai nguồn. Một dòng được hiện khi:
    // - Đã có lần hiến (để theo dõi/kết thúc), hoặc
    // - Chưa có lần hiến nhưng sàng lọc còn hiệu lực và đạt; riêng nhánh match còn phải
    //   đang ACCEPTED, yêu cầu còn OPEN và chưa quá hạn.
    @Override
    public List<DonationQueueItem> donationQueue(Integer actorId) {
        Employee actor = staff(actorId, STAFF_RECORD_DONATIONS);
        LocalDateTime now = now();
        return screeningRepo.findForUnit(unit(actor)).stream()
                .map(h -> {
                    var record = donationRepo
                            .findByScreening_ScreeningId(h.getScreeningId())
                            .orElse(null);
                    if (record == null
                            && (!h.isEligibleAt(now)
                            || (h.getMatch() != null
                            && (h.getMatch().getMatchStatus() != MatchStatus.ACCEPTED
                            || h.getMatch().getRequest().getRequestStatus() != BloodRequestStatus.OPEN
                            || !h.getMatch().getRequest().getNeededTime().isAfter(now))))) {
                        return null;
                    }
                    var d = donor(h);
                    var u = donorUser(d);
                    return new DonationQueueItem(
                            screeningView(h),
                            d.getDonorProfileId(),
                            u.getUserId(),
                            u.getFullName(),
                            record == null ? null : donationView(record)
                    );
                })
                .filter(Objects::nonNull)
                .toList();
    }

    // Bắt đầu một lần hiến từ hồ sơ sàng lọc đạt. Các bước kiểm tra, theo thứ tự:
    // 1. Nguồn còn hợp lệ (sự kiện đang diễn ra hoặc match còn mở).
    // 2. Sàng lọc còn hiệu lực và đạt; chưa có lần hiến nào cho hồ sơ này.
    // 3. Người hiến không có lần hiến nào đang dở; khoảng nghỉ đạt và không cần xem xét y tế.
    // 4. Loại hiến lấy từ sự kiện hoặc từ yêu cầu máu, chỉ hỗ trợ máu toàn phần và tiểu cầu.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DonationView start(Integer actorId, StartDonationRequest request) {
        Employee actor = staff(actorId, STAFF_RECORD_DONATIONS);
        if (request == null) {
            throw bad("Thiếu dữ liệu lần hiến");
        }

        HealthScreening h = lockScreening(actor, request.screeningId());
        LocalDateTime now = now();
        if (h.getRegistration() != null) {
            requireOngoing(h.getRegistration(), now);
        } else {
            requireMatchOpen(h.getMatch(), now);
        }

        if (!h.isEligibleAt(now)) {
            throw conflict("Sàng lọc chưa đạt hoặc đã hết hiệu lực");
        }
        if (donationRepo.findByScreening_ScreeningId(h.getScreeningId()).isPresent()) {
            throw conflict("Hồ sơ sàng lọc đã có lần hiến");
        }

        DonorProfile d = donor(h);
        if (!donationRepo
                .findByDonorProfile_DonorProfileIdAndDonationStatusOrderByDonationDateDesc(
                        d.getDonorProfileId(), DonationStatus.IN_PROGRESS)
                .isEmpty()) {
            throw conflict("Người hiến đang có lần hiến chưa kết thúc");
        }

        var assessment = cooldownService.assess(d);
        if (assessment.requiresMedicalReview() || !assessment.meetsMinimumInterval()) {
            throw conflict("Khoảng nghỉ hoặc lịch sử người hiến cần được xem xét");
        }

        DonationType type = h.getRegistration() != null
                ? h.getRegistration().getEvent().getDonationType()
                : h.getMatch().getRequest().getDonationType();
        if (type != DonationType.WHOLE_BLOOD && type != DonationType.PLATELETS) {
            throw conflict("Loại hiến chưa có quy tắc khoảng nghỉ trong đồ án");
        }

        DonationRecord record = new DonationRecord();
        record.setScreening(h);
        record.setEmployee(actor);
        record.setDonationType(type);
        record.setDonationDate(now);
        record.setDonationStatus(DonationStatus.IN_PROGRESS);
        record.setNotes(MedicalWorkflowPolicy.text(request.notes(), 2000));
        return donationView(donationRepo.saveAndFlush(record));
    }

    // Kết thúc lần hiến (COMPLETED hoặc ABORTED). Chỉ nhân viên phụ trách lần hiến mới được kết thúc.
    // Với nhánh match: đóng match tương ứng (COMPLETED hoặc NOT_COMPLETED) và, nếu hoàn tất,
    // kiểm tra yêu cầu máu đã đủ người hiến chưa.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DonationView finish(Integer actorId, Integer donationId, FinishDonationRequest request) {
        Employee actor = staff(actorId, STAFF_RECORD_DONATIONS);
        MedicalWorkflowPolicy.finish(request);

        DonationRecord record = lockDonation(actor, donationId);
        if (!Objects.equals(record.getEmployee().getEmployeeId(), actor.getEmployeeId())) {
            throw denied("Chỉ nhân viên phụ trách lần hiến được xác nhận kết thúc");
        }
        if (record.getDonationStatus() != DonationStatus.IN_PROGRESS) {
            throw conflict("Lần hiến đã kết thúc");
        }

        LocalDateTime now = now();
        if (now.isBefore(record.getDonationDate())) {
            throw conflict("Thời điểm kết thúc không hợp lệ");
        }

        // Không buộc event còn OPEN: phải ghi nhận được kết quả thực tế nếu ca hiến kéo dài.
        record.setDonationStatus(request.status());
        record.setFinishedAt(now);
        record.setVolumeMl(request.volumeMl());
        record.setHealthStatus(MedicalWorkflowPolicy.text(request.healthStatus(), 30));
        record.setAbortReason(MedicalWorkflowPolicy.text(request.abortReason(), 2000));
        if (request.notes() != null) {
            record.setNotes(MedicalWorkflowPolicy.text(request.notes(), 2000));
        }

        DonationRecord saved = donationRepo.saveAndFlush(record);
        DonorProfile d = donor(saved.getScreening());

        if (saved.getDonationStatus() == DonationStatus.ABORTED
                && MedicalWorkflowPolicy.requiresReviewAfterAbort(saved.getVolumeMl())) {
            // Có/không rõ mất máu: không tự tính ngày hiến kế tiếp.
            d.setDonorStatus(DonorStatus.BLOCKED);
        }

        // Nhánh match: hiến xong thì match COMPLETED, gián đoạn thì NOT_COMPLETED (kèm lý do).
        if (saved.getScreening().getMatch() != null) {
            Match m = saved.getScreening().getMatch();
            closeMedicalMatch(
                    m,
                    saved.getDonationStatus() == DonationStatus.COMPLETED
                            ? MatchStatus.COMPLETED
                            : MatchStatus.NOT_COMPLETED,
                    saved.getDonationStatus() == DonationStatus.COMPLETED ? null : "Donation aborted",
                    now
            );
            if (m.getMatchStatus() == MatchStatus.COMPLETED) {
                fulfillIfReady(m.getRequest(), now);
            }
        }

        cooldownService.refreshOfficialStatus(d); // Đọc record COMPLETED vừa flush, cùng transaction.
        em.flush();
        notifications.donationFinished(saved);
        return donationView(saved);
    }

    // Nhóm: xét nghiệm máu

    // Hàng đợi xét nghiệm: các lần hiến COMPLETED của cơ sở, kèm danh sách phiếu xét nghiệm của từng lần.
    @Override
    public List<TestQueueItem> testQueue(Integer actorId) {
        Employee actor = staff(actorId, STAFF_RECORD_BLOOD_TESTS, STAFF_PUBLISH_BLOOD_TESTS);
        return donationRepo.findForUnit(unit(actor), DonationStatus.COMPLETED).stream()
                .map(d -> new TestQueueItem(
                        donationView(d),
                        testRepo.findByDonation_DonationIdOrderByTestDateDesc(d.getDonationId())
                                .stream()
                                .map(this::testView)
                                .toList()
                ))
                .toList();
    }

    // Lập phiếu xét nghiệm (bản nháp) cho một lần hiến đã hoàn tất.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BloodTestView recordTest(Integer actorId, Integer donationId, BloodTestRequest request) {
        Employee actor = staff(actorId, STAFF_RECORD_BLOOD_TESTS);
        MedicalWorkflowPolicy.test(request);

        DonationRecord d = lockDonation(actor, donationId);
        requireCompleted(d);

        BloodTest t = new BloodTest();
        t.setDonation(d);
        t.setEmployee(actor);
        t.setTestDate(now());
        applyTest(t, request);

        BloodTest saved = testRepo.saveAndFlush(t);
        auditAfterCommit("record", actor.getEmployeeId(), saved.getTestId());
        return testView(saved);
    }

    // Sửa phiếu xét nghiệm khi chưa công bố. Người lập phiếu ban đầu được giữ nguyên.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BloodTestView updateTest(Integer actorId, Integer testId, BloodTestRequest request) {
        Employee actor = staff(actorId, STAFF_RECORD_BLOOD_TESTS);
        MedicalWorkflowPolicy.test(request);

        BloodTest t = lockTest(actor, testId);
        requireCompleted(t.getDonation());
        requireDraft(t);

        // Giữ nguyên employee lập phiếu; người sửa nháp được log riêng.
        applyTest(t, request);

        BloodTest saved = testRepo.saveAndFlush(t);
        auditAfterCommit("update", actor.getEmployeeId(), saved.getTestId());
        return testView(saved);
    }

    // Công bố kết quả xét nghiệm (cần quyền riêng). Kiểm tra lại dữ liệu và không cho công bố
    // khi kết luận còn PENDING_REVIEW. Nếu phiếu có nhóm máu rõ ràng thì cập nhật nhóm máu cho
    // người hiến (trừ khi nhóm máu hiện tại đã được MEDICAL_VERIFIED).
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BloodTestView publishTest(Integer actorId, Integer testId) {
        Employee actor = staff(actorId, STAFF_PUBLISH_BLOOD_TESTS);

        BloodTest t = lockTest(actor, testId);
        requireCompleted(t.getDonation());
        requireDraft(t);

        MedicalWorkflowPolicy.test(new BloodTestRequest(
                t.getHemoglobin(),
                t.getTestBloodType(),
                t.getHiv(),
                t.getHepatitisB(),
                t.getHepatitisC(),
                t.getSyphilis(),
                t.getConclusion(),
                t.getNotes()
        ));
        if (t.getConclusion() == BloodTestConclusion.PENDING_REVIEW) {
            throw conflict("Kết quả còn chờ xem xét");
        }

        // Công bố không đổi nhân viên lập phiếu.
        t.setPublishedAt(now());
        BloodTest saved = testRepo.saveAndFlush(t);

        // PublishedAt là xác nhận của STAFF có quyền. Chỉ dùng nhóm máu có kết quả rõ ràng;
        // không âm thầm ghi đè nhóm máu MEDICAL_VERIFIED mâu thuẫn.
        DonorProfile d = donor(saved.getDonation().getScreening());
        String type = MedicalWorkflowPolicy.bloodType(saved.getTestBloodType());
        if (type != null && d.getBloodTypeSource() != BloodTypeSource.MEDICAL_VERIFIED) {
            d.setBloodTypeName(type);
            d.setBloodTypeSource(BloodTypeSource.MEDICAL_VERIFIED);
            d.setBloodTypeUpdatedAt(now());
        }

        // Không tự chẩn đoán bệnh, không tự kết luận loại trừ vĩnh viễn từ xét nghiệm.
        em.flush();
        notifications.bloodTestPublished(saved);
        auditAfterCommit("publish", actor.getEmployeeId(), saved.getTestId());
        return testView(saved);
    }

    // Nhóm: dành cho người hiến (USER)

    // Lịch sử các lần hiến của chính người đăng nhập (cả hai nguồn).
    @Override
    public List<DonationView> myDonations(Integer actorId) {
        User u = account(actorId, RoleName.USER);
        return donationRepo.findHistory(u.getUserId()).stream()
                .map(this::donationView)
                .toList();
    }

    // Các kết quả xét nghiệm đã công bố của chính người đăng nhập, mới nhất lên đầu.
    @Override
    public List<BloodTestView> myBloodTests(Integer actorId) {
        User u = account(actorId, RoleName.USER);
        return donationRepo.findHistory(u.getUserId()).stream()
                .flatMap(d -> testRepo
                        .findByDonation_DonationIdAndPublishedAtIsNotNullOrderByTestDateDesc(d.getDonationId())
                        .stream())
                .sorted(Comparator.comparing(BloodTest::getTestDate).reversed())
                .map(this::testView)
                .toList();
    }

    // Nhóm: khóa dữ liệu (pessimistic lock)

    // Nhánh sự kiện: khóa Event -> USER sở hữu donor. Cùng khóa USER với DonorProfileService
    // và nhánh match (lockMatchSource), nên hai lần hiến song song của cùng một người sẽ bị xếp hàng.
    // Mọi writer của Module 05 và 06 phải khóa theo đúng thứ tự này.
    private EventRegistration lockRegistration(Employee actor, Integer registrationId) {
        validateId(registrationId);
        EventRegistration r = registrationRepo.findById(registrationId)
                .orElseThrow(() -> missing("Đăng ký"));
        requireUnit(actor, r.getEvent());

        DonationEvent event = eventRepo.findByIdForUpdate(r.getEvent().getEventId())
                .orElseThrow(() -> missing("Sự kiện"));
        em.refresh(event);
        em.refresh(r);
        requireUnit(actor, r.getEvent());

        if (r.getRegistrationStatus() != EventRegistrationStatus.CHECKED_IN || r.getCheckedInAt() == null) {
            throw conflict("Người hiến chưa check-in");
        }

        DonorProfile d = r.getDonorProfile();
        User owner = donorUser(d);
        userRepo.findByIdForUpdate(owner.getUserId())
                .orElseThrow(() -> missing("Tài khoản người hiến"));
        em.refresh(d);
        return r;
    }

    // Khóa hồ sơ sàng lọc thông qua nguồn của nó: registration hoặc match (đúng một trong hai).
    // Nếu cả hai cùng có giá trị hoặc cả hai đều null thì dữ liệu hỏng, trả về 409.
    private HealthScreening lockScreening(Employee actor, Integer screeningId) {
        validateId(screeningId);
        HealthScreening h = screeningRepo.findById(screeningId)
                .orElseThrow(() -> missing("Sàng lọc"));
        if (h.getRegistration() != null && h.getMatch() == null) {
            lockRegistration(actor, h.getRegistration().getRegistrationId());
        } else if (h.getMatch() != null && h.getRegistration() == null) {
            lockMatchSource(actor, h.getMatch().getMatchId());
        } else {
            throw conflict("Invalid screening source");
        }
        em.refresh(h);
        return h;
    }

    // Khóa lần hiến thông qua hồ sơ sàng lọc của nó.
    private DonationRecord lockDonation(Employee actor, Integer id) {
        validateId(id);
        DonationRecord d = donationRepo.findById(id)
                .orElseThrow(() -> missing("Lần hiến"));
        lockScreening(actor, d.getScreening().getScreeningId());
        em.refresh(d);
        return d;
    }

    // Khóa phiếu xét nghiệm thông qua lần hiến của nó.
    private BloodTest lockTest(Employee actor, Integer id) {
        validateId(id);
        BloodTest t = testRepo.findById(id)
                .orElseThrow(() -> missing("Xét nghiệm"));
        lockDonation(actor, t.getDonation().getDonationId());
        em.refresh(t);
        return t;
    }

    // Nhóm: các điều kiện kiểm tra (guard)

    // Sự kiện phải đã duyệt, đang OPEN hoặc IN_PROGRESS, chưa kết thúc,
    // và thời điểm hiện tại không được trước thời điểm check-in.
    private void requireOngoing(EventRegistration r, LocalDateTime now) {
        DonationEvent e = r.getEvent();
        if (e.getApprovalStatus() != EventApprovalStatus.APPROVED
                || (e.getEventStatus() != EventStatus.OPEN && e.getEventStatus() != EventStatus.IN_PROGRESS)
                || e.getEndDateTime() == null
                || !now.isBefore(e.getEndDateTime())
                || now.isBefore(r.getCheckedInAt())) {
            throw conflict("Không trong thời gian thực hiện sự kiện");
        }
    }

    // Chỉ lần hiến COMPLETED mới được lập phiếu xét nghiệm.
    private void requireCompleted(DonationRecord d) {
        if (d.getDonationStatus() != DonationStatus.COMPLETED) {
            throw conflict("Chỉ mở xét nghiệm cho lần hiến hoàn tất");
        }
    }

    // Phiếu đã công bố thì không được sửa hoặc công bố lại.
    private void requireDraft(BloodTest t) {
        if (t.getPublishedAt() != null) {
            throw conflict("Kết quả đã công bố, không sửa hoặc công bố lại");
        }
    }

    // Gán dữ liệu từ request vào phiếu xét nghiệm (nhóm máu được chuẩn hóa, ghi chú được trim).
    private void applyTest(BloodTest t, BloodTestRequest r) {
        t.setHemoglobin(r.hemoglobin());
        t.setTestBloodType(MedicalWorkflowPolicy.bloodType(r.testBloodType()));
        t.setHiv(r.hiv());
        t.setHepatitisB(r.hepatitisB());
        t.setHepatitisC(r.hepatitisC());
        t.setSyphilis(r.syphilis());
        t.setConclusion(r.conclusion());
        t.setNotes(MedicalWorkflowPolicy.text(r.notes(), 2000));
    }

    // Nhóm: tài khoản và phân quyền

    // Lấy tài khoản từ id trong token và kiểm tra đúng role, đang ACTIVE, đã xác thực email,
    // không bị buộc đổi mật khẩu và đủ điều kiện hoạt động.
    private User account(Integer id, RoleName role) {
        if (id == null || id <= 0) {
            throw denied("Token không hợp lệ");
        }
        User u = userRepo.findByIdWithRole(id)
                .orElseThrow(() -> denied("Tài khoản không hợp lệ"));
        if (u.getRole() == null
                || u.getRole().getRoleName() != role
                || u.getUserStatus() != UserStatus.ACTIVE
                || !Boolean.TRUE.equals(u.getEmailVerified())
                || u.isMustChangePassword()
                || !AccountOperationalPolicy.allows(u)) {
            throw denied("Tài khoản không đủ điều kiện hoạt động");
        }
        return u;
    }

    // Lấy hồ sơ nhân viên của tài khoản STAFF, yêu cầu có ít nhất một trong các quyền truyền vào.
    private Employee staff(Integer id, PermissionCode... codes) {
        User u = account(id, RoleName.STAFF);
        Employee e = u.getEmployee();
        if (e == null
                || e.getEmployeeId() == null
                || e.getMedicalUnit() == null
                || unit(e) == null) {
            throw denied("Thiếu hồ sơ nhân viên");
        }
        for (PermissionCode code : codes) {
            if (permissionService.hasPermission(id, code)) {
                return e;
            }
        }
        throw denied("Nhân viên chưa có quyền thực hiện nghiệp vụ");
    }

    // Id cơ sở y tế của nhân viên.
    private Integer unit(Employee e) {
        return e.getMedicalUnit().getMedicalUnitId();
    }

    // Nhân viên chỉ được thao tác trên sự kiện của chính cơ sở mình (nhánh sự kiện).
    private void requireUnit(Employee actor, DonationEvent event) {
        if (event == null
                || event.getMedicalUnit() == null
                || !Objects.equals(unit(actor), event.getMedicalUnit().getMedicalUnitId())) {
            throw denied("Không thuộc đơn vị thực hiện");
        }
    }

    // Nhóm: chuyển entity sang DTO

    // Lấy người hiến của hồ sơ sàng lọc, từ nguồn registration hoặc match.
    private DonorProfile donor(HealthScreening h) {
        if (h.getRegistration() != null) {
            return h.getRegistration().getDonorProfile();
        }
        if (h.getMatch() != null) {
            return h.getMatch().getDonorProfile();
        }
        throw new IllegalStateException("Sàng lọc thiếu nguồn");
    }

    // Lấy tài khoản USER của người hiến (DonorProfile -> Citizen -> User).
    private User donorUser(DonorProfile d) {
        if (d == null || d.getCitizen() == null || d.getCitizen().getUser() == null) {
            throw new IllegalStateException("Hồ sơ người hiến thiếu Citizen/User");
        }
        return d.getCitizen().getUser();
    }

    // Chuyển HealthScreening sang ScreeningView.
    private ScreeningView screeningView(HealthScreening h) {
        return new ScreeningView(
                h.getScreeningId(),
                h.getRegistration() == null ? null : h.getRegistration().getRegistrationId(),
                h.getMatch() == null ? null : h.getMatch().getMatchId(),
                h.getEmployee().getEmployeeId(),
                h.getScreeningDate(),
                h.getScreeningWeight(),
                h.getBloodPressure(),
                h.getPulse(),
                h.getHemoglobin(),
                h.getScreeningConclusion(),
                h.getValidUntil(),
                h.getDeferralUntil(),
                h.getNotes()
        );
    }

    // Chuyển DonationRecord sang DonationView, kèm nguồn và người hiến.
    private DonationView donationView(DonationRecord d) {
        HealthScreening h = d.getScreening();
        DonorProfile p = donor(h);
        return new DonationView(
                d.getDonationId(),
                h.getScreeningId(),
                d.getEmployee().getEmployeeId(),
                h.getRegistration() == null ? null : h.getRegistration().getRegistrationId(),
                h.getMatch() == null ? null : h.getMatch().getMatchId(),
                p.getDonorProfileId(),
                donorUser(p).getUserId(),
                d.getDonationDate(),
                d.getFinishedAt(),
                d.getDonationType(),
                d.getVolumeMl(),
                d.getDonationStatus(),
                d.getHealthStatus(),
                d.getAbortReason(),
                d.getNotes(),
                d.getCreatedAt(),
                d.getUpdatedAt()
        );
    }

    // Chuyển BloodTest sang BloodTestView.
    private BloodTestView testView(BloodTest t) {
        return new BloodTestView(
                t.getTestId(),
                t.getDonation().getDonationId(),
                t.getEmployee().getEmployeeId(),
                t.getTestDate(),
                t.getHemoglobin(),
                t.getTestBloodType(),
                t.getHiv(),
                t.getHepatitisB(),
                t.getHepatitisC(),
                t.getSyphilis(),
                t.getConclusion(),
                t.getPublishedAt(),
                t.getNotes(),
                t.getCreatedAt(),
                t.getUpdatedAt()
        );
    }

    // Nhóm: ghi log và tiện ích

    // EmployeeID trên BloodTest là người lập phiếu; log thêm người thao tác sau commit, không log kết quả y tế.
    // Chỉ log sau khi transaction commit thành công, nên thao tác bị rollback sẽ không có log.
    private void auditAfterCommit(String action, Integer employeeId, Integer testId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    LOG.info("BloodTest action={} employeeId={} testId={}", action, employeeId, testId);
                }
            });
        }
    }

    // Thời điểm hiện tại theo múi giờ Việt Nam.
    private static LocalDateTime now() {
        return LocalDateTime.now(VN);
    }

    // ID phải khác null và dương.
    private static void validateId(Integer id) {
        if (id == null || id <= 0) {
            throw bad("ID không hợp lệ");
        }
    }

    // Các hàm tạo lỗi HTTP: 400 dữ liệu sai, 403 không có quyền, 409 xung đột trạng thái, 404 không tìm thấy.
    private static ResponseStatusException bad(String s) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, s);
    }

    private static ResponseStatusException denied(String s) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, s);
    }

    private static ResponseStatusException conflict(String s) {
        return new ResponseStatusException(HttpStatus.CONFLICT, s);
    }

    private static ResponseStatusException missing(String s) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy " + s);
    }
}