package com.example.blooddonation.service;
import com.example.blooddonation.entity.User;
import com.example.blooddonation.enums.*;
import com.example.blooddonation.repository.UserRepository;
import com.example.blooddonation.security.AccountOperationalPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Kiểm tra DB tại service; không tin role hoặc userId từ request body. */
@Component @RequiredArgsConstructor
public class ServiceAccessSupport {
    private final UserRepository users;
    public User account(Integer id) {
        if (id == null || id <= 0) throw denied();
        User u = users.findByIdWithRole(id).orElseThrow(ServiceAccessSupport::denied);
        if (u.getUserStatus() != UserStatus.ACTIVE || !Boolean.TRUE.equals(u.getEmailVerified())
                || u.isMustChangePassword() || !AccountOperationalPolicy.allows(u)) throw denied();
        return u;
    }
    public static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN,"Không có quyền thực hiện");
    }
    public static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND,"Không tìm thấy dữ liệu");
    }
    public static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT,message);
    }
    public static void id(Integer id) {
        if (id == null || id <= 0) throw new IllegalArgumentException("ID không hợp lệ");
    }
    public static PageRequest page(int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long)page*size > Integer.MAX_VALUE)
            throw new IllegalArgumentException("page >= 0, size từ 1 đến 100");
        return PageRequest.of(page,size);
    }
}