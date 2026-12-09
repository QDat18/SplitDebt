package com.splitdebt.api.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Trách nhiệm file: Ghi lại mỗi lần chạy quét cảnh báo, để biết lần chạy gần nhất
 * (phục vụ chạy bù khi server Render vừa thức dậy) và để thống kê trong báo cáo.
 */
@Entity
@Table(name = "alert_job_runs", indexes = @Index(name = "idx_alert_job_runs_started", columnList = "started_at"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AlertJobRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** SCHEDULED, STARTUP_CATCH_UP, CRON_ENDPOINT, PREVIEW */
    @Column(name = "trigger_source", nullable = false, length = 30)
    private String triggerSource;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "groups_scanned", nullable = false)
    private int groupsScanned;

    @Column(name = "alerts_sent", nullable = false)
    private int alertsSent;

    /** RUNNING, OK, FAILED */
    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "error_message", length = 500)
    private String errorMessage;
}
