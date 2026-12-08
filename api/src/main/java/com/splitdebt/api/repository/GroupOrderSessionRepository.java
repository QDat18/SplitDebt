package com.splitdebt.api.repository;

import com.splitdebt.api.entity.GroupOrderSession;
import com.splitdebt.api.entity.enums.GroupOrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface GroupOrderSessionRepository extends JpaRepository<GroupOrderSession, Long> {
    List<GroupOrderSession> findByGroupIdOrderByCreatedAtDesc(Long groupId);

    List<GroupOrderSession> findByStatus(GroupOrderStatus status);

    Optional<GroupOrderSession> findFirstByGroupIdAndStatusOrderByCreatedAtDesc(Long groupId, GroupOrderStatus status);

    Optional<GroupOrderSession> findByShareToken(String shareToken);
}

