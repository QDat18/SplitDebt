package com.splitdebt.api.repository;

import com.splitdebt.api.entity.LlmUsageLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;

public interface LlmUsageLogRepository extends JpaRepository<LlmUsageLog, Long> {
    long countByGroupIdAndCreatedAtAfter(Long groupId, LocalDateTime since);

    long countByUserIdAndFeatureAndCreatedAtAfter(Long userId, String feature, LocalDateTime since);
}

