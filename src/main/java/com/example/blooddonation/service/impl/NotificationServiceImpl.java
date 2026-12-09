package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.NotificationDtos.NotificationView;
import com.example.blooddonation.dto.NotificationDtos.ReadAllResult;
import com.example.blooddonation.dto.NotificationDtos.UnreadCount;
import com.example.blooddonation.entity.Notification;
import com.example.blooddonation.repository.NotificationRepository;
import com.example.blooddonation.service.NotificationService;
import com.example.blooddonation.service.ServiceAccessSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Nghiệp vụ hộp thư thông báo của người dùng.
 *
 * <p><b>Nguyên tắc chính:</b> người dùng chỉ xem và thao tác được trên thông báo của
 * <i>chính mình</i>. Mọi truy vấn đều lọc theo {@code actor} (lấy từ phiên đăng nhập),
 * nên không cần kiểm tra role.</p>
 *
 * <p>Việc tạo thông báo do {@code NotificationWriter} đảm nhiệm, không nằm ở class này.</p>
 *
 * <p>Mặc định cả class là {@code readOnly = true}; các method ghi dữ liệu tự khai báo
 * {@code @Transactional} riêng để ghi đè.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository repo;
    private final ServiceAccessSupport access;

    // Lấy hộp thư của người dùng, mới nhất trước, có phân trang.
    // Chỉ lấy thông báo của actor nên không thể xem thông báo người khác.
    // page(...) giới hạn size tối đa 100 để tránh kéo cả bảng.
    @Override
    public List<NotificationView> inbox(Integer actor, int page, int size) {
        access.account(actor);
        return repo.findByUser_UserIdOrderByCreatedAtDescNotificationIdDesc(
                        actor, ServiceAccessSupport.page(page, size))
                .stream()
                .map(this::view)
                .toList();
    }

    // Đếm số thông báo chưa đọc, dùng cho badge trên biểu tượng chuông.
    @Override
    public UnreadCount unread(Integer actor) {
        access.account(actor);
        return new UnreadCount(repo.countByUser_UserIdAndIsReadFalse(actor));
    }

    // QUAN TRỌNG: đánh dấu MỘT thông báo là đã đọc.
    // - lockOwned vừa khóa bản ghi (tránh hai request cùng cập nhật) vừa kiểm tra
    //   thông báo thuộc về actor. Không thuộc về actor hoặc không tồn tại đều trả 404,
    //   nên không lộ việc thông báo của người khác có tồn tại hay không.
    // - Idempotent: nếu đã đọc rồi thì không ghi lại, giữ nguyên readAt lần đầu.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public NotificationView read(Integer actor, Integer id) {
        access.account(actor);
        ServiceAccessSupport.id(id);
        Notification n = repo.lockOwned(id, actor)
                .orElseThrow(ServiceAccessSupport::missing);
        if (!Boolean.TRUE.equals(n.getIsRead())) {
            n.setIsRead(true);
            n.setReadAt(now());
            repo.saveAndFlush(n);
        }
        return view(n);
    }

    // QUAN TRỌNG: đánh dấu TẤT CẢ thông báo chưa đọc là đã đọc.
    // Dùng một câu UPDATE duy nhất ở DB (hiệu quả hơn load từng bản ghi),
    // chỉ tác động lên thông báo chưa đọc của actor.
    // Trả về số thông báo thực tế đã được cập nhật.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReadAllResult readAll(Integer actor) {
        access.account(actor);
        return new ReadAllResult(repo.markAllRead(actor, now()));
    }

    // ------------------------------------------------------------------
    // HÀM HỖ TRỢ (private)
    // ------------------------------------------------------------------

    // Thời điểm hiện tại theo giờ Việt Nam, khớp với cách gán createdAt trong entity.
    private LocalDateTime now() {
        return LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
    }

    // Chuyển entity Notification sang DTO NotificationView.
    // Dùng Boolean.TRUE.equals để xử lý an toàn trường hợp isRead bị null.
    private NotificationView view(Notification n) {
        return new NotificationView(
                n.getNotificationId(), n.getTitle(), n.getContent(), n.getNotificationType(),
                n.getReferenceType(), n.getReferenceId(),
                Boolean.TRUE.equals(n.getIsRead()),
                n.getCreatedAt(), n.getReadAt());
    }
}