package com.example.blooddonation.repository;

import com.example.blooddonation.entity.Notification;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Repository thao tác với bảng {@code notification} (thông báo của người dùng).
 *
 * <p>Các truy vấn đều xoay quanh một người dùng cụ thể (theo {@code userId}),
 * phục vụ chức năng hộp thư thông báo: xem danh sách, đếm chưa đọc,
 * đánh dấu đã đọc từng cái hoặc tất cả.</p>
 */
public interface NotificationRepository extends JpaRepository<Notification, Integer> {

    /**
     * Lấy danh sách thông báo của một người dùng (hộp thư).
     * Sắp xếp: mới nhất trước, nếu trùng thời gian thì ID lớn hơn trước.
     * Khớp với index {@code idx_notification_inbox} nên truy vấn rất nhanh.
     *
     * @param uid  ID của người dùng nhận thông báo
     * @param page thông tin phân trang
     * @return danh sách thông báo của trang hiện tại
     */
    List<Notification> findByUser_UserIdOrderByCreatedAtDescNotificationIdDesc(
            Integer uid, Pageable page);

    /**
     * Đếm số thông báo chưa đọc của một người dùng.
     * Thường dùng để hiển thị số trên biểu tượng chuông (badge).
     *
     * @param uid ID của người dùng
     * @return số lượng thông báo chưa đọc
     */
    long countByUser_UserIdAndIsReadFalse(Integer uid);

    /**
     * Tìm một thông báo theo ID, đồng thời kiểm tra thông báo đó thuộc về
     * đúng người dùng và khóa bản ghi để cập nhật (pessimistic lock).
     *
     * <p>Điều kiện {@code n.user.userId = :uid} đảm bảo người dùng không thể
     * thao tác trên thông báo của người khác. Cần gọi trong một
     * {@code @Transactional} để khóa có hiệu lực.</p>
     *
     * @param id  ID của thông báo
     * @param uid ID của chủ sở hữu thông báo
     * @return thông báo đã khóa, hoặc rỗng nếu không tồn tại / không thuộc về user
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from Notification n where n.notificationId = :id and n.user.userId = :uid")
    Optional<Notification> lockOwned(@Param("id") Integer id, @Param("uid") Integer uid);

    /**
     * Đánh dấu tất cả thông báo chưa đọc của một người dùng là đã đọc
     * bằng một câu lệnh UPDATE duy nhất (hiệu quả hơn load từng bản ghi).
     *
     * <p>{@code flushAutomatically = true}: đẩy các thay đổi đang chờ xuống DB
     * trước khi chạy UPDATE. {@code clearAutomatically = true}: xóa persistence
     * context sau khi chạy, tránh việc entity trong bộ nhớ còn mang trạng thái cũ.</p>
     *
     * @param uid ID của người dùng
     * @param at  thời điểm đọc, được ghi vào cột {@code read_at}
     * @return số thông báo đã được cập nhật
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Notification n set n.isRead = true, n.readAt = :at "
            + "where n.user.userId = :uid and n.isRead = false")
    int markAllRead(@Param("uid") Integer uid, @Param("at") LocalDateTime at);
}