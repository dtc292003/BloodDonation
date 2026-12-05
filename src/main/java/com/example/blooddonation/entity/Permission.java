package com.example.blooddonation.entity;

import com.example.blooddonation.enums.AllowedRole;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "permission")
@Getter
@Setter
@NoArgsConstructor
public class Permission {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "permission_id")
    private Integer permissionId;

    @Column(name = "permission_code", nullable = false, unique = true, length = 80)
    private String permissionCode;

    @Column(name = "permission_name", nullable = false, length = 150)
    private String permissionName;

    @Enumerated(EnumType.STRING)
    @Column(name = "allowed_role", nullable = false, length = 20)
    private AllowedRole allowedRole;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;
}