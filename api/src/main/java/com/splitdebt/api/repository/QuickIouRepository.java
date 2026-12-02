package com.splitdebt.api.repository;

import com.splitdebt.api.entity.QuickIou;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface QuickIouRepository extends JpaRepository<QuickIou, Long> {
    List<QuickIou> findByUserIdOrderBySettledAscCreatedAtDesc(Long userId);
}

