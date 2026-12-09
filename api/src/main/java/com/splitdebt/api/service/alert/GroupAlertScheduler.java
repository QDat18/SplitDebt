package com.splitdebt.api.service.alert;

import com.splitdebt.api.entity.AlertJobRun;
import com.splitdebt.api.repository.AlertJobRunRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Trách nhiệm file: Hẹn giờ cho trợ lý cảnh báo.
 *
 * - 20:00 mỗi ngày (giờ Việt Nam) quét mọi nhóm.
 * - Render Free ngủ khi không có request nên lịch có thể bị lỡ: khi server khởi động xong,
 *   nếu lượt chạy thành công gần nhất đã quá 24 giờ (hoặc chưa từng chạy) thì chạy bù ngay.
 * - GitHub Actions cron (.github/workflows/alerts-cron.yml) là lớp dự phòng thứ ba.
 * Chạy trùng không sao vì GroupAlertService chống lặp bằng dedup_key.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GroupAlertScheduler {

    private final GroupAlertService groupAlertService;
    private final AlertJobRunRepository alertJobRunRepository;
    private final AlertProperties properties;

    @Scheduled(cron = "${app.alerts.daily-cron:0 0 20 * * *}", zone = "${app.alerts.zone:Asia/Ho_Chi_Minh}")
    public void daily() {
        groupAlertService.runAll(GroupAlertService.TRIGGER_SCHEDULED);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void catchUpOnStartup() {
        if (!properties.isEnabled() || !properties.isCatchUpOnStartup()) return;
        try {
            if (needsCatchUp()) {
                log.info("Alert catch-up on startup");
                groupAlertService.runAll(GroupAlertService.TRIGGER_STARTUP);
            }
        } catch (RuntimeException ex) {
            log.warn("Alert catch-up failed: {}", ex.getMessage());
        }
    }

    boolean needsCatchUp() {
        Optional<AlertJobRun> last = alertJobRunRepository
                .findFirstByStatusAndTriggerSourceNotOrderByStartedAtDesc("OK", GroupAlertService.TRIGGER_PREVIEW);
        return last.isEmpty()
                || Duration.between(last.get().getStartedAt(), groupAlertService.now()).toHours() >= 24;
    }
}
