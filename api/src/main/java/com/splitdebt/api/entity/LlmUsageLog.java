package com.splitdebt.api.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "llm_usage_logs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LlmUsageLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_id")
    private Long groupId;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "feature", nullable = false, length = 20)
    private String feature; // BOT | RECEIPT

    @Column(name = "model", nullable = false, length = 80)
    private String model;

    @Column(name = "input_tokens", nullable = false)
    @Builder.Default
    private int inputTokens = 0;

    @Column(name = "output_tokens", nullable = false)
    @Builder.Default
    private int outputTokens = 0;

    @Column(name = "latency_ms", nullable = false)
    @Builder.Default
    private long latencyMs = 0L;

    @Column(name = "status", nullable = false, length = 30)
    private String status; // OK | INVALID | TIMEOUT | ERROR | RATE_LIMITED | GUARDRAIL_BLOCKED

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}

