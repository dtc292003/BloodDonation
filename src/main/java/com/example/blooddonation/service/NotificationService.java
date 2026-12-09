package com.example.blooddonation.service;

import com.example.blooddonation.dto.NotificationDtos.NotificationView;
import com.example.blooddonation.dto.NotificationDtos.ReadAllResult;
import com.example.blooddonation.dto.NotificationDtos.UnreadCount;

import java.util.List;

/**
 * Service xử lý hộp thư thông báo của người dùng.
 *
 * <p>Tham số {@code actor} luôn là ID của người đang đăng nhập, lấy từ phiên đăng nhập
 * (không lấy từ request body). Người dùng chỉ xem và thao tác được trên thông báo của chính mình.</p>
 *
 * <p>Việc tạo thông báo không nằm ở interface này mà do {@code NotificationWriter} đảm nhiệm
 * (ví dụ: {@code contentHidden} khi bài viết bị ẩn).</p>
 */
public interface NotificationService {

    /**
     * Lấy danh sách thông báo (hộp thư) của người dùng, mới nhất trước.
     *
     * @param actor ID người dùng
     * @param page  số trang (bắt đầu từ 0)
     * @param size  số phần tử mỗi trang (1 đến 100)
     * @return danh sách thông báo của trang hiện tại
     */
    List<NotificationView> inbox(Integer actor, int page, int size);

    /**
     * Đếm số thông báo chưa đọc, dùng cho badge trên biểu tượng chuông.
     *
     * @param actor ID người dùng
     * @return số thông báo chưa đọc
     */
    UnreadCount unread(Integer actor);

    /**
     * Đánh dấu một thông báo là đã đọc.
     * Thông báo không thuộc về người dùng sẽ coi như không tồn tại (404),
     * nhờ vậy không lộ việc thông báo của người khác có tồn tại hay không.
     *
     * @param actor ID người dùng
     * @param id    ID thông báo
     * @return thông báo sau khi cập nhật
     */
    NotificationView read(Integer actor, Integer id);

    /**
     * Đánh dấu tất cả thông báo chưa đọc của người dùng là đã đọc.
     *
     * @param actor ID người dùng
     * @return số thông báo thực tế đã được cập nhật
     */
    ReadAllResult readAll(Integer actor);
}