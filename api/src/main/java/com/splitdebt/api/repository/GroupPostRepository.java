package com.splitdebt.api.repository;

import com.splitdebt.api.entity.GroupPost;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GroupPostRepository extends JpaRepository<GroupPost, Long> {
    List<GroupPost> findByGroupIdOrderByPinnedDescCreatedAtDesc(Long groupId);

    Optional<GroupPost> findByIdAndGroupId(Long id, Long groupId);
}

