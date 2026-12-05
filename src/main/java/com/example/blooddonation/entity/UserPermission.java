package com.example.blooddonation.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;

@Entity
@Table(name = "user_permission")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserPermission {

    @EmbeddedId
    private UserPermissionId id;


    @MapsId("userId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @MapsId("permissionId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "permission_id", nullable = false)
    private Permission permission;


    public UserPermission(User user, Permission permission) {
        this.user = Objects.requireNonNull(user);
        this.permission = Objects.requireNonNull(permission);
        this.id = new UserPermissionId(
                Objects.requireNonNull(user.getUserId()),
                Objects.requireNonNull(permission.getPermissionId())
        );
    }
}