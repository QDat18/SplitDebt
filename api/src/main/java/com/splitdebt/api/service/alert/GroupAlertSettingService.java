package com.splitdebt.api.service.alert;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.dto.alert.GroupAlertDto;
import com.splitdebt.api.dto.alert.GroupAlertSettingDto;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupAlert;
import com.splitdebt.api.entity.GroupAlertSetting;
import com.splitdebt.api.entity.GroupSetting;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.exception.GroupNotFoundException;
import com.splitdebt.api.repository.*;
import com.splitdebt.api.service.GroupAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Trách nhiệm file: Đọc/sửa cấu hình cảnh báo của nhóm và lấy lịch sử cảnh báo.
 * Mọi thành viên ACTIVE được xem; chỉ OWNER/ADMIN được sửa.
 */
@Service
@RequiredArgsConstructor
public class GroupAlertSettingService {

    private final GroupAlertSettingRepository settingRepository;
    private final GroupAlertRepository alertRepository;
    private final GroupRepository groupRepository;
    private final GroupSettingRepository groupSettingRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final GroupAccessService groupAccessService;
    private final GroupAlertService groupAlertService;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public GroupAlertSettingDto get(Long groupId, Long userId) {
        groupAccessService.requireActiveMember(groupId, userId);
        Group group = loadGroup(groupId);
        GroupAlertSetting s = settingRepository.findByGroupId(groupId).orElseGet(() -> GroupAlertSetting.defaults(group));
        return GroupAlertSettingDto.from(s, budget(groupId), canEdit(groupId, userId));
    }

    @Transactional
    public GroupAlertSettingDto update(Long groupId, Long userId, GroupAlertSettingDto req) {
        groupAccessService.requireAdmin(groupId, userId);
        if (req == null) throw new IllegalArgumentException("Thiếu dữ liệu cấu hình");
        validate(req);
        Group group = loadGroup(groupId);
        GroupAlertSetting s = settingRepository.findByGroupId(groupId).orElseGet(() -> GroupAlertSetting.defaults(group));
        if (req.getAlertsEnabled() != null) s.setAlertsEnabled(req.getAlertsEnabled());
        if (req.getOverdueEnabled() != null) s.setOverdueEnabled(req.getOverdueEnabled());
        if (req.getPendingConfirmEnabled() != null) s.setPendingConfirmEnabled(req.getPendingConfirmEnabled());
        if (req.getBudgetEnabled() != null) s.setBudgetEnabled(req.getBudgetEnabled());
        if (req.getAnomalyEnabled() != null) s.setAnomalyEnabled(req.getAnomalyEnabled());
        if (req.getFundLowEnabled() != null) s.setFundLowEnabled(req.getFundLowEnabled());
        if (req.getWeeklySummaryEnabled() != null) s.setWeeklySummaryEnabled(req.getWeeklySummaryEnabled());
        if (req.getOverdueDays() != null) s.setOverdueDays(req.getOverdueDays());
        if (req.getPendingConfirmDays() != null) s.setPendingConfirmDays(req.getPendingConfirmDays());
        if (req.getAnomalyMultiplier() != null) s.setAnomalyMultiplier(req.getAnomalyMultiplier());
        if (req.getAnomalyMinAmount() != null) s.setAnomalyMinAmount(req.getAnomalyMinAmount());
        if (req.getFundLowThreshold() != null) s.setFundLowThreshold(req.getFundLowThreshold());
        s = settingRepository.save(s);
        return GroupAlertSettingDto.from(s, budget(groupId), true);
    }

    @Transactional(readOnly = true)
    public List<GroupAlertDto> history(Long groupId, Long userId, int days) {
        groupAccessService.requireActiveMember(groupId, userId);
        int d = Math.max(1, Math.min(days, 180));
        LocalDateTime from = groupAlertService.now().minusDays(d);
        return alertRepository.findByGroupIdAndCreatedAtAfterOrderByCreatedAtDesc(groupId, from).stream()
                .filter(a -> groupAlertService.visibleTo(a, userId))
                .map(this::toDto)
                .toList();
    }

    /** Chỉ OWNER được chạy thử luật (khi bật app.alerts.demo-enabled). */
    public void requireOwner(Long groupId, Long userId) {
        boolean owner = groupMemberRepository.findByGroupIdAndUserId(groupId, userId)
                .filter(m -> m.getStatus() == GroupMemberStatus.ACTIVE && m.getRole() == GroupRole.OWNER)
                .isPresent();
        if (!owner) {
            throw new com.splitdebt.api.exception.GroupPermissionException("Chỉ trưởng nhóm mới chạy thử cảnh báo được");
        }
    }

    public GroupAlertDto toDto(GroupAlert a) {
        JsonNode card = null;
        try {
            if (a.getPayload() != null) card = objectMapper.readTree(a.getPayload());
        } catch (Exception ignored) {
            // payload hỏng thì vẫn trả tiêu đề
        }
        return new GroupAlertDto(a.getId(), a.getType().name(), a.getTitle(), a.isGroupWide(),
                a.getMessageId(), card, a.getCreatedAt());
    }

    private boolean canEdit(Long groupId, Long userId) {
        return groupMemberRepository.findByGroupIdAndUserId(groupId, userId)
                .filter(m -> m.getStatus() == GroupMemberStatus.ACTIVE)
                .map(m -> m.getRole() == GroupRole.OWNER || m.getRole() == GroupRole.ADMIN)
                .orElse(false);
    }

    private BigDecimal budget(Long groupId) {
        return groupSettingRepository.findByGroupId(groupId).map(GroupSetting::getMonthlyBudgetLimit).orElse(null);
    }

    private Group loadGroup(Long groupId) {
        return groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Không tìm thấy nhóm"));
    }

    static void validate(GroupAlertSettingDto r) {
        if (r.getOverdueDays() != null && (r.getOverdueDays() < 1 || r.getOverdueDays() > 90))
            throw new IllegalArgumentException("Số ngày quá hạn phải từ 1 đến 90");
        if (r.getPendingConfirmDays() != null && (r.getPendingConfirmDays() < 1 || r.getPendingConfirmDays() > 30))
            throw new IllegalArgumentException("Số ngày chờ xác nhận phải từ 1 đến 30");
        if (r.getAnomalyMultiplier() != null && (r.getAnomalyMultiplier().compareTo(new BigDecimal("1.5")) < 0
                || r.getAnomalyMultiplier().compareTo(new BigDecimal("20")) > 0))
            throw new IllegalArgumentException("Hệ số chi bất thường phải từ 1.5 đến 20");
        if (r.getAnomalyMinAmount() != null && r.getAnomalyMinAmount().signum() < 0)
            throw new IllegalArgumentException("Ngưỡng tiền tối thiểu không được âm");
        if (r.getFundLowThreshold() != null && r.getFundLowThreshold().signum() < 0)
            throw new IllegalArgumentException("Ngưỡng quỹ thấp không được âm");
    }
}
