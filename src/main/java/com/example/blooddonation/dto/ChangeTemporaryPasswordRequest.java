package com.example.blooddonation.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChangeTemporaryPasswordRequest(

        @NotBlank(message = "Email không được để trống")
        @Email(message = "Email không đúng định dạng")
        @Size(max = 255)
        String email,

        @NotBlank(message = "Mật khẩu tạm không được để trống")
        String temporaryPassword,

        @NotBlank(message = "Mật khẩu mới không được để trống")
        @Size(min = 8, max = 64,
                message = "Mật khẩu phải từ 8 đến 64 ký tự")
        String newPassword

) {
    @Override
    public String toString() {
        return "ChangeTemporaryPasswordRequest[redacted]";
    }
}