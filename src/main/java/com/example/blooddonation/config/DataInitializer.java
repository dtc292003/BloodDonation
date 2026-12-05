package com.example.blooddonation.config;

import com.example.blooddonation.entity.Permission;
import com.example.blooddonation.entity.Role;
import com.example.blooddonation.enums.PermissionCode;
import com.example.blooddonation.enums.RoleName;
import com.example.blooddonation.repository.PermissionRepository;
import com.example.blooddonation.repository.RoleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class DataInitializer implements ApplicationRunner {

    private final RoleRepository roleRepo;
    private final PermissionRepository permissionRepo;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedRoles();
        seedPermissions();
    }

    // Role

    private void seedRoles() {
        for (RoleName name : RoleName.values()) {
            if (!roleRepo.existsByRoleName(name)) {
                Role role = new Role();
                role.setRoleName(name);
                roleRepo.save(role);
            }
        }
    }

    //Permission

    private void seedPermissions() {
        for (PermissionCode code : PermissionCode.values()) {
            var existing = permissionRepo.findByPermissionCode(code.name());

            if (existing.isPresent()) {
                if (existing.get().getAllowedRole() != code.getAllowedRole()) {
                    throw new IllegalStateException("AllowedRole không khớp: " + code.name());
                }
                continue;
            }

            Permission permission = new Permission();
            permission.setPermissionCode(code.name());
            permission.setPermissionName(code.getPermissionName());
            permission.setAllowedRole(code.getAllowedRole());
            permission.setDescription(code.getDescription());
            permissionRepo.save(permission);
        }
    }
}