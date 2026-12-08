package com.splitdebt.api.entity;

import com.splitdebt.api.entity.enums.BotActionStatus;
import com.splitdebt.api.entity.enums.BotActionType;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Trách nhiệm file: Lưu hành động do bot đề xuất, chờ người yêu cầu xác nhận.
 * Đồng thời là nhật ký "bản ghi nào do bot tạo, từ tin nhắn nào" (resultRefType/resultRefId + messageId),
 * dùng để hoàn tác và tra cứu.
 */
@Entity
@Table(
        name = "bot_pending_actions",
        indexes = {
                @Index(name = "idx_bot_actions_group_status", columnList = "group_id, status"),
                @Index(name = "idx_bot_actions_message", columnList = "message_id")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BotPendingAction extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requester_id", nullable = false)
    private User requester;

    /** Tin nhắn lệnh gốc của người dùng (vd "/chi 240k lẩu"). */
    @Column(name = "source_message_id")
    private Long sourceMessageId;

    /** Tin nhắn thẻ (BOT_CARD) chứa nút Xác nhận/Hủy của hành động này. */
    @Column(name = "message_id")
    private Long messageId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action_type", nullable = false, length = 40)
    private BotActionType actionType;

    /** Dữ liệu cần để thực hiện hành động, dạng JSON. */
    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private BotActionStatus status;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    /** Loại bản ghi được tạo ra khi xác nhận: EXPENSE, FUND_TRANSACTION. */
    @Column(name = "result_ref_type", length = 40)
    private String resultRefType;

    @Column(name = "result_ref_id")
    private Long resultRefId;

    @Column(name = "error_message", length = 500)
    private String errorMessage;
}
