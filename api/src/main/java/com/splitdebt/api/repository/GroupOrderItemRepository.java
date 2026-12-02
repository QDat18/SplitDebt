package com.splitdebt.api.repository;

import com.splitdebt.api.entity.GroupOrderItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface GroupOrderItemRepository extends JpaRepository<GroupOrderItem, Long> {
    List<GroupOrderItem> findBySessionIdOrderByCreatedAtAsc(Long sessionId);
}

