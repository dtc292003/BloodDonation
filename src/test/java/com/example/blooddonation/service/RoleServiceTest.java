package com.example.blooddonation.service;

import com.example.blooddonation.entity.Role;
import com.example.blooddonation.enums.RoleName;
import com.example.blooddonation.exception.ResourceNotFoundException;
import com.example.blooddonation.repository.RoleRepository;
import com.example.blooddonation.service.impl.RoleServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RoleServiceTest {

    @Mock
    private RoleRepository roleRepo;

    @InjectMocks
    private RoleServiceImpl roleService;

    @Test
    void shouldReturnAllRoles() {
        List<Role> roles = List.of(
                new Role(1, RoleName.USER),
                new Role(2, RoleName.MEDICAL),
                new Role(3, RoleName.ADMIN),
                new Role(4, RoleName.STAFF)
        );
        when(roleRepo.findAll()).thenReturn(roles);

        assertEquals(roles, roleService.getAllRoles());
        verify(roleRepo).findAll();
        verifyNoMoreInteractions(roleRepo);
    }

    @Test
    void shouldReturnRoleById() {
        Role role = new Role(4, RoleName.STAFF);
        when(roleRepo.findById(4)).thenReturn(Optional.of(role));

        assertSame(role, roleService.getById(4));
        verify(roleRepo).findById(4);
    }

    @Test
    void shouldRejectUnknownRole() {
        when(roleRepo.findById(99)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> roleService.getById(99));
        verify(roleRepo).findById(99);
    }
}