package com.example.blooddonation.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Entity đại diện cho một thông báo gửi đến người dùng.
 *
 * <p>Mỗi thông báo thuộc về đúng một {@link User}, có thể gắn với một đối tượng
 * nghiệp vụ khác (ví dụ: lịch hiến máu, yêu cầu máu) thông qua
 * {@code referenceType} và {@code referenceId}.</p>
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "notification",
        indexes = {
                // Tăng tốc truy vấn lấy thông báo theo người dùng
                @Index(name = "idx_notification_user_id", columnList = "user_id"),

                // Index phục vụ hộp thư (inbox): lọc theo user, sắp xếp theo thời gian
                // tạo, dùng notification_id để phân biệt khi trùng created_at
                @Index(name = "idx_notification_inbox", columnList = "user_id,created_at,notification_id")
        }
)
public class Notification {

    /** Khóa chính, tự tăng theo cơ chế IDENTITY của database. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "notification_id")
    private Integer notificationId;

    /**
     * Người nhận thông báo.
     * Quan hệ nhiều-một: một user có thể có nhiều thông báo.
     * LAZY: chỉ load User khi thật sự cần, tránh query thừa.
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "user_id",
            nullable = false,
            unique = false,
            foreignKey = @ForeignKey(name = "fk_notification_user")
    )
    private User user;

    /** Tiêu đề ngắn của thông báo (tối đa 150 ký tự). */
    @Column(name = "title", nullable = false, length = 150)
    private String title;

    /** Nội dung chi tiết của thông báo (kiểu TEXT, không giới hạn độ dài ngắn). */
    @Column(name = "content", nullable = false, columnDefinition = "TEXT")
    private String content;

    /** Loại thông báo, dùng để phân loại/hiển thị (ví dụ: REMINDER, SYSTEM, URGENT_REQUEST). */
    @Column(name = "notification_type", nullable = false, length = 30)
    private String notificationType;

    /**
     * Loại đối tượng mà thông báo tham chiếu tới
     * (ví dụ: APPOINTMENT, BLOOD_REQUEST). Có thể null nếu không gắn với đối tượng nào.
     */
    @Column(name = "reference_type", length = 30)
    private String referenceType;

    /**
     * ID của đối tượng được tham chiếu, đi cùng với {@code referenceType}.
     * Dùng để điều hướng người dùng đến đúng màn hình chi tiết.
     */
    @Column(name = "reference_id")
    private Integer referenceId;

    /** Trạng thái đã đọc: mặc định là chưa đọc (false). */
    @Column(name = "is_read", nullable = false)
    private Boolean isRead = false;

    /** Thời điểm tạo thông báo (giờ Việt Nam), được gán tự động khi lưu mới. */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /** Thời điểm người dùng đọc thông báo. Null nếu chưa đọc. */
    @Column(name = "read_at")
    private LocalDateTime readAt;

    /**
     * Callback chạy ngay trước khi INSERT vào database.
     * Nếu chưa có createdAt thì tự gán giờ hiện tại theo múi giờ Asia/Ho_Chi_Minh.
     */
    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        if (createdAt == null) {
            createdAt = now;
        }
    }
}