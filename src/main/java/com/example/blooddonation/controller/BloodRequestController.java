package com.example.blooddonation.controller;

import com.example.blooddonation.dto.BloodRequestDtos.*;
import com.example.blooddonation.service.BloodRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * API cho Yêu cầu máu (blood-requests) và Ghép nối người hiến (matches) - Module 06.
 * Controller chỉ lấy id người dùng từ JWT rồi chuyển cho service; phân quyền chi tiết
 * nằm ở SecurityConfig và BloodRequestService.
 */
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class BloodRequestController {

    private final BloodRequestService service;

    // Nhóm: thông tin chung và tạo yêu cầu

    // GET /api/blood-requests/identity: lấy citizenId của người đang đăng nhập.
    @GetMapping("/blood-requests/identity")
    public IdentityView identity(@AuthenticationPrincipal Jwt jwt) {
        return service.identity(actor(jwt));
    }

    // GET /api/blood-requests/units: danh sách cơ sở y tế có thể chọn khi tạo yêu cầu.
    @GetMapping("/blood-requests/units")
    public List<UnitOption> units(@AuthenticationPrincipal Jwt jwt) {
        return service.units(actor(jwt));
    }

    // POST /api/blood-requests: tạo yêu cầu máu mới, trả về 201 Created.
    @PostMapping("/blood-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public RequestView create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateRequest in
    ) {
        return service.create(actor(jwt), in);
    }

    // Nhóm: xem và đóng yêu cầu

    // GET /api/blood-requests/available: các yêu cầu đang mở để người hiến ứng tuyển.
    @GetMapping("/blood-requests/available")
    public List<RequestView> available(@AuthenticationPrincipal Jwt jwt) {
        return service.available(actor(jwt));
    }

    // GET /api/blood-requests/me: yêu cầu của tôi (USER) hoặc của cơ sở y tế (MEDICAL/STAFF).
    @GetMapping("/blood-requests/me")
    public List<RequestView> mine(@AuthenticationPrincipal Jwt jwt) {
        return service.mine(actor(jwt));
    }

    // GET /api/blood-requests/{requestId}: chi tiết một yêu cầu, mức thông tin tùy vai trò người xem.
    @GetMapping("/blood-requests/{requestId}")
    public RequestView detail(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer requestId
    ) {
        return service.detail(actor(jwt), requestId);
    }

    // PATCH /api/blood-requests/{requestId}/close: đóng yêu cầu, bắt buộc kèm lý do.
    @PatchMapping("/blood-requests/{requestId}/close")
    public RequestView close(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer requestId,
            @Valid @RequestBody CloseRequest in
    ) {
        return service.close(actor(jwt), requestId, in);
    }

    // Nhóm: mời và ứng tuyển

    // GET /api/blood-requests/{requestId}/candidates: gợi ý người hiến phù hợp để mời (bên quản lý).
    @GetMapping("/blood-requests/{requestId}/candidates")
    public List<Candidate> candidates(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer requestId
    ) {
        return service.candidates(actor(jwt), requestId);
    }

    // POST /api/blood-requests/{requestId}/invitations: bên quản lý mời một người hiến, trả về 201.
    @PostMapping("/blood-requests/{requestId}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    public MatchView invite(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer requestId,
            @Valid @RequestBody InviteRequest in
    ) {
        return service.invite(actor(jwt), requestId, in);
    }

    // POST /api/blood-requests/{requestId}/applications: người hiến tự ứng tuyển, trả về 201.
    // Body là tùy chọn (required = false): có thể gửi rỗng nếu không có ghi chú.
    @PostMapping("/blood-requests/{requestId}/applications")
    @ResponseStatus(HttpStatus.CREATED)
    public MatchView apply(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer requestId,
            @Valid @RequestBody(required = false) ApplyRequest in
    ) {
        return service.apply(actor(jwt), requestId, in);
    }

    // Nhóm: quản lý match

    // GET /api/blood-requests/{requestId}/matches: danh sách match của một yêu cầu (bên quản lý).
    @GetMapping("/blood-requests/{requestId}/matches")
    public List<MatchView> matches(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer requestId
    ) {
        return service.matches(actor(jwt), requestId);
    }

    // GET /api/matches/me: các match của chính người hiến đang đăng nhập.
    @GetMapping("/matches/me")
    public List<MatchView> myMatches(@AuthenticationPrincipal Jwt jwt) {
        return service.myMatches(actor(jwt));
    }

    // PATCH /api/matches/{matchId}/respond: chấp nhận hoặc từ chối một match đang chờ.
    @PatchMapping("/matches/{matchId}/respond")
    public MatchView respond(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer matchId,
            @Valid @RequestBody ResponseRequest in
    ) {
        return service.respond(actor(jwt), matchId, in);
    }

    // PATCH /api/matches/{matchId}/cancel: hủy một match còn hiệu lực, bắt buộc kèm lý do.
    @PatchMapping("/matches/{matchId}/cancel")
    public MatchView cancel(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Integer matchId,
            @Valid @RequestBody CloseRequest in
    ) {
        return service.cancelMatch(actor(jwt), matchId, in);
    }

    // Nhóm: tiện ích

    // Lấy id người dùng từ subject của JWT. Subject phải là số nguyên dương viết chuẩn
    // (không có số 0 đứng đầu, không dấu +), nếu không trả về 401.
    // Integer.parseInt(null) ném NumberFormatException nên jwt hoặc subject null cũng rơi vào 401.
    private Integer actor(Jwt jwt) {
        try {
            String s = jwt == null ? null : jwt.getSubject();
            int id = Integer.parseInt(s);
            if (id <= 0 || !Integer.toString(id).equals(s)) {
                throw new NumberFormatException();
            }
            return id;
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid token");
        }
    }
}