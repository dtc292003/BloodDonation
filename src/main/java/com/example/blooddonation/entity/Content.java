package com.example.blooddonation.entity;

import com.example.blooddonation.enums.ContentStatus;
import com.example.blooddonation.enums.ContentType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Nội dung truyền thông (bài viết, tin tức...) do người dùng tạo và nhân viên kiểm duyệt.
 * Vòng đời trạng thái nằm ở contentStatus, mặc định là DRAFT.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(
        name = "content",
        indexes = {
                // Tìm nhanh các nội dung theo người tạo.
                @Index(name = "idx_content_created_by_user_id", columnList = "created_by_user_id"),
                // Tìm nhanh các nội dung theo nhân viên kiểm duyệt.
                @Index(name = "idx_content_moderator", columnList = "moderator_employee_id"),
                // Phục vụ bảng tin (feed): lọc theo trạng thái rồi sắp xếp theo ngày đăng, id.
                @Index(name = "idx_content_feed", columnList = "content_status,published_at,content_id")
        }
)
public class Content {

    // Khóa chính, tự tăng.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "content_id")
    private Integer contentId;

    // Người tạo nội dung (CreatorID trong LDM); giữ tên cột vật lý đã có.
    // updatable = false: không đổi được người tạo sau khi đã lưu.
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
            name = "created_by_user_id",
            nullable = false,
            updatable = false,
            foreignKey = @ForeignKey(name = "fk_content_created_by_user")
    )
    private User createdByUser;

    // Nhân viên kiểm duyệt nội dung; có thể null khi chưa ai kiểm duyệt.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "moderator_employee_id",
            foreignKey = @ForeignKey(name = "fk_content_moderator")
    )
    private Employee moderator;

    // Tiêu đề, tối đa 150 ký tự.
    @Column(name = "title", nullable = false, length = 150)
    private String title;

    // Phần nội dung chính, kiểu TEXT nên không giới hạn độ dài ở mức cột.
    @Column(name = "body", nullable = false, columnDefinition = "TEXT")
    private String body;

    // Loại nội dung, lưu dưới dạng chuỗi tên enum.
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "content_type", nullable = false, length = 20)
    private ContentType contentType;

    // Trạng thái nội dung, mặc định DRAFT (bản nháp).
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "content_status", nullable = false, length = 20)
    private ContentStatus contentStatus = ContentStatus.DRAFT;

    // Thời điểm tạo, tự gán ở onCreate và không cập nhật lại.
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    // Thời điểm cập nhật gần nhất, tự gán ở onCreate và onUpdate.
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    // Thời điểm đăng công khai; null khi chưa đăng. Service phải tự gán khi chuyển sang trạng thái đã đăng.
    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    // Trước khi INSERT: gán createdAt (nếu chưa có) và updatedAt theo giờ Việt Nam.
    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    // Trước mỗi lần UPDATE: làm mới updatedAt theo giờ Việt Nam.
    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
    }
}