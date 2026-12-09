package com.splitdebt.api.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * Tự động bổ sung cột mới trên PostgreSQL nếu bảng đã tồn tại từ phiên bản trước
 * và Hibernate ddl-auto không tự thêm được cột NOT NULL không có DEFAULT.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PostgresColumnPatcher implements ApplicationRunner {

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product != null && product.toLowerCase().contains("postgresql")) {
                jdbcTemplate.execute(
                        "ALTER TABLE IF EXISTS group_order_sessions "
                                + "ADD COLUMN IF NOT EXISTS deadline_warning_sent boolean NOT NULL DEFAULT false"
                );
                log.info("Verified group_order_sessions.deadline_warning_sent column on PostgreSQL");
            }
        } catch (Exception ex) {
            log.warn("PostgresColumnPatcher skipped: {}", ex.getMessage());
        }
    }
}

