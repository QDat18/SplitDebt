package com.splitdebt.api.entity;

import com.splitdebt.api.entity.enums.AlertType;
import jakarta.persistence.*;
import lombok.*;

/**
 * Trách nhiệm file: Nhật ký cảnh báo đã gửi, đồng thời là cơ chế chống gửi lặp.
 * Mỗi sự việc có một dedup_key duy nhất (vd "BUDGET:g:7:2026-12:L1"); đã có bản ghi thì không gửi lại,
 * kể cả khi tác vụ chạy nhiều lần hoặc chạy song song.
 */
@Entity
@Table(
        name = "group_alerts",
        uniqueConstraints = @UniqueConstraint(name = "uk_group_alerts_dedup", columnNames = "dedup_key"),
        indexes = @Index(name = "idx_group_alerts_group_created", columnList = "group_id, created_at")
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GroupAlert extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @Enumerated(EnumType.STRING)
    @Column(name = "alert_type", nullable = false, length = 40)
    private AlertType type;

    @Column(name = "dedup_key", nullable = false, length = 200)
    private String dedupKey;

    /** Danh sách id người nhận dạng JSON; "[]" nghĩa là cả nhóm. */
    @Column(name = "recipient_ids", nullable = false, columnDefinition = "TEXT")
    private String recipientIds;

    /** true nếu cảnh báo gửi cho cả nhóm (hiện trong lịch sử của mọi thành viên). */
    @Column(name = "group_wide", nullable = false)
    private boolean groupWide;

    /** Tin nhắn thẻ trong chat nhóm (null nếu cảnh báo chỉ gửi riêng). */
    @Column(name = "message_id")
    private Long messageId;

    @Column(name = "title", nullable = false, length = 255)
    private String title;

    /** Nội dung thẻ (BotCard) dạng JSON. */
    @Column(name = "payload", columnDefinition = "TEXT")
    private String payload;
}
