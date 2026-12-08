package com.splitdebt.api.repository;

import com.splitdebt.api.entity.GroupPostAck;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GroupPostAckRepository extends JpaRepository<GroupPostAck, Long> {
    List<GroupPostAck> findByPostIdIn(List<Long> postIds);

    Optional<GroupPostAck> findByPostIdAndUserId(Long postId, Long userId);

    void deleteByPostId(Long postId);
}

