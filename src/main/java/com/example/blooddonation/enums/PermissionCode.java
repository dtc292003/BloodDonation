package com.example.blooddonation.enums;

import java.util.Arrays;
import java.util.List;


public enum PermissionCode {

    // ===== Quyền của ADMIN =====

    ADMIN_MANAGE_ADMIN_PERMISSIONS(
            AllowedRole.ADMIN,
            "Quản lý quyền ADMIN",
            "Cấp hoặc thu hồi quyền ADMIN khác trong phạm vi quyền đang có."),

    ADMIN_MANAGE_USERS(
            AllowedRole.ADMIN,
            "Quản lý tài khoản",
            "Tra cứu, khóa và mở khóa tài khoản theo quy tắc hệ thống."),

    ADMIN_REVIEW_MEDICAL_UNITS(
            AllowedRole.ADMIN,
            "Xét duyệt đơn vị y tế",
            "Xem hồ sơ, giấy tờ, xét duyệt và quản lý trạng thái đơn vị."),

    ADMIN_REVIEW_EVENTS(
            AllowedRole.ADMIN,
            "Xét duyệt sự kiện",
            "Xem và xét duyệt sự kiện hiến máu."),

    ADMIN_MANAGE_CONTENT(
            AllowedRole.ADMIN,
            "Quản lý nội dung",
            "Tạo, công bố và ẩn nội dung theo nghiệp vụ."),

    ADMIN_VIEW_REPORTS(
            AllowedRole.ADMIN,
            "Xem thống kê báo cáo",
            "Xem thống kê quản trị hệ thống."),

    // ===== Quyền của STAFF =====

    STAFF_MANAGE_EVENTS(
            AllowedRole.STAFF,
            "Quản lý sự kiện",
            "Tạo và quản lý sự kiện, địa điểm sử dụng và khung giờ của đơn vị."),

    STAFF_REVIEW_REGISTRATIONS(
            AllowedRole.STAFF,
            "Xét duyệt đăng ký",
            "Duyệt hoặc từ chối đăng ký hiến máu của đơn vị."),

    STAFF_CHECK_IN(
            AllowedRole.STAFF,
            "Điểm danh",
            "Xác nhận check-in QR tại sự kiện của đơn vị."),

    STAFF_HEALTH_SCREENING(
            AllowedRole.STAFF,
            "Khám sàng lọc",
            "Ghi nhận khám sàng lọc trong phạm vi chuyên môn."),

    STAFF_RECORD_DONATIONS(
            AllowedRole.STAFF,
            "Ghi nhận lần hiến",
            "Lập và xác nhận kết quả lần hiến trong phạm vi chuyên môn."),

    STAFF_RECORD_BLOOD_TESTS(
            AllowedRole.STAFF,
            "Nhập xét nghiệm",
            "Ghi nhận kết quả xét nghiệm trong phạm vi chuyên môn."),

    STAFF_PUBLISH_BLOOD_TESTS(
            AllowedRole.STAFF,
            "Công bố xét nghiệm",
            "Công bố kết quả xét nghiệm được phép."),

    STAFF_MANAGE_BLOOD_REQUESTS(
            AllowedRole.STAFF,
            "Quản lý yêu cầu máu",
            "Tạo và quản lý yêu cầu máu, kết nối trong phạm vi đơn vị.");

    private final AllowedRole allowedRole;
    private final String permissionName;
    private final String description;

    PermissionCode(AllowedRole allowedRole, String permissionName, String description) {
        this.allowedRole = allowedRole;
        this.permissionName = permissionName;
        this.description = description;
    }

    public AllowedRole getAllowedRole() {
        return allowedRole;
    }

    public String getPermissionName() {
        return permissionName;
    }

    public String getDescription() {
        return description;
    }

    public static List<String> adminCodes() {
        return Arrays.stream(values())
                .filter(p -> p.allowedRole == AllowedRole.ADMIN)
                .map(Enum::name)
                .toList();
    }
}