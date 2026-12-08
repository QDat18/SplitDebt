package com.splitdebt.api.repository;

import com.splitdebt.api.entity.GroupPostOption;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GroupPostOptionRepository extends JpaRepository<GroupPostOption, Long> {
    List<GroupPostOption> findByPostIdOrderBySortOrderAscIdAsc(Long postId);

    List<GroupPostOption> findByPostIdInOrderBySortOrderAscIdAsc(List<Long> postIds);

    void deleteByPostId(Long postId);
}

