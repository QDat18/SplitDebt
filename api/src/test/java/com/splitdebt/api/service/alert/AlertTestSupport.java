package com.splitdebt.api.service.alert;

import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.GroupFundTransactionType;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.repository.*;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Trách nhiệm file: Hàm dựng dữ liệu cho test trợ lý cảnh báo (khoản chi, thanh toán, quỹ, ngân sách)
 * và hàm đặt giờ giả cho alertClock.
 */
public final class AlertTestSupport {

    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private AlertTestSupport() {}

    /** Đặt "bây giờ" cho Clock giả (bean alertClock được thay bằng @MockBean). */
    public static void setNow(Clock mockClock, LocalDateTime now) {
        Mockito.when(mockClock.getZone()).thenReturn(ZONE);
        Mockito.when(mockClock.instant()).thenReturn(now.atZone(ZONE).toInstant());
    }

    public static LocalDateTime realNow() {
        return LocalDateTime.now(ZONE);
    }

    public static Expense expense(ExpenseRepository repo, Group g, User payer, long amount, LocalDate date) {
        return repo.save(Expense.builder()
                .group(g)
                .payer(payer)
                .title("Chi " + amount)
                .totalAmount(BigDecimal.valueOf(amount))
                .expenseDate(date)
                .shareToken(UUID.randomUUID().toString())
                .build());
    }

    public static Settlement settlement(SettlementRepository repo, Group g, User debtor, User creditor,
                                        long amount, SettlementStatus status,
                                        LocalDateTime requestedAt, LocalDateTime paidAt) {
        return repo.save(Settlement.builder()
                .group(g)
                .debtor(debtor)
                .creditor(creditor)
                .amount(BigDecimal.valueOf(amount))
                .status(status)
                .requestedAt(requestedAt)
                .paidAt(paidAt)
                .build());
    }

    public static GroupFundTransaction fund(GroupFundTransactionRepository repo, Group g, User u,
                                            GroupFundTransactionType type, long amount) {
        return repo.save(GroupFundTransaction.builder()
                .group(g)
                .user(u)
                .createdBy(u)
                .type(type)
                .amount(BigDecimal.valueOf(amount))
                .note("test")
                .build());
    }

    public static void budget(GroupSettingRepository repo, Group g, long limit) {
        GroupSetting s = repo.findByGroupId(g.getId()).orElseGet(() -> GroupSetting.builder().group(g).build());
        s.setMonthlyBudgetLimit(BigDecimal.valueOf(limit));
        repo.save(s);
    }
}
