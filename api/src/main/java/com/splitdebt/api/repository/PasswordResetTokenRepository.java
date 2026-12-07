/**
 * Trách nhiệm file: Truy vấn mã OTP đặt lại mật khẩu theo người dùng.
 */

package com.splitdebt.api.repository;

import com.splitdebt.api.entity.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

    Optional<PasswordResetToken> findTopByUserIdAndUsedFalseOrderByIdDesc(Long userId);

    List<PasswordResetToken> findByUserIdAndUsedFalse(Long userId);
}

