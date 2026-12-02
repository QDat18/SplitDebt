package com.splitdebt.api.repository;

import com.splitdebt.api.entity.GroupOrderSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface GroupOrderSessionRepository extends JpaRepository<GroupOrderSession, Long> {
    List<GroupOrderSession> findByGroupIdOrderByCreatedAtDesc(Long groupId);
}

