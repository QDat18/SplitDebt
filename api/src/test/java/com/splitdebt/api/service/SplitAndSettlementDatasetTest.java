package com.splitdebt.api.service;

import com.splitdebt.api.dto.settlement.DebtEdgeDto;
import com.splitdebt.api.dto.settlement.NetBalanceDto;
import com.splitdebt.api.dto.settlement.SmartSettlementDto;
import com.splitdebt.api.util.MoneySplitCalculator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kiểm thử có đối chiếu số liệu (bảng "Kiểm thử số liệu" trong docs/testing/BAO_CAO_KIEM_THU.md).
 * Mỗi test dùng một bộ dữ liệu cụ thể của dự án, kết quả mong đợi được tính tay trước rồi so với kết quả của code.
 */
class SplitAndSettlementDatasetTest {

    private static BigDecimal vnd(long v) {
        return BigDecimal.valueOf(v);
    }

    private static BigDecimal sum(List<BigDecimal> list) {
        return list.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    @DisplayName("[NUM-01] Chia đều 100.000đ cho 3 người → 33.334 / 33.333 / 33.333, tổng đúng 100.000đ")
    void equalSplitWithRemainder() {
        List<BigDecimal> r = MoneySplitCalculator.calculateEqualSplit(vnd(100_000), 3, 0);
        assertEquals(List.of(vnd(33_334), vnd(33_333), vnd(33_333)), r);
        assertEquals(0, vnd(100_000).compareTo(sum(r)));
    }

    @Test
    @DisplayName("[NUM-02] Chia phần trăm 1.000.000đ theo 50/30/20 → 500.000 / 300.000 / 200.000")
    void percentSplit() {
        List<BigDecimal> r = MoneySplitCalculator.calculatePercentSplit(vnd(1_000_000),
                List.of(vnd(50), vnd(30), vnd(20)), 0);
        assertEquals(List.of(vnd(500_000), vnd(300_000), vnd(200_000)), r);
    }

    @Test
    @DisplayName("[NUM-03] Chia phần trăm 100.000đ theo 33,33/33,33/33,34 → tổng vẫn đúng 100.000đ")
    void percentSplitWithRounding() {
        List<BigDecimal> r = MoneySplitCalculator.calculatePercentSplit(vnd(100_000),
                List.of(new BigDecimal("33.33"), new BigDecimal("33.33"), new BigDecimal("33.34")), 0);
        assertEquals(0, vnd(100_000).compareTo(sum(r)));
        assertEquals(List.of(vnd(33_330), vnd(33_330), vnd(33_340)), r);
    }

    @Test
    @DisplayName("[NUM-04] Chia phần trăm có tổng 90% → báo lỗi")
    void percentSplitNotHundred() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> MoneySplitCalculator.calculatePercentSplit(vnd(300_000), List.of(vnd(40), vnd(30), vnd(20)), 0));
        assertTrue(ex.getMessage().contains("100%"));
    }

    @Test
    @DisplayName("[NUM-05] Chia theo trọng số 2:1:1 với 400.000đ → 200.000 / 100.000 / 100.000")
    void weightSplit() {
        List<BigDecimal> r = MoneySplitCalculator.calculateWeightSplit(vnd(400_000),
                List.of(vnd(2), vnd(1), vnd(1)), 0);
        assertEquals(List.of(vnd(200_000), vnd(100_000), vnd(100_000)), r);
    }

    @Test
    @DisplayName("[NUM-06] Chia theo trọng số 1:1:1 với 100.000đ → tổng vẫn đúng 100.000đ")
    void weightSplitWithRemainder() {
        List<BigDecimal> r = MoneySplitCalculator.calculateWeightSplit(vnd(100_000),
                List.of(vnd(1), vnd(1), vnd(1)), 0);
        assertEquals(0, vnd(100_000).compareTo(sum(r)));
    }

    @Test
    @DisplayName("[NUM-07] Chia theo số tiền 100k + 100k + 50k cho khoản 300k → báo lỗi không khớp")
    void amountSplitMismatch() {
        assertThrows(IllegalArgumentException.class, () -> MoneySplitCalculator.validateAmountSplit(
                vnd(300_000), List.of(vnd(100_000), vnd(100_000), vnd(50_000)), 0));
        assertDoesNotThrow(() -> MoneySplitCalculator.validateAmountSplit(
                vnd(300_000), List.of(vnd(100_000), vnd(150_000), vnd(50_000)), 0));
    }

    /**
     * Nhóm 4 người sau một chuyến đi:
     *   An  : -300.000 (đang nợ)
     *   Bình: -100.000 (đang nợ)
     *   Chi : +250.000 (được nhận)
     *   Dũng: +150.000 (được nhận)
     * Nếu ai nợ ai trả riêng từng khoản có thể tới 6 giao dịch (n(n-1)/2 với n = 4).
     * Thuật toán ghép người nợ nhiều nhất với người được nhận nhiều nhất:
     *   An → Chi 250.000;  An → Dũng 50.000;  Bình → Dũng 100.000  ⇒ 3 giao dịch (= n - 1).
     */
    @Test
    @DisplayName("[NUM-08] Smart Settlement nhóm 4 người: 6 → 3 giao dịch, tổng tiền được bảo toàn")
    void smartSettlementFourPeople() {
        SmartSettlementDto result = new SmartSettlementService().optimize(1L, 6, List.of(
                new NetBalanceDto(1L, "An", vnd(-300_000)),
                new NetBalanceDto(2L, "Bình", vnd(-100_000)),
                new NetBalanceDto(3L, "Chi", vnd(250_000)),
                new NetBalanceDto(4L, "Dũng", vnd(150_000))));

        List<DebtEdgeDto> s = result.suggestions();
        assertEquals(3, s.size());
        assertEquals(3, result.afterTransactionCount());
        assertTrue(s.size() <= 4 - 1);

        assertEquals(0, vnd(400_000).compareTo(s.stream().map(DebtEdgeDto::amount).reduce(BigDecimal.ZERO, BigDecimal::add)));
        assertEquals(0, vnd(250_000).compareTo(paid(s, 1L, 3L)));
        assertEquals(0, vnd(50_000).compareTo(paid(s, 1L, 4L)));
        assertEquals(0, vnd(100_000).compareTo(paid(s, 2L, 4L)));
    }

    @Test
    @DisplayName("[NUM-09] Smart Settlement: mỗi người trả/nhận đúng bằng số dư ròng của mình")
    void smartSettlementConservesEachBalance() {
        List<NetBalanceDto> balances = List.of(
                new NetBalanceDto(1L, "A", vnd(-120_000)),
                new NetBalanceDto(2L, "B", vnd(-80_000)),
                new NetBalanceDto(3L, "C", vnd(-50_000)),
                new NetBalanceDto(4L, "D", vnd(170_000)),
                new NetBalanceDto(5L, "E", vnd(80_000)));
        List<DebtEdgeDto> s = new SmartSettlementService().optimize(1L, 10, balances).suggestions();
        assertTrue(s.size() <= balances.size() - 1);
        for (NetBalanceDto b : balances) {
            BigDecimal out = s.stream().filter(e -> e.debtorId().equals(b.userId())).map(DebtEdgeDto::amount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal in = s.stream().filter(e -> e.creditorId().equals(b.userId())).map(DebtEdgeDto::amount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertEquals(0, b.netBalance().compareTo(in.subtract(out)), "Sai số dư của " + b.fullName());
        }
    }

    private static BigDecimal paid(List<DebtEdgeDto> s, Long from, Long to) {
        return s.stream().filter(e -> e.debtorId().equals(from) && e.creditorId().equals(to))
                .map(DebtEdgeDto::amount).findFirst().orElse(BigDecimal.ZERO);
    }
}
