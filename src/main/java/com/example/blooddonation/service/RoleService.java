package com.example.blooddonation.service;

import com.example.blooddonation.entity.Role;

import java.util.List;

public interface RoleService {

    List<Role> getAllRoles();

    Role getById(Integer id);
}