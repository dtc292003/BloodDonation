package com.example.blooddonation.service;

import com.example.blooddonation.enums.DonationType;
import com.example.blooddonation.enums.MatchStatus;

import java.util.Locale;
import java.util.Set;

/** Chi la bo loc de moi ket noi; khong phai ket luan tuong thich truyen mau. */
public final class BloodMatchingPolicy {

    // Tám nhóm máu hợp lệ theo hệ ABO + Rh.
    private static final Set<String> TYPES =
            Set.of("O-", "O+", "A-", "A+", "B-", "B+", "AB-", "AB+");

    private BloodMatchingPolicy() {
    }

    // Chuẩn hóa nhóm máu người dùng nhập: bỏ khoảng trắng, đổi sang chữ hoa.
    // Ném lỗi nếu thiếu hoặc không thuộc 8 nhóm hợp lệ.
    public static String normalize(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Missing blood type");
        }
        String t = raw.trim().toUpperCase(Locale.ROOT);
        if (!TYPES.contains(t)) {
            throw new IllegalArgumentException("Unknown blood type");
        }
        return t;
    }

    // Kiểm tra nhóm máu người hiến (donor) có thể đáp ứng nhóm máu được yêu cầu (requested)
    // theo loại hiến hay không. Đây chỉ là bộ lọc để mời kết nối, không phải kết luận y tế.
    public static boolean compatible(String donor, String requested, DonationType type) {
        // Dữ liệu thiếu hoặc không hợp lệ thì coi như không tương thích.
        if (donor == null || requested == null
                || !TYPES.contains(donor) || !TYPES.contains(requested)) {
            return false;
        }

        // Tiểu cầu: lọc thận trọng, yêu cầu trùng khớp hoàn toàn nhóm ABO và Rh.
        if (type == DonationType.PLATELETS) {
            return donor.equals(requested);
        }

        // Các loại hiến khác ngoài máu toàn phần và tiểu cầu chưa hỗ trợ.
        if (type != DonationType.WHOLE_BLOOD) {
            return false;
        }

        // Máu toàn phần: tách phần ABO (bỏ ký tự +/- ở cuối).
        String d = donor.substring(0, donor.length() - 1);
        String r = requested.substring(0, requested.length() - 1);

        // ABO phù hợp nếu người hiến là O, hoặc cùng nhóm, hoặc người nhận là AB.
        boolean abo = d.equals("O") || d.equals(r) || r.equals("AB");

        // Rh phù hợp nếu người hiến Rh- (cho được cả Rh- lẫn Rh+),
        // hoặc người nhận Rh+ (nhận được cả hai).
        boolean rh = donor.endsWith("-") || requested.endsWith("+");

        return abo && rh;
    }

    // Match được coi là "còn hiệu lực" khi đang chờ phản hồi (PENDING) hoặc đã chấp nhận (ACCEPTED).
    public static boolean active(MatchStatus s) {
        return s == MatchStatus.PENDING || s == MatchStatus.ACCEPTED;
    }

    // Chỉ hỗ trợ ghép cho máu toàn phần và tiểu cầu.
    public static boolean supports(DonationType t) {
        return t == DonationType.WHOLE_BLOOD || t == DonationType.PLATELETS;
    }
}