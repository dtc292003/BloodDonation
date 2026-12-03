package com.example.blooddonation.repository;

import com.example.blooddonation.entity.RefreshToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Integer> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    // Đọc ID chủ sở hữu trước khi khóa USER rồi khóa RefreshToken.
    @Query("SELECT rt.user.userId FROM RefreshToken rt WHERE rt.tokenHash = :tokenHash")
    Optional<Integer> findOwnerIdByTokenHash(@Param("tokenHash") String tokenHash);

    @Modifying
    @Query("""
    UPDATE RefreshToken rt
    SET rt.revokedAt = :now
    WHERE rt.user.userId = :userId
      AND rt.revokedAt IS NULL
""")
    int revokeAllByUserId(
            @Param("userId") Integer userId,
            @Param("now") Instant now
    );
}