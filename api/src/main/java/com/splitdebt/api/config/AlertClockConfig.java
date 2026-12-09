package com.splitdebt.api.config;

import com.splitdebt.api.service.alert.AlertProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Trách nhiệm file: Đồng hồ dùng riêng cho Trợ lý cảnh báo.
 * Tách thành bean để test thay bằng đồng hồ cố định ("8 ngày sau", "Chủ nhật 20:00").
 * Đặt tên alertClock để không ảnh hưởng nơi khác.
 */
@Configuration
public class AlertClockConfig {

    @Bean(name = "alertClock")
    public Clock alertClock(AlertProperties properties) {
        return Clock.system(ZoneId.of(properties.getZone()));
    }
}
