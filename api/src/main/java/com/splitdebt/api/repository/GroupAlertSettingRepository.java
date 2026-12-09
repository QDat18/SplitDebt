package com.splitdebt.api.repository;

import com.splitdebt.api.entity.GroupAlertSetting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface GroupAlertSettingRepository extends JpaRepository<GroupAlertSetting, Long> {

    Optional<GroupAlertSetting> findByGroupId(Long groupId);
}
