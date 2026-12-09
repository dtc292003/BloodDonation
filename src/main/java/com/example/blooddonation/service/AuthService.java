package com.example.blooddonation.service;

import com.example.blooddonation.dto.*;
import com.example.blooddonation.entity.User;

public interface AuthService {

    RegisterResponse register(RegisterRequest request);

    User authenticateUser(LoginRequest request);

    LoginResponse login(LoginRequest request);

    LoginResponse refresh(RefreshTokenRequest request);



    void logout(RefreshTokenRequest request);

    void changeTemporaryPassword(
            ChangeTemporaryPasswordRequest request
    );
}