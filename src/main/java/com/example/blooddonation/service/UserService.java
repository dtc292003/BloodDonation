package com.example.blooddonation.service;

import com.example.blooddonation.dto.UserResponse;
import com.example.blooddonation.dto.UserUpdateRequest;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.ActionType;

import java.util.List;

public interface UserService {
    List<UserResponse> getAllUser();
    User getById(Integer id);
    UserResponse getUserResponse(Integer id);
    UserResponse getUserResponseByEmail(String email);
    UserResponse updateUser(Integer id, UserUpdateRequest request);
    User getByEmail(String email);
    User changeStatusByAdmin(
            Integer targetUserId,
            Integer adminId,
            ActionType action,
            String reason
    );
}