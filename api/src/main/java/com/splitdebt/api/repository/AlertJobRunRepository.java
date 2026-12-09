package com.splitdebt.api.repository;

import com.splitdebt.api.entity.AlertJobRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AlertJobRunRepository extends JpaRepository<AlertJobRun, Long> {

    /** Lần chạy toàn bộ gần nhất đã xong (không tính chạy thử cho 1 nhóm). */
    Optional<AlertJobRun> findFirstByStatusAndTriggerSourceNotOrderByStartedAtDesc(String status, String excludedSource);
}
