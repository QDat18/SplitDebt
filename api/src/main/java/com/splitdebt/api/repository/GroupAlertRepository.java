package com.splitdebt.api.repository;

import com.splitdebt.api.entity.GroupAlert;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface GroupAlertRepository extends JpaRepository<GroupAlert, Long> {

    boolean existsByDedupKey(String dedupKey);

    List<GroupAlert> findByGroupIdAndCreatedAtAfterOrderByCreatedAtDesc(Long groupId, LocalDateTime after);

    long countByGroupId(Long groupId);
}
