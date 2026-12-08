package com.splitdebt.api.repository;

import com.splitdebt.api.entity.BotPendingAction;
import com.splitdebt.api.entity.enums.BotActionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BotPendingActionRepository extends JpaRepository<BotPendingAction, Long> {

    /** Khoá dòng khi xác nhận/hoàn tác để bấm nút 2 lần không làm việc 2 lần. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from BotPendingAction a where a.id = :id")
    Optional<BotPendingAction> findForUpdate(@Param("id") Long id);

    List<BotPendingAction> findByMessageIdIn(Collection<Long> messageIds);

    Optional<BotPendingAction> findFirstByGroupIdAndRequesterIdAndStatusOrderByResolvedAtDesc(
            Long groupId, Long requesterId, BotActionStatus status);
}
