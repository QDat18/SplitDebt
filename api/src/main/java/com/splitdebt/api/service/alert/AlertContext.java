package com.splitdebt.api.service.alert;

import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupAlertSetting;
import com.splitdebt.api.entity.GroupMember;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Dữ liệu chung cho một lần chạy luật trên một nhóm.
 *
 * @param now           thời điểm hiện tại theo múi giờ cảnh báo (lấy từ alertClock)
 * @param activeMembers thành viên ACTIVE của nhóm tại thời điểm chạy
 */
public record AlertContext(
        Group group,
        GroupAlertSetting setting,
        LocalDateTime now,
        List<GroupMember> activeMembers
) {
    public Long groupId() {
        return group.getId();
    }

    public boolean isActiveMember(Long userId) {
        return userId != null && activeMembers.stream()
                .anyMatch(m -> m.getUser() != null && userId.equals(m.getUser().getId()));
    }
}
