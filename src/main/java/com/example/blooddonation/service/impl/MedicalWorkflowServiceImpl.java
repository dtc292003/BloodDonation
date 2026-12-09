package com.example.blooddonation.service.impl;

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

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MedicalWorkflowServiceImpl implements MedicalWorkflowService {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Logger LOG = LoggerFactory.getLogger(MedicalWorkflowServiceImpl.class);

    private final UserRepository userRepo;
    private final PermissionService permissionService;
    private final DonationEventRepository eventRepo;
    private final EventRegistrationRepository registrationRepo;
    private final HealthScreeningRepository screeningRepo;
    private final DonationRecordRepository donationRepo;
    private final BloodTestRepository testRepo;
    private final DonationCooldownService cooldownService;
    private final EntityManager em;

    // ======================= SCREENING =======================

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

    // ======================= DONATION =======================

    @Override
    public List<DonationQueueItem> donationQueue(Integer actorId) {
        Employee actor = staff(actorId, STAFF_RECORD_DONATIONS);
        LocalDateTime now = now();
        return screeningRepo.findForUnit(unit(actor)).stream()
                .map(h -> {
                    var record = donationRepo
                            .findByScreening_ScreeningId(h.getScreeningId())
                            .orElse(null);
                    if (record == null && !h.isEligibleAt(now)) {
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

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DonationView start(Integer actorId, StartDonationRequest request) {
        Employee actor = staff(actorId, STAFF_RECORD_DONATIONS);
        if (request == null) {
            throw bad("Thiếu dữ liệu lần hiến");
        }

        HealthScreening h = lockScreening(actor, request.screeningId());
        LocalDateTime now = now();
        requireOngoing(h.getRegistration(), now);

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

        DonationType type = h.getRegistration().getEvent().getDonationType();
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

        cooldownService.refreshOfficialStatus(d); // Đọc record COMPLETED vừa flush, cùng transaction.
        em.flush();
        return donationView(saved);
    }

    // ======================= BLOOD TEST =======================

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
        auditAfterCommit("publish", actor.getEmployeeId(), saved.getTestId());
        return testView(saved);
    }

    // ======================= DONOR (USER) =======================

    @Override
    public List<DonationView> myDonations(Integer actorId) {
        User u = account(actorId, RoleName.USER);
        return donationRepo.findHistory(u.getUserId()).stream()
                .map(this::donationView)
                .toList();
    }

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

    // ======================= LOCKING =======================

    // Khóa Event -> USER sở hữu donor. Cùng khóa USER với DonorProfileService, tránh hai lần hiến song song.
    // Tất cả writer của Module 05 theo đúng thứ tự; Module 06 phải giữ cùng nguyên tắc khi mở MATCH.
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

    private HealthScreening lockScreening(Employee actor, Integer screeningId) {
        validateId(screeningId);
        HealthScreening h = screeningRepo.findById(screeningId)
                .orElseThrow(() -> missing("Sàng lọc"));
        if (h.getRegistration() == null || h.getMatch() != null) {
            throw conflict("Nghiệp vụ MATCH mở tại Module 06");
        }
        lockRegistration(actor, h.getRegistration().getRegistrationId());
        em.refresh(h);
        return h;
    }

    private DonationRecord lockDonation(Employee actor, Integer id) {
        validateId(id);
        DonationRecord d = donationRepo.findById(id)
                .orElseThrow(() -> missing("Lần hiến"));
        lockScreening(actor, d.getScreening().getScreeningId());
        em.refresh(d);
        return d;
    }

    private BloodTest lockTest(Employee actor, Integer id) {
        validateId(id);
        BloodTest t = testRepo.findById(id)
                .orElseThrow(() -> missing("Xét nghiệm"));
        lockDonation(actor, t.getDonation().getDonationId());
        em.refresh(t);
        return t;
    }

    // ======================= GUARDS =======================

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

    private void requireCompleted(DonationRecord d) {
        if (d.getDonationStatus() != DonationStatus.COMPLETED) {
            throw conflict("Chỉ mở xét nghiệm cho lần hiến hoàn tất");
        }
    }

    private void requireDraft(BloodTest t) {
        if (t.getPublishedAt() != null) {
            throw conflict("Kết quả đã công bố, không sửa hoặc công bố lại");
        }
    }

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

    // ======================= ACCOUNT / PERMISSION =======================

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

    private Integer unit(Employee e) {
        return e.getMedicalUnit().getMedicalUnitId();
    }

    private void requireUnit(Employee actor, DonationEvent event) {
        if (event == null
                || event.getMedicalUnit() == null
                || !Objects.equals(unit(actor), event.getMedicalUnit().getMedicalUnitId())) {
            throw denied("Không thuộc đơn vị thực hiện");
        }
    }

    // ======================= MAPPING =======================

    private DonorProfile donor(HealthScreening h) {
        if (h.getRegistration() != null) {
            return h.getRegistration().getDonorProfile();
        }
        if (h.getMatch() != null) {
            return h.getMatch().getDonorProfile();
        }
        throw new IllegalStateException("Sàng lọc thiếu nguồn");
    }

    private User donorUser(DonorProfile d) {
        if (d == null || d.getCitizen() == null || d.getCitizen().getUser() == null) {
            throw new IllegalStateException("Hồ sơ người hiến thiếu Citizen/User");
        }
        return d.getCitizen().getUser();
    }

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

    // ======================= AUDIT / UTIL =======================

    // EmployeeID trên BloodTest là người lập phiếu; log thêm người thao tác sau commit, không log kết quả y tế.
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

    private static LocalDateTime now() {
        return LocalDateTime.now(VN);
    }

    private static void validateId(Integer id) {
        if (id == null || id <= 0) {
            throw bad("ID không hợp lệ");
        }
    }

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