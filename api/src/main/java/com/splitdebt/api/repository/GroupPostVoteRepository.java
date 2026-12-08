package com.splitdebt.api.repository;

import com.splitdebt.api.entity.GroupPostVote;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GroupPostVoteRepository extends JpaRepository<GroupPostVote, Long> {
    List<GroupPostVote> findByPostId(Long postId);

    List<GroupPostVote> findByPostIdIn(List<Long> postIds);

    List<GroupPostVote> findByPostIdAndUserId(Long postId, Long userId);

    Optional<GroupPostVote> findByOptionIdAndUserId(Long optionId, Long userId);

    void deleteByPostIdAndUserId(Long postId, Long userId);

    void deleteByPostId(Long postId);
}

