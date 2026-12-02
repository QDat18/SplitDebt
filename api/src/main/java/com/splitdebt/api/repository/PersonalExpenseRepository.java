package com.splitdebt.api.repository;

import com.splitdebt.api.entity.PersonalExpense;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface PersonalExpenseRepository extends JpaRepository<PersonalExpense, Long> {
    List<PersonalExpense> findByUserIdOrderByExpenseDateDescIdDesc(Long userId);
}

