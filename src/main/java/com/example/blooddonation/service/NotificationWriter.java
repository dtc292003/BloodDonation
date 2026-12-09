package com.example.blooddonation.service;

import com.example.blooddonation.entity.BloodRequest;
import com.example.blooddonation.entity.BloodTest;
import com.example.blooddonation.entity.Content;
import com.example.blooddonation.entity.DonationEvent;
import com.example.blooddonation.entity.DonationRecord;
import com.example.blooddonation.entity.DonorProfile;
import com.example.blooddonation.entity.EventRegistration;
import com.example.blooddonation.entity.HealthScreening;
import com.example.blooddonation.entity.Match;
import com.example.blooddonation.entity.MedicalUnit;
import com.example.blooddonation.entity.Notification;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.EventApprovalStatus;
import com.example.blooddonation.enums.EventRegistrationStatus;
import com.example.blooddonation.enums.MatchType;
import com.example.blooddonation.enums.MedicalUnitReviewDecision;
import com.example.blooddonation.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lớp ghi (tạo) thông báo cho toàn hệ thống.
 *
 * <p><b>Nguyên tắc:</b>
 * <ul>
 *     <li>Chỉ backend gọi, không có API nào cho client gọi trực tiếp.</li>
 *     <li>{@code Propagation.MANDATORY}: bắt buộc phải được gọi bên trong một transaction
 *     đang chạy của nghiệp vụ nguồn. Nếu gọi ngoài transaction sẽ báo lỗi. Nhờ vậy thông báo
 *     và nghiệp vụ nguồn cùng commit hoặc cùng rollback (không có chuyện nghiệp vụ lỗi
 *     mà thông báo vẫn được gửi).</li>
 *     <li>Bảo mật dữ liệu: nội dung thông báo chỉ nói chung chung, tuyệt đối không chứa
 *     lý do bệnh, thông số xét nghiệm, mã QR, số điện thoại hay địa chỉ cá nhân.
 *     Người dùng phải đăng nhập vào ứng dụng để xem chi tiết.</li>
 * </ul>
 * </p>
 *
 * <p>Phía đọc/đánh dấu đã đọc nằm ở {@link NotificationService}.</p>
 */
@Component
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class NotificationWriter {

    private final NotificationRepository repo;

    // ------------------------------------------------------------------
    // CÁC HÀM GỬI THÔNG BÁO THEO SỰ KIỆN NGHIỆP VỤ
    // Mỗi hàm tương ứng một sự kiện: chọn loại, tiêu đề, nội dung và người nhận,
    // rồi giao cho send() tạo bản ghi.
    // ------------------------------------------------------------------

    // Kết quả xét duyệt đơn vị y tế (duyệt / từ chối / đình chỉ / mở lại).
    // Nội dung chọn theo quyết định. Người nhận: tài khoản của đơn vị y tế.
    public void unitReviewed(MedicalUnit unit, MedicalUnitReviewDecision decision) {
        String message = switch (decision) {
            case APPROVE -> "Đơn vị y tế đã được phê duyệt.";
            case REJECT -> "Hồ sơ đơn vị y tế chưa được phê duyệt.";
            case SUSPEND -> "Đơn vị y tế đã bị đình chỉ hoạt động.";
            case REACTIVATE -> "Đơn vị y tế đã được mở lại hoạt động.";
        };
        send("MEDICAL_UNIT_REVIEW", "Cập nhật đơn vị y tế", message,
                "MEDICAL_UNIT", unit.getMedicalUnitId(), unit.getUser());
    }

    // Kết quả xét duyệt sự kiện hiến máu (được duyệt / chưa được duyệt).
    // Người nhận: tài khoản đơn vị y tế tổ chức và nhân viên đã tạo sự kiện
    // (nhân viên có thể null nên được truyền null, send() sẽ tự bỏ qua).
    public void eventReviewed(DonationEvent event) {
        send("EVENT_REVIEW", "Kết quả xét duyệt sự kiện",
                event.getApprovalStatus() == EventApprovalStatus.APPROVED
                        ? "Sự kiện hiến máu đã được phê duyệt."
                        : "Sự kiện hiến máu chưa được phê duyệt.",
                "DONATION_EVENT", event.getEventId(),
                event.getMedicalUnit().getUser(),
                event.getCreatedByEmployee() == null ? null : event.getCreatedByEmployee().getUser());
    }

    // Kết quả duyệt đơn đăng ký tham gia sự kiện. Người nhận: người hiến máu đã đăng ký.
    public void registrationReviewed(EventRegistration r) {
        send("REGISTRATION_REVIEW", "Kết quả đăng ký sự kiện",
                r.getRegistrationStatus() == EventRegistrationStatus.APPROVED
                        ? "Đăng ký hiến máu của bạn đã được duyệt."
                        : "Đăng ký hiến máu của bạn chưa được duyệt.",
                "EVENT_REGISTRATION", r.getRegistrationId(), owner(r.getDonorProfile()));
    }

    // Sự kiện bị hủy: báo cho người hiến đã đăng ký sự kiện đó.
    public void eventCancelled(EventRegistration r) {
        send("EVENT_CANCELLED", "Sự kiện đã bị hủy",
                "Sự kiện bạn đăng ký đã bị hủy. Vui lòng kiểm tra lịch đăng ký.",
                "EVENT_REGISTRATION", r.getRegistrationId(), owner(r.getDonorProfile()));
    }

    // Có yêu cầu máu mới: báo cho người dân (citizen) là chủ yêu cầu.
    public void requestCreated(BloodRequest r) {
        send("REQUEST_CREATED", "Yêu cầu máu mới",
                "Một yêu cầu máu đã được tạo cho bạn. Vui lòng xem chi tiết trong ứng dụng.",
                "BLOOD_REQUEST", r.getRequestId(), r.getCitizen().getUser());
    }

    // Trạng thái yêu cầu máu thay đổi (đủ lượt hiến / đóng / hết hạn / khác).
    // Người nhận: người dân và đơn vị y tế liên quan.
    public void requestChanged(BloodRequest r) {
        send("REQUEST_STATUS", "Cập nhật yêu cầu máu",
                switch (r.getRequestStatus()) {
                    case FULFILLED -> "Yêu cầu đã đủ số lượt hiến hoàn tất theo hệ thống.";
                    case CANCELLED -> "Yêu cầu máu đã được đóng.";
                    case EXPIRED -> "Yêu cầu máu đã hết hạn.";
                    default -> "Yêu cầu máu đã được cập nhật.";
                },
                "BLOOD_REQUEST", r.getRequestId(),
                r.getCitizen().getUser(), r.getMedicalUnit().getUser());
    }

    // Tạo kết nối (match) giữa người hiến và yêu cầu máu. Có hai hướng:
    //  - INVITATION (mời): báo cho người hiến được mời.
    //  - APPLICATION (người hiến tự đăng ký): báo cho người dân và đơn vị y tế của yêu cầu.
    public void matchCreated(Match m) {
        if (m.getMatchType() == MatchType.INVITATION) {
            send("MATCH_INVITATION", "Lời mời kết nối",
                    "Bạn có lời mời kết nối hiến máu mới.",
                    "MATCH", m.getMatchId(), owner(m.getDonorProfile()));
        } else {
            send("MATCH_APPLICATION", "Đăng ký kết nối",
                    "Có người hiến đăng ký kết nối với yêu cầu máu.",
                    "MATCH", m.getMatchId(),
                    m.getRequest().getCitizen().getUser(),
                    m.getRequest().getMedicalUnit().getUser());
        }
    }

    // Trạng thái kết nối thay đổi (chấp nhận / từ chối / hủy / không hoàn tất / hoàn tất).
    // Báo cho cả ba bên: người hiến, người dân và đơn vị y tế.
    public void matchChanged(Match m) {
        String message = switch (m.getMatchStatus()) {
            case ACCEPTED -> "Kết nối hiến máu đã được chấp nhận.";
            case REJECTED -> "Kết nối hiến máu chưa được chấp nhận.";
            case CANCELLED -> "Kết nối hiến máu đã được hủy.";
            case NOT_COMPLETED -> "Kết nối hiến máu không hoàn tất.";
            case COMPLETED -> "Kết nối hiến máu đã hoàn tất.";
            default -> "Kết nối hiến máu đã được cập nhật.";
        };
        send("MATCH_STATUS", "Cập nhật kết nối", message,
                "MATCH", m.getMatchId(),
                owner(m.getDonorProfile()),
                m.getRequest().getCitizen().getUser(),
                m.getRequest().getMedicalUnit().getUser());
    }

    // Lần hiến máu đã có kết quả ghi nhận. Chỉ báo chung, không nêu chi tiết y tế.
    public void donationFinished(DonationRecord d) {
        send("DONATION_STATUS", "Cập nhật lần hiến",
                "Lần hiến của bạn đã được ghi nhận kết quả. Vui lòng xem lịch sử hiến máu.",
                "DONATION_RECORD", d.getDonationId(), owner(donor(d)));
    }

    // Kết quả xét nghiệm máu đã được công bố.
    // QUAN TRỌNG về riêng tư: nội dung KHÔNG chứa thông số xét nghiệm,
    // chỉ nhắc người dùng đăng nhập để xem.
    public void bloodTestPublished(BloodTest t) {
        send("BLOOD_TEST_PUBLISHED", "Có kết quả xét nghiệm mới",
                "Kết quả xét nghiệm của bạn đã được công bố. Vui lòng đăng nhập để xem.",
                "BLOOD_TEST", t.getTestId(), owner(donor(t.getDonation())));
    }

    // Bài viết bị ADMIN ẩn sau hậu kiểm: báo cho tác giả (được gọi từ ContentServiceImpl.hide).
    public void contentHidden(Content c) {
        send("CONTENT_HIDDEN", "Bài viết đã được ẩn",
                "Bài viết của bạn đã được ẩn sau hậu kiểm.",
                "CONTENT", c.getContentId(), c.getCreatedByUser());
    }

    // ------------------------------------------------------------------
    // HÀM HỖ TRỢ (private)
    // ------------------------------------------------------------------

    // Tìm hồ sơ người hiến của một lần hiến máu.
    // Một lần hiến đi qua phiếu khám sàng lọc, và phiếu này xuất phát từ MỘT trong hai nguồn:
    //  - đăng ký sự kiện (registration), hoặc
    //  - kết nối theo yêu cầu máu (match).
    // Ưu tiên registration; nếu không có thì lấy từ match.
    private DonorProfile donor(DonationRecord d) {
        HealthScreening h = d.getScreening();
        return h.getRegistration() != null
                ? h.getRegistration().getDonorProfile()
                : h.getMatch().getDonorProfile();
    }

    // Lấy tài khoản (User) của người hiến: hồ sơ người hiến -> người dân -> tài khoản.
    private User owner(DonorProfile d) {
        return d.getCitizen().getUser();
    }

    // QUAN TRỌNG: hàm tạo bản ghi thông báo, mọi hàm công khai ở trên đều đi qua đây.
    //  1. Kiểm tra ID nguồn hợp lệ; sai thì ném IllegalStateException
    //     (lỗi lập trình, vì thông báo không thể trỏ tới đối tượng không tồn tại).
    //  2. Lọc người nhận: bỏ null, bỏ trùng theo userId (LinkedHashMap giữ nguyên thứ tự),
    //     để một người không nhận hai thông báo giống nhau
    //     (ví dụ: người dân và đơn vị y tế cùng là một tài khoản).
    //  3. Mỗi người nhận một bản ghi Notification chưa đọc.
    //     createdAt được entity tự gán trong @PrePersist.
    private void send(String type, String title, String body,
                      String reference, Integer id, User... recipients) {
        if (id == null || id <= 0) {
            throw new IllegalStateException("Notification source has no ID");
        }
        Map<Integer, User> unique = new LinkedHashMap<>();
        for (User u : recipients) {
            if (u != null && u.getUserId() != null) {
                unique.put(u.getUserId(), u);
            }
        }
        for (User u : unique.values()) {
            Notification n = new Notification();
            n.setUser(u);
            n.setTitle(title);
            n.setContent(body);
            n.setNotificationType(type);
            n.setReferenceType(reference);
            n.setReferenceId(id);
            n.setIsRead(false);
            repo.save(n);
        }
    }
}