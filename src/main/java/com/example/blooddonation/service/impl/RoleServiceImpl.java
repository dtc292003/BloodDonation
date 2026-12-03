package com.example.blooddonation.service.impl;

import com.example.blooddonation.entity.Role;
import com.example.blooddonation.repository.RoleRepository;
import com.example.blooddonation.service.RoleService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.example.blooddonation.exception.ResourceNotFoundException;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RoleServiceImpl implements RoleService {

    private final RoleRepository roleRepo;

    // Get All Roles
    @Override
    public List<Role> getAllRoles() {
        return roleRepo.findAll();
    }

    // Get Role By ID
    @Override
    public Role getById(Integer id) {
        return roleRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy Role với ID: " + id
                ));
    }


}