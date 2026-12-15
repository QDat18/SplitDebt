package com.splitdebt.api.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.List;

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

    /**
     * Các cột thêm vào bảng đã có dữ liệu, kèm DEFAULT để Postgres chấp nhận NOT NULL.
     * Câu lệnh idempotent (ADD COLUMN IF NOT EXISTS) nên chạy mỗi lần khởi động đều an toàn.
     */
    static final List<String> PATCHES = List.of(
            "ALTER TABLE IF EXISTS group_order_sessions "
                    + "ADD COLUMN IF NOT EXISTS deadline_warning_sent boolean NOT NULL DEFAULT false",
            // Đặt đơn nhóm: thiếu 2 cột này làm mọi câu SQL trên group_order_sessions lỗi
            // ("column discount_split_mode ... does not exist") → không mở được phiên, /dat lỗi.
            "ALTER TABLE IF EXISTS group_order_sessions "
                    + "ADD COLUMN IF NOT EXISTS discount_split_mode varchar(20) NOT NULL DEFAULT 'PROPORTIONAL'",
            "ALTER TABLE IF EXISTS group_order_sessions "
                    + "ADD COLUMN IF NOT EXISTS paid_from_fund boolean NOT NULL DEFAULT false",
            // Cập nhật CHECK constraint cho status (thêm LOCKED) vì Hibernate ddl-auto không sửa constraint cũ.
            "ALTER TABLE IF EXISTS group_order_sessions "
                    + "DROP CONSTRAINT IF EXISTS group_order_sessions_status_check, "
                    + "ADD CONSTRAINT group_order_sessions_status_check "
                    + "CHECK (status IN ('OPEN', 'LOCKED', 'CONVERTED', 'CANCELLED'))",
            // Bảng password_reset_tokens trên DB cũ có cột token_hash NOT NULL không có DEFAULT
            // trong khi entity PasswordResetToken dùng cột otp_hash -> bỏ NOT NULL để INSERT không bị 409.
            "ALTER TABLE IF EXISTS password_reset_tokens ALTER COLUMN token_hash DROP NOT NULL",
            "ALTER TABLE IF EXISTS password_reset_tokens ADD COLUMN IF NOT EXISTS otp_hash varchar(255)",
            "ALTER TABLE IF EXISTS password_reset_tokens ADD COLUMN IF NOT EXISTS used boolean NOT NULL DEFAULT false"
    );

    @Override
    public void run(ApplicationArguments args) {
        String product;
        try (Connection conn = dataSource.getConnection()) {
            product = conn.getMetaData().getDatabaseProductName();
        } catch (Exception ex) {
            log.warn("PostgresColumnPatcher skipped: {}", ex.getMessage());
            return;
        }
        if (product == null || !product.toLowerCase().contains("postgresql")) {
            return;
        }
        int ok = 0;
        for (String sql : PATCHES) {
            try {
                jdbcTemplate.execute(sql);
                ok++;
            } catch (Exception ex) {
                // Một câu lỗi không được chặn các câu còn lại.
                log.warn("PostgresColumnPatcher failed [{}]: {}", sql, ex.getMessage());
            }
        }
        log.info("Verified PostgreSQL schema patches ({}/{} patches ok): "
                + "group_order_sessions & password_reset_tokens", ok, PATCHES.size());
    }
}
