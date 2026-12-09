package com.example.blooddonation.dto;

import com.example.blooddonation.enums.ContentStatus;
import com.example.blooddonation.enums.ContentType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public final class ContentDtos {
    private ContentDtos() {
    }
    public record WriteContent(
            @NotBlank @Size(max = 150) String title,
            @NotBlank @Size(max = 15000) String body,
            @NotNull ContentType contentType
    ) {
    }

    public record FeedItem(
            Integer contentId,
            String title,
            ContentType contentType,
            String authorName,
            LocalDateTime publishedAt
    ) {
    }

    public record PublicContent(
            Integer contentId,
            String title,
            String body,
            ContentType contentType,
            String authorName,
            LocalDateTime publishedAt
    ) {
    }

    public record ManagedContent(
            Integer contentId,
            String title,
            String body,
            ContentType contentType,
            ContentStatus contentStatus,
            Integer creatorId,
            Integer moderatorId,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            LocalDateTime publishedAt
    ) {
    }
}