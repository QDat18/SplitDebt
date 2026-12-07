/**
 * Trách nhiệm file: Truy vấn lịch sử giao dịch Quỹ nhóm (Thủ quỹ ảo).
 */

package com.splitdebt.api.repository;

import com.splitdebt.api.entity.GroupFundTransaction;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface GroupFundTransactionRepository extends JpaRepository<GroupFundTransaction, Long> {

    @EntityGraph(attributePaths = {"group", "user", "createdBy"})
    List<GroupFundTransaction> findByGroupIdOrderByCreatedAtDesc(Long groupId);
}

