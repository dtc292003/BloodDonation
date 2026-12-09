package com.example.blooddonation.controller;
import com.example.blooddonation.dto.NotificationDtos.*;
import com.example.blooddonation.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController @RequestMapping("/api/notifications") @RequiredArgsConstructor
public class NotificationController {
    private final NotificationService service;
    @GetMapping public List<NotificationView> inbox(@AuthenticationPrincipal Jwt jwt,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return service.inbox(ContentController.actor(jwt),page,size);
    }
    @GetMapping("/unread-count") public UnreadCount unread(@AuthenticationPrincipal Jwt jwt) {return service.unread(ContentController.actor(jwt));}
    @PatchMapping("/{id}/read") public NotificationView read(@AuthenticationPrincipal Jwt jwt,@PathVariable Integer id) {return service.read(ContentController.actor(jwt),id);}
    @PatchMapping("/read-all") public ReadAllResult readAll(@AuthenticationPrincipal Jwt jwt) {return service.readAll(ContentController.actor(jwt));}
}