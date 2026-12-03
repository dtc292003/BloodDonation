package com.example.blooddonation.controller;

import com.example.blooddonation.entity.Role;
import com.example.blooddonation.service.RoleService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/roles")
@RequiredArgsConstructor
public class RoleController {

    private final RoleService roleService;

    // Get All Roles
    @GetMapping
    public ResponseEntity<List<Role>> getAll() {
        return ResponseEntity.ok(
                roleService.getAllRoles()
        );
    }

    // Get Role By ID
    @GetMapping("/{id}")
    public ResponseEntity<Role> getById(
            @PathVariable Integer id
    ) {
        return ResponseEntity.ok(
                roleService.getById(id)
        );
    }
}