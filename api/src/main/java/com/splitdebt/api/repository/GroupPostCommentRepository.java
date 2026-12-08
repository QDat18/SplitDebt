package com.splitdebt.api.repository;

import com.splitdebt.api.entity.GroupPostComment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GroupPostCommentRepository extends JpaRepository<GroupPostComment, Long> {
    List<GroupPostComment> findByPostIdOrderByCreatedAtAsc(Long postId);

    List<GroupPostComment> findByPostIdInOrderByCreatedAtAsc(List<Long> postIds);

    void deleteByPostId(Long postId);
}

