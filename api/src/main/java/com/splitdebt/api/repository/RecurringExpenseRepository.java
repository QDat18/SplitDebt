package com.splitdebt.api.repository;

import com.splitdebt.api.entity.RecurringExpense;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;

@Repository
public interface RecurringExpenseRepository extends JpaRepository<RecurringExpense, Long> {
    List<RecurringExpense> findByGroupIdAndActiveTrueOrderByDayOfMonthAsc(Long groupId);

    @EntityGraph(attributePaths = {"group", "payer"})
    List<RecurringExpense> findByActiveTrueAndNextRunDateLessThanEqual(LocalDate date);
}

