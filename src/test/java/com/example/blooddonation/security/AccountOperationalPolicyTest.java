package com.example.blooddonation.security;

import com.example.blooddonation.entity.*;
import com.example.blooddonation.enums.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AccountOperationalPolicyTest {
    private User user(RoleName name) {
        User u = new User(); Role role = new Role(); role.setRoleName(name); u.setRole(role); return u;
    }
    private MedicalUnit activeUnit() {
        MedicalUnit m = new MedicalUnit(); m.setApprovalStatus(ApprovalStatus.APPROVED);
        m.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE); return m;
    }
    private Employee employee(User u, MedicalUnit m) {
        Employee e = new Employee(); e.setUser(u); e.setMedicalUnit(m); e.setEmploymentStatus(EmploymentStatus.ACTIVE);
        u.setEmployee(e); return e;
    }
    @Test void userNeedsNoEmployeeOrMedicalUnit() { assertTrue(AccountOperationalPolicy.allows(user(RoleName.USER))); }
    @Test void approvedMedicalMustAlsoBeOperational() {
        User u = user(RoleName.MEDICAL); MedicalUnit m = activeUnit(); u.setMedicalUnit(m);
        assertTrue(AccountOperationalPolicy.allows(u));
        m.setMedicalUnitStatus(MedicalUnitStatus.SUSPENDED); assertFalse(AccountOperationalPolicy.allows(u));
    }
    @Test void staffMustHaveActiveEmployeeAndUnit() {
        User u = user(RoleName.STAFF); assertFalse(AccountOperationalPolicy.allows(u));
        MedicalUnit m = activeUnit(); Employee e = employee(u, m); assertTrue(AccountOperationalPolicy.allows(u));
        m.setMedicalUnitStatus(MedicalUnitStatus.SUSPENDED); assertFalse(AccountOperationalPolicy.allows(u));
        m.setMedicalUnitStatus(MedicalUnitStatus.ACTIVE); e.setEmploymentStatus(EmploymentStatus.LEFT);
        assertFalse(AccountOperationalPolicy.allows(u));
    }
    @Test void adminMustHaveActiveEmployeeWithoutUnit() {
        User u = user(RoleName.ADMIN); assertFalse(AccountOperationalPolicy.allows(u));
        Employee e = employee(u, null); assertTrue(AccountOperationalPolicy.allows(u));
        e.setEmploymentStatus(EmploymentStatus.SUSPENDED); assertFalse(AccountOperationalPolicy.allows(u));
        e.setEmploymentStatus(EmploymentStatus.ACTIVE); e.setMedicalUnit(activeUnit());
        assertFalse(AccountOperationalPolicy.allows(u));
    }
}