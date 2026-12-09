package com.example.blooddonation.dto;

import java.time.LocalDateTime;
public final class NotificationDtos {

    private NotificationDtos() {
    }

    public record NotificationView(
            Integer notificationId,
            String title,
            String content,
            String notificationType,
            String referenceType,
            Integer referenceId,
            boolean isRead,
            LocalDateTime createdAt,
            LocalDateTime readAt
    ) {
    }

    public record UnreadCount(long count) {
    }

    public record ReadAllResult(int updated) {
    }
}