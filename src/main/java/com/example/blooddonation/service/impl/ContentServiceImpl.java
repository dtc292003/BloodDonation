package com.example.blooddonation.service.impl;

import com.example.blooddonation.dto.ContentDtos.FeedItem;
import com.example.blooddonation.dto.ContentDtos.ManagedContent;
import com.example.blooddonation.dto.ContentDtos.PublicContent;
import com.example.blooddonation.dto.ContentDtos.WriteContent;
import com.example.blooddonation.entity.Content;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.ContentStatus;
import com.example.blooddonation.enums.PermissionCode;
import com.example.blooddonation.enums.RoleName;
import com.example.blooddonation.repository.ContentRepository;
import com.example.blooddonation.service.ContentService;
import com.example.blooddonation.service.NotificationWriter;
import com.example.blooddonation.service.PermissionService;
import com.example.blooddonation.service.ServiceAccessSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

import static com.example.blooddonation.service.ServiceAccessSupport.conflict;
import static com.example.blooddonation.service.ServiceAccessSupport.denied;
import static com.example.blooddonation.service.ServiceAccessSupport.id;
import static com.example.blooddonation.service.ServiceAccessSupport.page;

/**
 * Nghiệp vụ quản lý nội dung/bài viết.
 *
 * <p><b>Vòng đời bài viết:</b> {@code DRAFT} (nháp) → {@code PUBLISHED} (công bố) → {@code HIDDEN} (ẩn).
 * Không có đường quay ngược: bài đã ẩn thì không sửa được nữa.</p>
 *
 * <p><b>Phân quyền:</b>
 * <ul>
 *     <li>Mọi tài khoản hợp lệ: xem feed và chi tiết bài đã công bố.</li>
 *     <li>MEDICAL: tạo, sửa, công bố bài <i>của chính mình</i>.</li>
 *     <li>ADMIN (có quyền ADMIN_MANAGE_CONTENT): xem tất cả bài, tạo/sửa/công bố bài của mình,
 *     và là người duy nhất được ẩn bài (hậu kiểm).</li>
 * </ul>
 * </p>
 *
 * <p>Mặc định cả class là {@code readOnly = true}; các method ghi dữ liệu tự khai báo
 * {@code @Transactional} riêng để ghi đè.</p>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ContentServiceImpl implements ContentService {

    private final ContentRepository repo;
    private final ServiceAccessSupport access;
    private final PermissionService permissions;
    private final NotificationWriter notifications;

    // ------------------------------------------------------------------
    // NHÓM CÔNG KHAI: mọi tài khoản hợp lệ đều xem được
    // ------------------------------------------------------------------

    // Danh sách bài đã công bố cho trang chủ.
    // Chỉ cần tài khoản hợp lệ (không cần role cụ thể), chỉ lấy bài PUBLISHED, mới nhất trước.
    // Trả về dạng rút gọn (không có body) và chỉ có tên tác giả hiển thị.
    @Override
    public List<FeedItem> feed(Integer actor, int page, int size) {
        access.account(actor);
        return repo.findByContentStatusOrderByPublishedAtDescContentIdDesc(
                        ContentStatus.PUBLISHED, page(page, size))
                .stream()
                .map(c -> new FeedItem(c.getContentId(), c.getTitle(), c.getContentType(),
                        author(c), c.getPublishedAt()))
                .toList();
    }

    // Xem chi tiết một bài đã công bố.
    // Query kèm điều kiện status = PUBLISHED nên bài nháp/bài đã ẩn sẽ báo 404
    // (không tiết lộ là bài đó có tồn tại).
    @Override
    public PublicContent detail(Integer actor, Integer id) {
        access.account(actor);
        id(id);
        Content c = repo.findByContentIdAndContentStatus(id, ContentStatus.PUBLISHED)
                .orElseThrow(ServiceAccessSupport::missing);
        return new PublicContent(c.getContentId(), c.getTitle(), c.getBody(),
                c.getContentType(), author(c), c.getPublishedAt());
    }

    // ------------------------------------------------------------------
    // NHÓM QUẢN LÝ: chỉ MEDICAL hoặc ADMIN có quyền
    // ------------------------------------------------------------------

    // Danh sách bài để quản lý (mọi trạng thái).
    //  - ADMIN: thấy toàn bộ bài của hệ thống.
    //  - MEDICAL: chỉ thấy bài do chính mình tạo.
    @Override
    public List<ManagedContent> managed(Integer actor, int page, int size) {
        User u = manager(actor);
        var p = page(page, size);
        List<Content> list = u.getRole().getRoleName() == RoleName.ADMIN
                ? repo.findAllByOrderByCreatedAtDescContentIdDesc(p)
                : repo.findByCreatedByUser_UserIdOrderByCreatedAtDescContentIdDesc(actor, p);
        return list.stream().map(this::view).toList();
    }

    // Xem chi tiết một bài ở góc nhìn quản lý (kể cả nháp/đã ẩn).
    // ADMIN xem được mọi bài; MEDICAL phải là chủ bài, nếu không bị 403.
    @Override
    public ManagedContent managedDetail(Integer actor, Integer id) {
        User u = manager(actor);
        id(id);
        Content c = repo.findById(id).orElseThrow(ServiceAccessSupport::missing);
        if (u.getRole().getRoleName() != RoleName.ADMIN) {
            own(u, c);
        }
        return view(c);
    }

    // Tạo bài mới. Người tạo luôn là actor lấy từ phiên đăng nhập (không nhận từ client).
    // Trạng thái ban đầu do entity quyết định (mặc định là DRAFT).
    // READ_COMMITTED: mức cô lập transaction đủ dùng cho thao tác ghi đơn giản.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManagedContent create(Integer actor, WriteContent in) {
        User u = manager(actor);
        Content c = new Content();
        c.setCreatedByUser(u);
        apply(c, in);
        return view(repo.saveAndFlush(c));
    }

    // QUAN TRỌNG: sửa bài.
    // Quy tắc: phải là chủ bài (ngay cả ADMIN cũng không sửa bài của người khác)
    // và bài chưa bị ẩn. Khóa bản ghi (lock) trước để tránh hai người sửa cùng lúc.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManagedContent update(Integer actor, Integer id, WriteContent in) {
        User u = manager(actor);
        Content c = lock(id);
        own(u, c);
        if (c.getContentStatus() == ContentStatus.HIDDEN) {
            throw conflict("Bài viết đã bị ẩn");
        }
        apply(c, in);
        return view(repo.saveAndFlush(c));
    }

    // QUAN TRỌNG: công bố bài (DRAFT → PUBLISHED).
    // Chỉ chủ bài mới được công bố, và chỉ bài đang ở trạng thái nháp.
    // Khóa bản ghi để tránh công bố trùng khi hai request đến cùng lúc.
    // Thời điểm công bố gán theo giờ Việt Nam.
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManagedContent publish(Integer actor, Integer id) {
        User u = manager(actor);
        Content c = lock(id);
        own(u, c);
        if (c.getContentStatus() != ContentStatus.DRAFT) {
            throw conflict("Chỉ công bố bản nháp");
        }
        c.setContentStatus(ContentStatus.PUBLISHED);
        c.setPublishedAt(LocalDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh")));
        return view(repo.saveAndFlush(c));
    }

    // QUAN TRỌNG: ẩn bài (PUBLISHED → HIDDEN), tức là "hậu kiểm" sau khi đã công bố.
    // Chỉ ADMIN mới được làm, và ADMIN đó phải có hồ sơ nhân viên (Employee)
    // vì cần ghi nhận người kiểm duyệt (moderator) là một Employee.
    // Không yêu cầu là chủ bài: ADMIN gỡ được bài của MEDICAL.
    // Sau khi ẩn sẽ gửi thông báo cho tác giả (notifications.contentHidden).
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManagedContent hide(Integer actor, Integer id) {
        User u = manager(actor);
        if (u.getRole().getRoleName() != RoleName.ADMIN
                || u.getEmployee() == null
                || u.getEmployee().getEmployeeId() == null) {
            throw denied();
        }
        Content c = lock(id);
        if (c.getContentStatus() != ContentStatus.PUBLISHED) {
            throw conflict("Chỉ hậu kiểm bài đã công bố");
        }
        c.setContentStatus(ContentStatus.HIDDEN);
        c.setModerator(u.getEmployee());
        Content saved = repo.saveAndFlush(c);
        notifications.contentHidden(saved);
        return view(saved);
    }

    // ------------------------------------------------------------------
    // HÀM HỖ TRỢ (private)
    // ------------------------------------------------------------------

    // QUAN TRỌNG: cổng phân quyền cho nhóm quản lý.
    // Trước hết qua kiểm tra tài khoản chung (ACTIVE, đã xác thực email...), sau đó:
    //  - MEDICAL: được phép.
    //  - ADMIN: chỉ được khi có permission ADMIN_MANAGE_CONTENT.
    //  - Role khác: 403.
    // Trả về User để các hàm sau dùng lại, không phải query lần nữa.
    private User manager(Integer actor) {
        User u = access.account(actor);
        if (u.getRole().getRoleName() == RoleName.MEDICAL) {
            return u;
        }
        if (u.getRole().getRoleName() == RoleName.ADMIN
                && permissions.hasPermission(actor, PermissionCode.ADMIN_MANAGE_CONTENT)) {
            return u;
        }
        throw denied();
    }

    // Kiểm tra ID rồi load bài viết kèm khóa ghi (pessimistic lock).
    // Dùng cho mọi thao tác thay đổi dữ liệu để tránh xung đột đồng thời.
    private Content lock(Integer id) {
        id(id);
        return repo.findByIdForUpdate(id).orElseThrow(ServiceAccessSupport::missing);
    }

    // Kiểm tra quyền sở hữu: user phải chính là người tạo bài, nếu không ném 403.
    private void own(User u, Content c) {
        if (!Objects.equals(u.getUserId(), c.getCreatedByUser().getUserId())) {
            throw denied();
        }
    }

    // Validate dữ liệu đầu vào lần nữa ở tầng service (không chỉ tin @Valid ở controller),
    // rồi gán vào entity.
    // Giới hạn: tiêu đề tối đa 150 ký tự; nội dung tối đa 15000 ký tự và 60000 byte UTF-8
    // (tiếng Việt có dấu chiếm nhiều byte hơn ký tự nên cần kiểm tra cả hai).
    // Dữ liệu được trim() trước khi lưu.
    private void apply(Content c, WriteContent in) {
        if (in == null || in.contentType() == null
                || in.title() == null || in.title().isBlank() || in.title().length() > 150
                || in.body() == null || in.body().isBlank() || in.body().length() > 15000
                || in.body().getBytes(StandardCharsets.UTF_8).length > 60000) {
            throw new IllegalArgumentException(
                    "Tiêu đề tối đa 150; nội dung tối đa 15000 ký tự và 60000 byte");
        }
        c.setTitle(in.title().trim());
        c.setBody(in.body().trim());
        c.setContentType(in.contentType());
    }

    // Tên tác giả hiển thị công khai:
    //  - Có đơn vị y tế: hiển thị tên đơn vị (không lộ tên cá nhân).
    //  - Không có (ADMIN): dùng tên kênh chung "BloodDonation" để không lộ danh tính ADMIN.
    private String author(Content c) {
        User u = c.getCreatedByUser();
        if (u.getMedicalUnit() != null) {
            return u.getMedicalUnit().getMedicalUnitName();
        }
        return "BloodDonation";
    }

    // Chuyển entity Content sang DTO ManagedContent (dành cho người quản lý).
    // moderatorId có thể null nếu bài chưa bị hậu kiểm.
    private ManagedContent view(Content c) {
        return new ManagedContent(
                c.getContentId(), c.getTitle(), c.getBody(), c.getContentType(), c.getContentStatus(),
                c.getCreatedByUser().getUserId(),
                c.getModerator() == null ? null : c.getModerator().getEmployeeId(),
                c.getCreatedAt(), c.getUpdatedAt(), c.getPublishedAt());
    }
}