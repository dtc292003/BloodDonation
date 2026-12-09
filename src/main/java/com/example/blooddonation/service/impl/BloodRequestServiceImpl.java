package com.example.blooddonation.service.impl;

import com.example.blooddonation.service.NotificationWriter;

import com.example.blooddonation.dto.BloodRequestDtos.*;
import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.*;
import com.example.blooddonation.security.AccountOperationalPolicy;
import com.example.blooddonation.service.*;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

/**
 * Nghiệp vụ Yêu cầu máu (BloodRequest) và Ghép nối người hiến (Match) - Module 06.
 *
 * Luồng chính:
 * 1. Người dân (USER) hoặc cơ sở y tế (MEDICAL/STAFF) tạo yêu cầu máu.
 * 2. Người hiến ứng tuyển (APPLICATION) hoặc cơ sở mời người hiến (INVITATION) -> tạo Match PENDING.
 * 3. Bên còn lại phản hồi: chấp nhận (ACCEPTED) hoặc từ chối (REJECTED).
 * 4. Yêu cầu/match có thể bị đóng (CANCELLED) khi chưa có ca hiến đang diễn ra.
 *
 * Mặc định mọi method chỉ đọc (readOnly = true); method ghi dữ liệu tự khai báo
 * @Transactional riêng và dùng khóa bi quan để tránh xung đột khi nhiều người thao tác cùng lúc.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BloodRequestServiceImpl implements BloodRequestService {

    private final BloodRequestRepository requestRepo;
    private final NotificationWriter notifications;
    private final MatchRepository matchRepo;
    private final UserRepository userRepo;
    private final CitizenRepository citizenRepo;
    private final MedicalUnitRepository unitRepo;
    private final DonorProfileRepository donorRepo;
    private final HealthScreeningRepository screeningRepo;
    private final DonationRecordRepository donationRepo;
    private final PermissionService permissions;
    private final DonationCooldownService cooldown;
    private final EntityManager em;

    // Múi giờ Việt Nam, dùng cho mọi phép so sánh thời gian.
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    // Match "còn hiệu lực": đang chờ phản hồi hoặc đã được chấp nhận.
    private static final List<MatchStatus> ACTIVE =
            List.of(MatchStatus.PENDING, MatchStatus.ACCEPTED);

    // Match đang "giữ chỗ" trong số người hiến cần thiết: đã chấp nhận hoặc đã hiến xong.
    // PENDING không giữ chỗ nên có thể mời nhiều hơn số cần, nhưng lúc chấp nhận sẽ kiểm tra lại.
    private static final List<MatchStatus> RESERVED =
            List.of(MatchStatus.ACCEPTED, MatchStatus.COMPLETED);

    // Trạng thái chặn ghép trùng: một người hiến không được có thêm match nếu đã có match
    // PENDING/ACCEPTED/COMPLETED với cùng yêu cầu.
    private static final List<MatchStatus> NO_REPEAT =
            List.of(MatchStatus.PENDING, MatchStatus.ACCEPTED, MatchStatus.COMPLETED);

    // Nhóm: thông tin chung và tạo yêu cầu máu

    // Lấy citizenId của người dùng đang đăng nhập (chỉ role USER hợp lệ).
    @Override
    public IdentityView identity(Integer actor) {
        return new IdentityView(citizen(requireUser(actor)).getCitizenId());
    }

    // Danh sách cơ sở y tế đã được duyệt và đang hoạt động, để người dùng chọn khi tạo yêu cầu.
    @Override
    public List<UnitOption> units(Integer actor) {
        requireUser(actor);
        return unitRepo.findByApprovalStatus(ApprovalStatus.APPROVED).stream()
                .filter(this::unitReady)
                .map(u -> new UnitOption(u.getMedicalUnitId(), u.getMedicalUnitName(), u.getUnitAddress()))
                .toList();
    }

    // Tạo yêu cầu máu. Có hai nhánh theo vai trò người tạo:
    // - USER: tự tạo cho chính mình (citizen là chính họ).
    // - MEDICAL/STAFF: tạo thay cho một công dân, phải thuộc cơ sở được chọn và có xác nhận ủy quyền.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RequestView create(Integer actor, CreateRequest in) {
        User u = account(actor);
        if (in == null) {
            throw bad("Missing request");
        }

        // Cơ sở y tế phải tồn tại và đang hoạt động.
        validateId(in.medicalUnitId());
        MedicalUnit unit = unitRepo.findById(in.medicalUnitId())
                .orElseThrow(() -> missing("Medical unit"));
        if (!unitReady(unit)) {
            throw conflict("Medical unit not operational");
        }

        Citizen c;
        RequestCreatorType type;
        Employee employee = null;

        if (u.getRole().getRoleName() == RoleName.USER) {
            // Nhánh người dân: citizen luôn là chính người đăng nhập.
            // Nếu client gửi citizenId thì phải trùng, tránh tạo yêu cầu thay người khác.
            c = citizen(u);
            type = RequestCreatorType.CITIZEN;
            if (in.citizenId() != null && !Objects.equals(c.getCitizenId(), in.citizenId())) {
                throw denied();
            }
        } else {
            // Nhánh cơ sở y tế: chỉ được tạo cho chính cơ sở của mình.
            if (!Objects.equals(managerUnit(u), unit.getMedicalUnitId())) {
                throw denied();
            }
            // Bắt buộc xác nhận đã được người thụ hưởng ủy quyền.
            if (!Boolean.TRUE.equals(in.beneficiaryConsent())) {
                throw bad("Beneficiary authorization must be confirmed");
            }
            // Người thụ hưởng phải là một công dân có tài khoản USER còn hoạt động.
            validateId(in.citizenId());
            c = citizenRepo.findById(in.citizenId())
                    .orElseThrow(() -> missing("Citizen"));
            if (!validUser(c.getUser())) {
                throw conflict("Beneficiary account not active");
            }
            type = u.getRole().getRoleName() == RoleName.STAFF
                    ? RequestCreatorType.STAFF
                    : RequestCreatorType.MEDICAL;
            // Chỉ nhân viên (STAFF) mới ghi lại người tạo; tài khoản MEDICAL thì không có Employee.
            if (type == RequestCreatorType.STAFF) {
                employee = u.getEmployee();
            }
        }

        // Kiểm tra nghiệp vụ: loại hiến được hỗ trợ, có mức ưu tiên,
        // hạn cần máu nằm trong tương lai, số người hiến tối thiểu là 1.
        if (!BloodMatchingPolicy.supports(in.donationType())
                || in.priorityLevel() == null
                || in.neededTime() == null
                || !in.neededTime().isAfter(now())
                || in.requiredDonors() == null
                || in.requiredDonors() < 1) {
            throw bad("Invalid donation type, deadline, priority or donor count");
        }

        // Dựng entity; nhóm máu được chuẩn hóa và kiểm tra hợp lệ, các chuỗi bắt buộc được trim và giới hạn độ dài.
        BloodRequest r = new BloodRequest();
        r.setCitizen(c);
        r.setMedicalUnit(unit);
        r.setCreatorEmployee(employee);
        r.setRequestCreatorType(type);
        r.setRequestedBloodType(BloodMatchingPolicy.normalize(in.requestedBloodType()));
        r.setDonationType(in.donationType());
        r.setReason(required(in.reason(), 2000));
        r.setPriorityLevel(in.priorityLevel());
        r.setNeededTime(in.neededTime());
        r.setRequiredDonors(in.requiredDonors());
        r.setContactName(required(in.contactName(), 150));
        r.setContactPhone(required(in.contactPhone(), 20));

        // Người tạo xem được đầy đủ thông tin (private view).
        BloodRequest saved = requestRepo.saveAndFlush(r);
        if (type != RequestCreatorType.CITIZEN) notifications.requestCreated(saved);
        return view(saved, true);
    }

    // Nhóm: xem danh sách và chi tiết yêu cầu

    // Danh sách yêu cầu đang mở dành cho người hiến xem.
    // Chỉ hiện yêu cầu còn hạn, cơ sở và người yêu cầu còn hợp lệ, và chưa đủ người hiến.
    // Dùng view công khai: ẩn lý do, citizenId, thông tin liên hệ.
    @Override
    public List<RequestView> available(Integer actor) {
        requireUser(actor);
        return requestRepo
                .findByRequestStatusAndNeededTimeAfterOrderByNeededTimeAsc(BloodRequestStatus.OPEN, now())
                .stream()
                .filter(r -> unitReady(r.getMedicalUnit())
                        && validUser(r.getCitizen().getUser())
                        && reserved(r) < r.getRequiredDonors())
                .map(r -> view(r, false))
                .toList();
    }

    // Danh sách yêu cầu "của tôi":
    // - USER: các yêu cầu do chính công dân đó là người thụ hưởng.
    // - MEDICAL/STAFF: toàn bộ yêu cầu thuộc cơ sở y tế của họ.
    @Override
    public List<RequestView> mine(Integer actor) {
        User u = account(actor);
        List<BloodRequest> list = u.getRole().getRoleName() == RoleName.USER
                ? requestRepo.findByCitizen_CitizenIdOrderByCreatedAtDesc(citizen(u).getCitizenId())
                : requestRepo.findByMedicalUnit_MedicalUnitIdOrderByCreatedAtDesc(managerUnit(u));
        return list.stream().map(r -> view(r, true)).toList();
    }

    // Xem chi tiết một yêu cầu. Ba mức hiển thị:
    // 1. Bên quản lý (chủ yêu cầu / cơ sở y tế): xem đầy đủ.
    // 2. Người hiến đã được ACCEPTED: xem thông tin liên hệ nhưng không thấy lý do và danh tính bệnh nhân.
    // 3. Người dùng khác: chỉ xem được khi yêu cầu đang mở và hợp lệ, không có thông tin liên hệ.
    @Override
    public RequestView detail(Integer actor, Integer id) {
        User u = account(actor);
        BloodRequest r = findRequest(id);

        if (manages(u, r)) {
            return view(r, true);
        }
        // Không phải bên quản lý thì chỉ role USER mới được xem tiếp.
        if (u.getRole().getRoleName() != RoleName.USER) {
            throw denied();
        }

        // Chỉ người hiến đã được chấp nhận mới được xem thông tin liên hệ.
        boolean accepted = matchRepo.findByRequest_RequestIdOrderByMatchDateDesc(id).stream()
                .anyMatch(m -> m.getMatchStatus() == MatchStatus.ACCEPTED && ownsDonor(u, m));

        // Người chưa được chấp nhận chỉ xem được yêu cầu đang mở và còn hợp lệ.
        if (!accepted
                && (effectiveStatus(r) != BloodRequestStatus.OPEN
                || !unitReady(r.getMedicalUnit())
                || !validUser(r.getCitizen().getUser()))) {
            throw denied();
        }
        return view(r, false, accepted && unitReady(r.getMedicalUnit()));
    }

    // Nhóm: đóng yêu cầu và tìm ứng viên

    // Đóng yêu cầu máu (bên quản lý), bắt buộc có lý do.
    // Không cho đóng nếu có ca hiến đang diễn ra; các match còn hiệu lực sẽ bị hủy theo.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RequestView close(Integer actor, Integer id, CloseRequest in) {
        User u = account(actor);
        BloodRequest r = lockRequest(id);
        requireManager(u, r);

        if (in == null) {
            throw bad("Missing close reason");
        }
        String reason = required(in.reason(), 2000);

        if (r.getRequestStatus() != BloodRequestStatus.OPEN) {
            throw conflict("Request already closed");
        }

        // Có ca hiến đang diễn ra thì không được đóng.
        List<Match> matches = matchRepo.findByRequest_RequestIdOrderByMatchDateDesc(id);
        for (Match m : matches) {
            if (BloodMatchingPolicy.active(m.getMatchStatus()) && inProgress(m)) {
                throw conflict("Donation in progress");
            }
        }

        // Nếu đã quá hạn thì giữ trạng thái EXPIRED, ngược lại là CANCELLED.
        LocalDateTime t = now();
        r.setRequestStatus(effectiveStatus(r) == BloodRequestStatus.EXPIRED
                ? BloodRequestStatus.EXPIRED
                : BloodRequestStatus.CANCELLED);

        // Hủy tất cả match còn hiệu lực của yêu cầu này.
        for (Match m : matches) {
            if (BloodMatchingPolicy.active(m.getMatchStatus())) {
                closeMatch(m, MatchStatus.CANCELLED, reason, t);
                notifications.matchChanged(m);
            }
        }
        em.flush();
        notifications.requestChanged(r);
        return view(r, true);
    }

    // Gợi ý người hiến phù hợp để mời (bên quản lý, yêu cầu phải còn mở).
    // Chỉ trả về donorProfileId và nhóm máu, không lộ thông tin cá nhân hay tọa độ.
    // Lưu ý: bản đầu tiên quét toàn bộ DonorProfile rồi lọc trong bộ nhớ.
    @Override
    public List<Candidate> candidates(Integer actor, Integer id) {
        User u = account(actor);
        BloodRequest r = findRequest(id);
        requireManager(u, r);
        requireOpen(r);
        return donorRepo.findAll().stream()
                .filter(d -> eligible(r, d) && !duplicate(r, d))
                .map(d -> new Candidate(d.getDonorProfileId(), d.getBloodTypeName(), d.getBloodTypeSource()))
                .toList();
    }

    // Nhóm: tạo match (mời / ứng tuyển)

    // Bên quản lý mời một người hiến vào yêu cầu (INVITATION).
    // Khóa yêu cầu rồi khóa tài khoản người hiến để tránh tạo match trùng khi chạy song song.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MatchView invite(Integer actor, Integer id, InviteRequest in) {
        User u = account(actor);
        BloodRequest r = lockRequest(id);
        requireManager(u, r);

        if (in == null) {
            throw bad("Missing invitation");
        }
        validateId(in.donorProfileId());
        DonorProfile d = donorRepo.findById(in.donorProfileId())
                .orElseThrow(() -> missing("Donor"));
        return createMatch(r, lockDonor(d), MatchType.INVITATION, in.notes());
    }

    // Người hiến tự ứng tuyển vào một yêu cầu (APPLICATION).
    // Không cho người yêu cầu tự ghép với chính mình.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MatchView apply(Integer actor, Integer id, ApplyRequest in) {
        User u = requireUser(actor);
        BloodRequest r = lockRequest(id);

        if (Objects.equals(u.getUserId(), r.getCitizen().getUser().getUserId())) {
            throw conflict("Self-match not allowed");
        }
        DonorProfile d = donorRepo.findByCitizen_CitizenId(citizen(u).getCitizenId())
                .orElseThrow(() -> missing("Donor profile"));
        return createMatch(r, lockDonor(d), MatchType.APPLICATION, in == null ? null : in.notes());
    }

    // Dùng chung cho invite và apply: kiểm tra điều kiện rồi tạo Match ở trạng thái PENDING.
    private MatchView createMatch(BloodRequest r, DonorProfile d, MatchType type, String notes) {
        requireOpen(r);
        requireEligible(r, d);
        // Một người hiến chỉ có một match đang sống/đã hoàn tất với mỗi yêu cầu.
        if (duplicate(r, d)) {
            throw conflict("Donor already connected to this request");
        }
        // Đã đủ số người hiến thì không nhận thêm.
        if (reserved(r) >= r.getRequiredDonors()) {
            throw conflict("All donor places reserved");
        }

        Match m = new Match();
        m.setRequest(r);
        m.setDonorProfile(d);
        m.setMatchType(type);
        m.setMatchStatus(MatchStatus.PENDING);
        m.setMatchDate(now());
        m.setNotes(MedicalWorkflowPolicy.text(notes, 2000));
        Match saved = matchRepo.saveAndFlush(m);
        notifications.matchCreated(saved);
        return matchView(saved);
    }

    // Nhóm: xem, phản hồi và hủy match

    // Danh sách match của một yêu cầu (chỉ bên quản lý).
    @Override
    public List<MatchView> matches(Integer actor, Integer id) {
        User u = account(actor);
        BloodRequest r = findRequest(id);
        requireManager(u, r);
        return matchRepo.findByRequest_RequestIdOrderByMatchDateDesc(id).stream()
                .map(this::matchView)
                .toList();
    }

    // Danh sách match của chính người hiến đang đăng nhập.
    @Override
    public List<MatchView> myMatches(Integer actor) {
        User u = requireUser(actor);
        return matchRepo.findByDonorProfile_Citizen_User_UserIdOrderByMatchDateDesc(u.getUserId()).stream()
                .map(this::matchView)
                .toList();
    }

    // Phản hồi một match đang chờ (PENDING). Người có quyền phản hồi phụ thuộc loại match:
    // - INVITATION (cơ sở mời): người hiến là bên phản hồi.
    // - APPLICATION (người hiến ứng tuyển): bên quản lý yêu cầu là bên phản hồi.
    // Chấp nhận -> ACCEPTED (kiểm tra lại điều kiện và số chỗ); từ chối -> REJECTED.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MatchView respond(Integer actor, Integer id, ResponseRequest in) {
        User u = account(actor);
        Match m = lockMatch(id);
        BloodRequest r = m.getRequest();

        // Kiểm tra đúng người có quyền phản hồi.
        if (m.getMatchType() == MatchType.INVITATION ? !ownsDonor(u, m) : !manages(u, r)) {
            throw denied();
        }
        if (in == null || in.accept() == null) {
            throw bad("Missing decision");
        }
        if (m.getMatchStatus() != MatchStatus.PENDING) {
            throw conflict("Match no longer pending");
        }

        LocalDateTime t = now();
        if (in.accept()) {
            // Chấp nhận: yêu cầu còn mở, người hiến vẫn đủ điều kiện, còn chỗ trống.
            requireOpen(r);
            requireEligible(r, lockDonor(m.getDonorProfile()));
            if (reserved(r) >= r.getRequiredDonors()) {
                throw conflict("All donor places reserved");
            }
            m.setMatchStatus(MatchStatus.ACCEPTED);
            m.setAcceptedDate(t);
            m.setRespondedAt(t);
        } else {
            // Từ chối: ghi thời điểm phản hồi và đóng match với lý do (nếu có).
            m.setRespondedAt(t);
            closeMatch(m, MatchStatus.REJECTED, MedicalWorkflowPolicy.text(in.reason(), 2000), t);
        }
        em.flush();
        notifications.matchChanged(m);
        return matchView(m);
    }

    // Hủy một match đang còn hiệu lực, bắt buộc có lý do.
    // Người hiến hoặc bên quản lý đều được hủy; không hủy được khi ca hiến đang diễn ra.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MatchView cancelMatch(Integer actor, Integer id, CloseRequest in) {
        User u = account(actor);
        Match m = lockMatch(id);

        if (!ownsDonor(u, m) && !manages(u, m.getRequest())) {
            throw denied();
        }
        if (in == null) {
            throw bad("Missing reason");
        }
        if (!BloodMatchingPolicy.active(m.getMatchStatus()) || inProgress(m)) {
            throw conflict("Match closed or donation in progress");
        }
        closeMatch(m, MatchStatus.CANCELLED, required(in.reason(), 2000), now());
        em.flush();
        notifications.matchChanged(m);
        return matchView(m);
    }

    // Nhóm: các hàm hỗ trợ về match và khóa dữ liệu

    // Match này có ca hiến đang diễn ra (IN_PROGRESS) không?
    // Đi theo chuỗi: Match -> HealthScreening -> DonationRecord.
    private boolean inProgress(Match m) {
        return screeningRepo.findByMatch_MatchId(m.getMatchId())
                .flatMap(h -> donationRepo.findByScreening_ScreeningId(h.getScreeningId()))
                .map(d -> d.getDonationStatus() == DonationStatus.IN_PROGRESS)
                .orElse(false);
    }

    // Đóng match: đặt trạng thái cuối, lý do và thời điểm đóng.
    private void closeMatch(Match m, MatchStatus status, String reason, LocalDateTime t) {
        m.setMatchStatus(status);
        m.setCloseReason(reason);
        m.setClosedAt(t);
    }

    // Tìm yêu cầu theo id (không khóa), ném 400/404 nếu id sai hoặc không tồn tại.
    private BloodRequest findRequest(Integer id) {
        validateId(id);
        return requestRepo.findById(id).orElseThrow(() -> missing("Request"));
    }

    // Khóa bi quan yêu cầu (SELECT ... FOR UPDATE) rồi refresh để đọc dữ liệu mới nhất sau khi giành được khóa.
    private BloodRequest lockRequest(Integer id) {
        validateId(id);
        BloodRequest r = requestRepo.findByIdForUpdate(id).orElseThrow(() -> missing("Request"));
        em.refresh(r);
        return r;
    }

    // Khóa match thông qua việc khóa yêu cầu cha, để mọi thao tác trên cùng yêu cầu được xếp hàng tuần tự.
    private Match lockMatch(Integer id) {
        validateId(id);
        Match m = matchRepo.findById(id).orElseThrow(() -> missing("Match"));
        lockRequest(m.getRequest().getRequestId());
        em.refresh(m);
        return m;
    }

    // Khóa tài khoản USER của người hiến rồi refresh.
    // Dùng cùng khóa USER với các module khác để tránh hai thao tác song song trên cùng người hiến.
    private DonorProfile lockDonor(DonorProfile d) {
        userRepo.findByIdForUpdate(d.getCitizen().getUser().getUserId())
                .orElseThrow(() -> missing("Donor account"));
        em.refresh(d);
        em.refresh(d.getCitizen().getUser());
        return d;
    }

    // Nhóm: quy tắc ghép nối

    // Người hiến đã có match PENDING/ACCEPTED/COMPLETED với yêu cầu này chưa?
    private boolean duplicate(BloodRequest r, DonorProfile d) {
        return matchRepo.existsByRequest_RequestIdAndDonorProfile_DonorProfileIdAndMatchStatusIn(
                r.getRequestId(), d.getDonorProfileId(), NO_REPEAT);
    }

    // Số người hiến đã giữ chỗ cho yêu cầu (ACCEPTED + COMPLETED).
    private long reserved(BloodRequest r) {
        return matchRepo.countByRequest_RequestIdAndMatchStatusIn(r.getRequestId(), RESERVED);
    }

    // Người hiến có đủ điều kiện ghép với yêu cầu này không? Cần thỏa tất cả:
    // - Có citizen, không phải chính người yêu cầu.
    // - Tài khoản hợp lệ và đang bật "sẵn sàng ghép nối".
    // - Nhóm máu tương thích theo loại hiến (bộ lọc, không phải kết luận y tế).
    // - Khoảng nghỉ giữa hai lần hiến đạt yêu cầu và không cần xem xét y tế.
    // - Không có ca hiến nào đang diễn ra.
    private boolean eligible(BloodRequest r, DonorProfile d) {
        if (d.getCitizen() == null
                || Objects.equals(d.getCitizen().getCitizenId(), r.getCitizen().getCitizenId())
                || !validUser(d.getCitizen().getUser())
                || !Boolean.TRUE.equals(d.getAvailableForMatching())
                || !BloodMatchingPolicy.compatible(d.getBloodTypeName(), r.getRequestedBloodType(), r.getDonationType())) {
            return false;
        }
        var a = cooldown.assess(d);
        return !a.requiresMedicalReview()
                && a.meetsMinimumInterval()
                && donationRepo
                .findByDonorProfile_DonorProfileIdAndDonationStatusOrderByDonationDateDesc(
                        d.getDonorProfileId(), DonationStatus.IN_PROGRESS)
                .isEmpty();
    }

    // Giống eligible nhưng ném 409 nếu không đủ điều kiện.
    private void requireEligible(BloodRequest r, DonorProfile d) {
        if (!eligible(r, d)) {
            throw conflict("Donor not available or compatible for matching");
        }
    }

    // Trạng thái thực tế của yêu cầu: OPEN nhưng đã quá hạn cần máu thì coi là EXPIRED.
    // Không ghi vào DB, chỉ tính khi đọc.
    private BloodRequestStatus effectiveStatus(BloodRequest r) {
        return r.getRequestStatus() == BloodRequestStatus.OPEN && !r.getNeededTime().isAfter(now())
                ? BloodRequestStatus.EXPIRED
                : r.getRequestStatus();
    }

    // Yêu cầu phải đang mở thật sự: chưa hết hạn, cơ sở còn hoạt động, người yêu cầu còn hợp lệ.
    private void requireOpen(BloodRequest r) {
        if (effectiveStatus(r) != BloodRequestStatus.OPEN
                || !unitReady(r.getMedicalUnit())
                || !validUser(r.getCitizen().getUser())) {
            throw conflict("Request not open");
        }
    }

    // Nhóm: kiểm tra tài khoản và quyền

    // Cơ sở y tế sẵn sàng: đang hoạt động, tài khoản đăng nhập còn active và có role MEDICAL.
    private boolean unitReady(MedicalUnit m) {
        return m != null
                && m.isOperational()
                && accountActive(m.getUser())
                && m.getUser().getRole().getRoleName() == RoleName.MEDICAL;
    }

    // Tài khoản hoạt động: có role, trạng thái ACTIVE, đã xác thực email, không bị buộc đổi mật khẩu.
    private boolean accountActive(User u) {
        return u != null
                && u.getRole() != null
                && u.getRole().getRoleName() != null
                && u.getUserStatus() == UserStatus.ACTIVE
                && Boolean.TRUE.equals(u.getEmailVerified())
                && !u.isMustChangePassword();
    }

    // Tài khoản người dùng thường (role USER) và đang hoạt động.
    private boolean validUser(User u) {
        return accountActive(u) && u.getRole().getRoleName() == RoleName.USER;
    }

    // Lấy tài khoản từ id trong token. Từ chối nếu không hoạt động hoặc là ADMIN
    // (ADMIN không tham gia nghiệp vụ yêu cầu máu).
    private User account(Integer id) {
        validateId(id);
        User u = userRepo.findByIdWithRole(id).orElseThrow(this::denied);
        if (!accountActive(u)
                || !AccountOperationalPolicy.allows(u)
                || u.getRole().getRoleName() == RoleName.ADMIN) {
            throw denied();
        }
        return u;
    }

    // Như account() nhưng bắt buộc là người dùng role USER.
    private User requireUser(Integer id) {
        User u = account(id);
        if (!validUser(u)) {
            throw denied();
        }
        return u;
    }

    // Lấy Citizen gắn với tài khoản, 404 nếu chưa có.
    private Citizen citizen(User u) {
        return citizenRepo.findByUser_UserId(u.getUserId())
                .orElseThrow(() -> missing("Citizen"));
    }

    // Trả về id cơ sở y tế mà người dùng được quản lý yêu cầu máu:
    // - MEDICAL: cơ sở của chính họ.
    // - STAFF: cơ sở của nhân viên, nhưng phải có quyền STAFF_MANAGE_BLOOD_REQUESTS.
    // Các trường hợp còn lại bị từ chối.
    private Integer managerUnit(User u) {
        if (u.getRole().getRoleName() == RoleName.MEDICAL) {
            return u.getMedicalUnit().getMedicalUnitId();
        }
        if (u.getRole().getRoleName() == RoleName.STAFF
                && permissions.hasPermission(u.getUserId(), PermissionCode.STAFF_MANAGE_BLOOD_REQUESTS)) {
            return u.getEmployee().getMedicalUnit().getMedicalUnitId();
        }
        throw denied();
    }

    // Người dùng có quyền quản lý yêu cầu này không?
    // - USER: khi họ là người thụ hưởng (chủ yêu cầu).
    // - MEDICAL/STAFF: khi yêu cầu thuộc cơ sở y tế của họ.
    private boolean manages(User u, BloodRequest r) {
        if (u.getRole().getRoleName() == RoleName.USER) {
            return Objects.equals(u.getUserId(), r.getCitizen().getUser().getUserId());
        }
        return Objects.equals(managerUnit(u), r.getMedicalUnit().getMedicalUnitId());
    }

    // Bắt buộc là bên quản lý, nếu không trả về 403.
    private void requireManager(User u, BloodRequest r) {
        if (!manages(u, r)) {
            throw denied();
        }
    }

    // Người dùng có phải chủ của hồ sơ người hiến trong match này không?
    private boolean ownsDonor(User u, Match m) {
        return validUser(u)
                && Objects.equals(u.getUserId(), m.getDonorProfile().getCitizen().getUser().getUserId());
    }

    // Nhóm: chuyển entity sang DTO

    // View theo hai mức: private (đầy đủ) hoặc công khai (ẩn thông tin nhạy cảm và liên hệ).
    private RequestView view(BloodRequest r, boolean privateView) {
        return view(r, privateView, privateView);
    }

    // View chi tiết: privateView quyết định lộ citizenId, lý do, loại người tạo, nhân viên tạo;
    // contact quyết định lộ tên và số điện thoại liên hệ. Số lượng completed/accepted luôn được tính lại từ Match.
    private RequestView view(BloodRequest r, boolean privateView, boolean contact) {
        long completed = matchRepo.countByRequest_RequestIdAndMatchStatusIn(
                r.getRequestId(), List.of(MatchStatus.COMPLETED));
        long accepted = matchRepo.countByRequest_RequestIdAndMatchStatusIn(
                r.getRequestId(), List.of(MatchStatus.ACCEPTED));
        return new RequestView(
                r.getRequestId(),
                privateView ? r.getCitizen().getCitizenId() : null,
                r.getMedicalUnit().getMedicalUnitId(),
                r.getMedicalUnit().getMedicalUnitName(),
                r.getMedicalUnit().getUnitAddress(),
                r.getRequestedBloodType(),
                r.getDonationType(),
                privateView ? r.getReason() : null,
                r.getPriorityLevel(),
                r.getNeededTime(),
                effectiveStatus(r),
                r.getRequiredDonors(),
                completed,
                accepted,
                privateView ? r.getRequestCreatorType() : null,
                privateView && r.getCreatorEmployee() != null ? r.getCreatorEmployee().getEmployeeId() : null,
                contact ? r.getContactName() : null,
                contact ? r.getContactPhone() : null,
                r.getCreatedAt(),
                r.getUpdatedAt()
        );
    }

    // Chuyển Match sang MatchView.
    private MatchView matchView(Match m) {
        return new MatchView(
                m.getMatchId(),
                m.getRequest().getRequestId(),
                m.getDonorProfile().getDonorProfileId(),
                m.getMatchType(),
                m.getMatchStatus(),
                m.getMatchDate(),
                m.getRespondedAt(),
                m.getAcceptedDate(),
                m.getClosedAt(),
                m.getCloseReason(),
                m.getNotes()
        );
    }

    // Nhóm: tiện ích chung

    // Chuỗi bắt buộc: trim, giới hạn độ dài, ném 400 nếu rỗng.
    private static String required(String s, int max) {
        String v = MedicalWorkflowPolicy.text(s, max);
        if (v == null) {
            throw bad("Required text");
        }
        return v;
    }

    // ID phải khác null và dương.
    private static void validateId(Integer id) {
        if (id == null || id <= 0) {
            throw bad("Invalid ID");
        }
    }

    // Thời điểm hiện tại theo múi giờ Việt Nam.
    private static LocalDateTime now() {
        return LocalDateTime.now(VN);
    }

    // Các hàm tạo lỗi HTTP: 400 dữ liệu sai, 403 không có quyền, 409 xung đột trạng thái, 404 không tìm thấy.
    private static ResponseStatusException bad(String s) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, s);
    }

    private ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied");
    }

    private static ResponseStatusException conflict(String s) {
        return new ResponseStatusException(HttpStatus.CONFLICT, s);
    }

    private static ResponseStatusException missing(String s) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, s + " not found");
    }
}