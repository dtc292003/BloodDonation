package com.example.blooddonation.repository;

import com.example.blooddonation.entity.Content;
import com.example.blooddonation.enums.ContentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * Repository thao tác với bảng {@code content} (bài viết/nội dung).
 *
 * <p>Các phương thức lấy danh sách đều nhận {@link Pageable} để phân trang,
 * đồng thời sắp xếp theo thời gian giảm dần và dùng {@code contentId} làm
 * tiêu chí phụ để thứ tự luôn ổn định khi trùng thời gian.</p>
 */
public interface ContentRepository extends JpaRepository<Content, Integer> {

    /**
     * Lấy danh sách nội dung theo trạng thái (ví dụ: PUBLISHED, DRAFT).
     * Sắp xếp: ngày xuất bản mới nhất trước, nếu trùng thì ID lớn hơn trước.
     *
     * @param status trạng thái nội dung cần lọc
     * @param page   thông tin phân trang
     * @return danh sách nội dung của trang hiện tại
     */
    List<Content> findByContentStatusOrderByPublishedAtDescContentIdDesc(
            ContentStatus status, Pageable page);

    /**
     * Tìm một nội dung theo ID và trạng thái.
     * Thường dùng cho trang xem chi tiết công khai (chỉ cho xem bài đã xuất bản).
     *
     * @param id     ID của nội dung
     * @param status trạng thái yêu cầu
     * @return nội dung nếu tồn tại và đúng trạng thái, ngược lại là rỗng
     */
    Optional<Content> findByContentIdAndContentStatus(Integer id, ContentStatus status);

    /**
     * Lấy danh sách nội dung do một người dùng tạo (dùng cho trang "bài viết của tôi").
     * Sắp xếp: ngày tạo mới nhất trước, nếu trùng thì ID lớn hơn trước.
     *
     * @param id   ID của người tạo ({@code createdByUser.userId})
     * @param page thông tin phân trang
     * @return danh sách nội dung của người dùng đó
     */
    List<Content> findByCreatedByUser_UserIdOrderByCreatedAtDescContentIdDesc(
            Integer id, Pageable page);

    /**
     * Lấy toàn bộ nội dung, không lọc trạng thái (dùng cho trang quản trị).
     * Sắp xếp: ngày tạo mới nhất trước, nếu trùng thì ID lớn hơn trước.
     *
     * @param page thông tin phân trang
     * @return danh sách nội dung của trang hiện tại
     */
    List<Content> findAllByOrderByCreatedAtDescContentIdDesc(Pageable page);

    /**
     * Tìm nội dung theo ID và khóa bản ghi để cập nhật (pessimistic lock).
     *
     * <p>Các transaction khác muốn sửa cùng bản ghi sẽ phải chờ đến khi
     * transaction hiện tại kết thúc. Cần gọi trong một {@code @Transactional}
     * để khóa có hiệu lực. Phù hợp cho các thao tác dễ xung đột như duyệt,
     * xuất bản hoặc đổi trạng thái bài viết.</p>
     *
     * @param id ID của nội dung
     * @return nội dung đã được khóa, hoặc rỗng nếu không tồn tại
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Content c where c.contentId = :id")
    Optional<Content> findByIdForUpdate(@Param("id") Integer id);
}