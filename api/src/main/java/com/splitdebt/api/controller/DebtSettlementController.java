/**
 * Trách nhiệm file: Cung cấp các HTTP endpoint của Debt Settlement Controller, nhận request đã xác thực và chuyển xử lý xuống tầng nghiệp vụ.
 */

package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.dto.settlement.CreateSettlementRequest;
import com.splitdebt.api.dto.settlement.DebtSummaryDto;
import com.splitdebt.api.dto.settlement.MarkPaidRequest;
import com.splitdebt.api.dto.settlement.ConfirmSettlementRequest;
import com.splitdebt.api.dto.settlement.SettlementDto;
import com.splitdebt.api.dto.settlement.SmartSettlementDto;

import com.splitdebt.api.entity.GroupMessage;
import com.splitdebt.api.entity.Settlement;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.exception.GroupPermissionException;
import com.splitdebt.api.repository.GroupMessageRepository;
import com.splitdebt.api.repository.SettlementRepository;
import com.splitdebt.api.service.DebtCalculationService;
import com.splitdebt.api.service.GroupAccessService;
import com.splitdebt.api.service.GroupChatPushService;
import com.splitdebt.api.service.NotificationService;
import com.splitdebt.api.service.SettlementService;
import com.splitdebt.api.service.SmartSettlementService;

import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Tag(name = "4. Settlements & Debts", description = "Các API tính toán công nợ, quyết toán nợ thông minh (Smart Settlement)")
@RestController
@RequestMapping("/api/groups/{groupId}")
@RequiredArgsConstructor
public class DebtSettlementController {

    private final GroupAccessService groupAccessService;

    private final DebtCalculationService debtCalculationService;

    private final SmartSettlementService smartSettlementService;

    private final SettlementService settlementService;

    private final SettlementRepository settlementRepository;

    private final GroupMessageRepository groupMessageRepository;

    private final NotificationService notificationService;

    private final GroupChatPushService groupChatPushService;

    private final com.splitdebt.api.repository.UserRepository userRepository;

    private Long currentUserId() {
        String email = org.springframework.security.core.context.SecurityContextHolder
                .getContext().getAuthentication().getName();
        return userRepository.findByEmail(email).orElseThrow().getId();
    }

    @GetMapping("/debts")
    public ResponseEntity<ApiResponse<DebtSummaryDto>>
    getDebts(
            @PathVariable Long groupId
    ) {

        Long userId = currentUserId();

        groupAccessService.requireActiveMember(
                groupId,
                userId
        );

        var snapshot =
                debtCalculationService
                        .calculate(groupId);

        DebtSummaryDto result =
                debtCalculationService.summary(
                        groupId,
                        userId,
                        snapshot
                );

        return ResponseEntity.ok(
                ApiResponse.success(
                        result,
                        "Tải công nợ thành công"
                )
        );
    }

    @GetMapping("/smart-settlement")
    public ResponseEntity<ApiResponse<SmartSettlementDto>>
    smartSettlement(
            @PathVariable Long groupId
    ) {

        Long userId = currentUserId();

        groupAccessService.requireActiveMember(
                groupId,
                userId
        );

        var snapshot =
                debtCalculationService
                        .calculate(groupId);

        SmartSettlementDto result =
                smartSettlementService.optimize(
                        groupId,
                        snapshot.originalTransactionCount(),
                        snapshot.netBalances()
                );

        return ResponseEntity.ok(
                ApiResponse.success(
                        result,
                        result.suggestions().isEmpty()
                                ? "Nhóm đã cân bằng"
                                : "Xén nợ thành công"
                )
        );
    }

    @GetMapping("/settlements")
    public ResponseEntity<
            ApiResponse<List<SettlementDto>>
            > getSettlements(
            @PathVariable Long groupId
    ) {

        Long userId = currentUserId();

        return ResponseEntity.ok(
                ApiResponse.success(
                        settlementService.list(
                                groupId,
                                userId
                        ),
                        "Tải danh sách quyết toán thành công"
                )
        );
    }

    @PostMapping("/settlements")
    public ResponseEntity<ApiResponse<SettlementDto>>
    createSettlement(
            @PathVariable Long groupId,
            @RequestBody CreateSettlementRequest request
    ) {

        Long userId = currentUserId();

        return ResponseEntity.ok(
                ApiResponse.success(
                        settlementService.create(
                                groupId,
                                userId,
                                request
                        ),
                        "Tạo giao dịch quyết toán thành công"
                )
        );
    }

    @PostMapping("/settlements/{settlementId}/pay")
    public ResponseEntity<ApiResponse<SettlementDto>>
    markPaid(
            @PathVariable Long groupId,
            @PathVariable Long settlementId,
            @RequestBody MarkPaidRequest request
    ) {

        return ResponseEntity.ok(
                ApiResponse.success(
                        settlementService.markPaid(
                                groupId,
                                settlementId,
                                new MarkPaidRequest(currentUserId(), request.paymentMethod())
                        ),
                        "Đã ghi nhận thanh toán, chờ xác nhận"
                )
        );
    }

    @PostMapping("/settlements/{settlementId}/confirm")
    public ResponseEntity<ApiResponse<SettlementDto>>
    confirm(
            @PathVariable Long groupId,
            @PathVariable Long settlementId,
            @RequestBody ConfirmSettlementRequest request
    ) {

        return ResponseEntity.ok(
                ApiResponse.success(
                        settlementService.confirm(
                                groupId,
                                settlementId,
                                new ConfirmSettlementRequest(currentUserId())
                        ),
                        "Thanh toán đã hoàn tất"
                )
        );
    }

    @PostMapping("/settlements/{settlementId}/nudge")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, String>>> nudgeSettlement(
            @PathVariable Long groupId,
            @PathVariable Long settlementId,
            @RequestBody(required = false) Map<String, String> body
    ) {
        Long userId = currentUserId();
        groupAccessService.requireActiveMember(groupId, userId);

        Settlement settlement = settlementRepository.findWithRelationsById(settlementId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy giao dịch quyết toán"));
        if (!settlement.getGroup().getId().equals(groupId)) {
            throw new IllegalArgumentException("Giao dịch không thuộc nhóm này");
        }
        if (settlement.getStatus() != SettlementStatus.PENDING) {
            throw new IllegalArgumentException("Chỉ gửi nhắc nhở khi khoản quyết toán đang chờ thanh toán");
        }
        if (!settlement.getCreditor().getId().equals(userId)) {
            throw new GroupPermissionException("Chỉ chủ nợ của khoản này mới được gửi nhắc nhở");
        }

        String rawTone = body != null ? body.get("tone") : null;
        String tone = (rawTone != null && !rawTone.isBlank())
                ? rawTone.trim().toUpperCase(Locale.ROOT)
                : "POLITE";

        NumberFormat nf = NumberFormat.getNumberInstance(Locale.US);
        nf.setMaximumFractionDigits(0);
        String amountText = nf.format(settlement.getAmount().setScale(0, RoundingMode.HALF_UP)) + " đ";
        String debtorName = settlement.getDebtor().getFullName();
        String creditorName = settlement.getCreditor().getFullName();

        String message = switch (tone) {
            case "FUNNY" -> "🤖 [SplitDebt] Ting ting! Vũ trụ gửi tín hiệu nhắc "
                    + debtorName + " chốt đơn " + amountText + " cho " + creditorName
                    + " để giữ vững phong độ thanh toán siêu tốc nhé 😄";
            case "URGENT" -> "🤖 [SplitDebt] Chốt sổ gấp: Khoản " + amountText + " gửi "
                    + creditorName + " đang chờ " + debtorName
                    + " hoàn tất. Mở VietQR xử lý trong 10 giây nhé!";
            default -> "🤖 [SplitDebt] Nhắc nhẹ thân thiện: " + debtorName
                    + " có khoản " + amountText + " cần chuyển cho " + creditorName
                    + ". Vào mục Quyết toán để quét VietQR nha!";
        };

        User sender = userRepository.findById(userId).orElseThrow();
        GroupMessage botMessage = groupMessageRepository.save(GroupMessage.builder()
                .group(settlement.getGroup())
                .sender(sender)
                .content(message)
                .clientMessageId(UUID.randomUUID().toString())
                .build());
        groupChatPushService.notifyNewMessage(botMessage);

        notificationService.createAndPush(
                settlement.getDebtor(),
                "SplitDebt nhắc nhẹ công nợ",
                message,
                "SETTLEMENT_NUDGE",
                Map.of(
                        "groupId", String.valueOf(groupId),
                        "settlementId", String.valueOf(settlementId),
                        "tone", tone
                )
        );

        return ResponseEntity.ok(ApiResponse.success(
                Map.of("message", message, "tone", tone),
                "Đã gửi nhắc nhở vào Chat nhóm"
        ));
    }
}
