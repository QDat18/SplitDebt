package com.splitdebt.api.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

/**
 * Kiểm thử vá cột thiếu trên PostgreSQL (lỗi "column discount_split_mode ... does not exist"
 * làm không mở được phiên đặt đơn và lệnh /dat lỗi).
 */
class PostgresColumnPatcherTest {

    private static DataSource dataSource(String product) throws Exception {
        DataSource ds = mock(DataSource.class);
        Connection conn = mock(Connection.class);
        DatabaseMetaData meta = mock(DatabaseMetaData.class);
        when(ds.getConnection()).thenReturn(conn);
        when(conn.getMetaData()).thenReturn(meta);
        when(meta.getDatabaseProductName()).thenReturn(product);
        return ds;
    }

    @Test
    @DisplayName("[FIX-01] PostgreSQL: thêm đủ discount_split_mode, paid_from_fund, deadline_warning_sent có DEFAULT")
    void patchesAllOrderColumnsOnPostgres() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        new PostgresColumnPatcher(dataSource("PostgreSQL"), jdbc).run(null);

        verify(jdbc).execute(contains("ADD COLUMN IF NOT EXISTS discount_split_mode varchar(20) NOT NULL DEFAULT 'PROPORTIONAL'"));
        verify(jdbc).execute(contains("ADD COLUMN IF NOT EXISTS paid_from_fund boolean NOT NULL DEFAULT false"));
        verify(jdbc).execute(contains("ADD COLUMN IF NOT EXISTS deadline_warning_sent boolean NOT NULL DEFAULT false"));
        verify(jdbc).execute(contains("group_order_sessions_status_check"));
        assertTrue(PostgresColumnPatcher.PATCHES.stream()
                        .allMatch(sql -> sql.contains("IF NOT EXISTS") || sql.contains("IF EXISTS")),
                "Mọi câu vá phải chạy lại được nhiều lần");
    }

    @Test
    @DisplayName("[FIX-02] Một câu ALTER lỗi không chặn các câu còn lại")
    void oneFailureDoesNotStopOthers() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doThrow(new DataAccessResourceFailureException("boom"))
                .when(jdbc).execute(contains("deadline_warning_sent"));
        new PostgresColumnPatcher(dataSource("PostgreSQL"), jdbc).run(null);
        verify(jdbc, times(PostgresColumnPatcher.PATCHES.size())).execute(anyString());
    }

    @Test
    @DisplayName("[FIX-03] H2 (môi trường test) → không chạy câu ALTER nào")
    void skipsOnH2() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        new PostgresColumnPatcher(dataSource("H2"), jdbc).run(null);
        verify(jdbc, never()).execute(anyString());
    }
}
