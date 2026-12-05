package com.example.blooddonation.repository;

import com.example.blooddonation.entity.Employee;
import com.example.blooddonation.enums.RoleName;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface EmployeeRepository extends JpaRepository<Employee, Integer> {
    Optional<Employee> findByUser_UserId(Integer userId);

    @Query("SELECT e.user.userId FROM Employee e WHERE e.medicalUnit.medicalUnitId = :id")
    List<Integer> findUserIdsByMedicalUnitId(@Param("id") Integer id);

    List<Employee> findByMedicalUnit_MedicalUnitIdAndUser_Role_RoleNameOrderByEmployeeIdAsc(
            Integer medicalUnitId, RoleName roleName);

    @Query("SELECT e.user.userId FROM Employee e WHERE e.employeeId = :id")
    Optional<Integer> findUserIdByEmployeeId(@Param("id") Integer employeeId);
}