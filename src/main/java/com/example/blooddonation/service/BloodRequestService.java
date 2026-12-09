package com.example.blooddonation.service;

import com.example.blooddonation.dto.BloodRequestDtos.ApplyRequest;
import com.example.blooddonation.dto.BloodRequestDtos.Candidate;
import com.example.blooddonation.dto.BloodRequestDtos.CloseRequest;
import com.example.blooddonation.dto.BloodRequestDtos.CreateRequest;
import com.example.blooddonation.dto.BloodRequestDtos.IdentityView;
import com.example.blooddonation.dto.BloodRequestDtos.InviteRequest;
import com.example.blooddonation.dto.BloodRequestDtos.MatchView;
import com.example.blooddonation.dto.BloodRequestDtos.RequestView;
import com.example.blooddonation.dto.BloodRequestDtos.ResponseRequest;
import com.example.blooddonation.dto.BloodRequestDtos.UnitOption;

import java.util.List;

public interface BloodRequestService {

    // Lấy thông tin định danh (citizenId) của người đang đăng nhập.
    IdentityView identity(Integer actor);

    // Danh sách cơ sở y tế có thể chọn khi tạo yêu cầu máu.
    List<UnitOption> units(Integer actor);

    // Tạo yêu cầu máu mới (do người dân hoặc nhân viên y tế tạo).
    RequestView create(Integer actor, CreateRequest request);

    // Danh sách yêu cầu máu đang mở để người hiến xem và ứng tuyển.
    List<RequestView> available(Integer actor);

    // Danh sách yêu cầu máu do chính người dùng (hoặc cơ sở của nhân viên) tạo.
    List<RequestView> mine(Integer actor);

    // Xem chi tiết một yêu cầu máu.
    RequestView detail(Integer actor, Integer requestId);

    // Đóng yêu cầu máu, bắt buộc kèm lý do.
    RequestView close(Integer actor, Integer requestId, CloseRequest request);

    // Danh sách người hiến có nhóm máu phù hợp để mời cho một yêu cầu.
    List<Candidate> candidates(Integer actor, Integer requestId);

    // Nhân viên mời một người hiến vào yêu cầu, tạo match ở trạng thái chờ phản hồi.
    MatchView invite(Integer actor, Integer requestId, InviteRequest request);

    // Người hiến chủ động ứng tuyển vào một yêu cầu.
    MatchView apply(Integer actor, Integer requestId, ApplyRequest request);

    // Danh sách match của một yêu cầu máu.
    List<MatchView> matches(Integer actor, Integer requestId);

    // Danh sách match của chính người hiến đang đăng nhập.
    List<MatchView> myMatches(Integer actor);

    // Người hiến chấp nhận hoặc từ chối lời mời (ResponseRequest.accept).
    MatchView respond(Integer actor, Integer matchId, ResponseRequest request);

    // Hủy một match đang còn hiệu lực, bắt buộc kèm lý do.
    MatchView cancelMatch(Integer actor, Integer matchId, CloseRequest request);
}