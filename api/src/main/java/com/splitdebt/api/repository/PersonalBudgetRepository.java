package com.splitdebt.api.repository;

import com.splitdebt.api.entity.PersonalBudget;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PersonalBudgetRepository extends JpaRepository<PersonalBudget, Long> {
    Optional<PersonalBudget> findByUserIdAndMonthYear(Long userId, String monthYear);
}

