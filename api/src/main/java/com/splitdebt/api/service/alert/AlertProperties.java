package com.splitdebt.api.service.alert;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Cấu hình Trợ lý cảnh báo (app.alerts.*).
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.alerts")
public class AlertProperties {

    /** Tắt toàn bộ trợ lý cảnh báo (cả lịch hẹn, cron và sự kiện khoản chi). */
    private boolean enabled = true;

    /** Secret cho POST /api/internal/alerts/run. Để trống = endpoint luôn từ chối. */
    private String cronSecret = "";

    /** Cho phép OWNER chạy thử cảnh báo cho 1 nhóm (dùng khi demo). Mặc định tắt. */
    private boolean demoEnabled = false;

    /** Múi giờ dùng để tính "hôm nay", "tháng này", "Chủ nhật 20:00". */
    private String zone = "Asia/Ho_Chi_Minh";

    /** Lịch chạy hằng ngày (cron 6 trường của Spring). */
    private String dailyCron = "0 0 20 * * *";

    /** Bật chạy bù khi server khởi động nếu lần chạy gần nhất đã quá 24 giờ. */
    private boolean catchUpOnStartup = true;
}
