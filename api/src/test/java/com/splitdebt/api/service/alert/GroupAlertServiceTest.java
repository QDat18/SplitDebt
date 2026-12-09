package com.splitdebt.api.service.alert;

import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.request.UserSettingRequest;
import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.AlertType;
import com.splitdebt.api.entity.enums.GroupFundTransactionType;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.repository.*;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.service.ConsentService;
import com.splitdebt.api.service.FcmPushService;
import com.splitdebt.api.service.SettingService;
import com.splitdebt.api.service.llm.LlmClient;
import com.splitdebt.api.service.llm.LlmProperties;
import com.splitdebt.api.testing.TestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static com.splitdebt.api.service.alert.AlertTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Kiểm thử "Trợ lý cảnh báo tự động" (bảng AL trong docs/testing/BAO_CAO_KIEM_THU.md).
 *
 * Vì sao lớp này KHÔNG có @Transactional: GroupAlertService ghi cảnh báo trong transaction riêng
 * (REQUIRES_NEW) để chống gửi trùng bằng ràng buộc UNIQUE. Nếu test bọc mọi thứ trong một transaction
 * thì transaction riêng của service không nhìn thấy dữ liệu test chưa commit. Mỗi test tự tạo người dùng
 * và nhóm mới (email ngẫu nhiên) nên không ảnh hưởng nhau.
 *
 * Giờ hệ thống được thay bằng Clock giả (bean "alertClock") để thử các mốc 7 ngày, Chủ nhật 20:00…
 */
@SpringBootTest
@ActiveProfiles("test")
class GroupAlertServiceTest {

    /** Thứ Tư 09/12/2026 21:00 giờ Việt Nam. */
    static final LocalDateTime WED = LocalDateTime.of(2026, 12, 9, 21, 0);
    /** Chủ nhật 06/12/2026 20:30. */
    static final LocalDateTime SUNDAY_EVENING = LocalDateTime.of(2026, 12, 6, 20, 30);

    @Autowired private GroupAlertService alertService;
    @Autowired private GroupAlertScheduler scheduler;
    @Autowired private AlertProperties alertProperties;
    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMemberRepository groupMembers;
    @Autowired private ExpenseRepository expenses;
    @Autowired private SettlementRepository settlements;
    @Autowired private GroupFundTransactionRepository funds;
    @Autowired private GroupSettingRepository groupSettings;
    @Autowired private GroupAlertRepository alerts;
    @Autowired private GroupAlertSettingRepository alertSettings;
    @Autowired private AlertJobRunRepository jobRuns;
    @Autowired private NotificationRepository notifications;
    @Autowired private SettingService settingService;
    @Autowired private ConsentService consentService;
    @Autowired private LegalProperties legalProperties;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtils jwtUtils;

    @MockBean private FcmPushService fcmPushService;
    @MockBean(name = "alertClock") private Clock alertClock;

    private TestFixtures fx;
    private User an, binh;
    private Group group;

    @BeforeEach
    void setUp() {
        setNow(alertClock, realNow());
        fx = new TestFixtures(users, groups, groupMembers, consentService, legalProperties, passwordEncoder, jwtUtils);
        an = fx.user("An");
        binh = fx.user("Bình");
        group = fx.group("Nhóm cảnh báo", an);
        fx.add(group, binh, GroupRole.MEMBER);
    }

    private List<AlertCandidate> candidates(AlertType type) {
        return alertService.evaluateGroup(group.getId()).candidates().stream()
                .filter(c -> c.type() == type)
                .toList();
    }

    private long alertCount() {
        return alerts.countByGroupId(group.getId());
    }

    // ---------------- R1 – Nợ quá hạn ----------------

    @Test
    @DisplayName("[AL-01] R1: khoản PENDING yêu cầu 8 ngày trước → 1 cảnh báo riêng, push cho người nợ")
    void overdueEightDays() {
        setNow(alertClock, WED);
        settlement(settlements, group, binh, an, 150_000, SettlementStatus.PENDING, WED.minusDays(8), null);

        List<AlertCandidate> list = candidates(AlertType.OVERDUE_DEBT);
        assertEquals(1, list.size());
        AlertCandidate c = list.get(0);
        assertEquals(List.of(binh.getId()), c.recipientIds());
        assertFalse(c.groupWide());
        assertFalse(c.postToGroupChat(), "Nhắc nợ là riêng tư, không đăng vào chat nhóm");

        assertTrue(alertService.deliver(group.getId(), c).isPresent());
        verify(fcmPushService, times(1)).sendToUserTopic(eq(binh.getId()), anyString(), anyString(), anyMap());
        verify(fcmPushService, never()).sendToUserTopic(eq(an.getId()), anyString(), anyString(), anyMap());
    }

    @Test
    @DisplayName("[AL-02] R1: khoản PENDING mới 6 ngày → không cảnh báo")
    void overdueSixDaysNoAlert() {
        setNow(alertClock, WED);
        settlement(settlements, group, binh, an, 150_000, SettlementStatus.PENDING, WED.minusDays(6), null);
        assertTrue(candidates(AlertType.OVERDUE_DEBT).isEmpty());
    }

    @Test
    @DisplayName("[AL-03] R1: người nợ tắt 'Nhắc nợ' → vẫn ghi group_alerts và thông báo trong app, KHÔNG push")
    void overdueRespectsDebtReminderSwitch() {
        setNow(alertClock, WED);
        settingService.updateUserSetting(binh.getId(), UserSettingRequest.builder().notifyOnDebtReminder(false).build());
        settlement(settlements, group, binh, an, 150_000, SettlementStatus.PENDING, WED.minusDays(8), null);

        AlertCandidate c = candidates(AlertType.OVERDUE_DEBT).get(0);
        assertTrue(alertService.deliver(group.getId(), c).isPresent());
        assertEquals(1, alertCount());
        assertTrue(notifications.findByUserIdOrderByCreatedAtDesc(binh.getId()).stream()
                .anyMatch(n -> "GROUP_ALERT_OVERDUE_DEBT".equals(n.getType())));
        verify(fcmPushService, never()).sendToUserTopic(eq(binh.getId()), anyString(), anyString(), anyMap());
    }

    // ---------------- R2 – Chờ xác nhận ----------------

    @Test
    @DisplayName("[AL-04] R2: khoản PAID 4 ngày chưa xác nhận → 1 cảnh báo gửi người nhận tiền")
    void pendingConfirmation() {
        setNow(alertClock, WED);
        settlement(settlements, group, binh, an, 200_000, SettlementStatus.PAID, WED.minusDays(5), WED.minusDays(4));

        List<AlertCandidate> list = candidates(AlertType.PENDING_CONFIRMATION);
        assertEquals(1, list.size());
        assertEquals(List.of(an.getId()), list.get(0).recipientIds());
        assertFalse(list.get(0).postToGroupChat());
    }

    // ---------------- R3 – Ngân sách ----------------

    @Test
    @DisplayName("[AL-05] R3: ngân sách 3.000.000đ, đã chi 2.500.000đ (83%) → cảnh báo mức 1")
    void budgetLevel1() {
        setNow(alertClock, WED);
        budget(groupSettings, group, 3_000_000);
        expense(expenses, group, an, 1_500_000, LocalDate.of(2026, 12, 2));
        expense(expenses, group, binh, 1_000_000, LocalDate.of(2026, 12, 8));

        List<AlertCandidate> list = candidates(AlertType.BUDGET);
        assertEquals(1, list.size());
        assertTrue(list.get(0).dedupKey().endsWith(":2026-12:L1"));
        assertEquals(AlertCards.WARN, list.get(0).card().kind());
        assertTrue(list.get(0).card().lines().get(0).contains("83%"));
    }

    @Test
    @DisplayName("[AL-06] R3: đã báo mức 1, chi lên 3.100.000đ (103%) → thêm mức 2, không báo lại mức 1")
    void budgetLevel2AfterLevel1() {
        setNow(alertClock, WED);
        budget(groupSettings, group, 3_000_000);
        expense(expenses, group, an, 2_500_000, LocalDate.of(2026, 12, 2));
        alertService.deliver(group.getId(), candidates(AlertType.BUDGET).get(0));

        expense(expenses, group, binh, 600_000, LocalDate.of(2026, 12, 9));
        List<AlertCandidate> list = candidates(AlertType.BUDGET);
        assertEquals(1, list.size());
        assertTrue(list.get(0).dedupKey().endsWith(":L2"));
        assertEquals(AlertCards.DANGER, list.get(0).card().kind());
        assertTrue(alertService.deliver(group.getId(), list.get(0)).isPresent());

        assertTrue(candidates(AlertType.BUDGET).stream().allMatch(c -> alerts.existsByDedupKey(c.dedupKey())),
                "Lần quét sau không còn cảnh báo ngân sách mới");
        assertEquals(2, alertCount());
    }

    @Test
    @DisplayName("[AL-07] R3: nhóm không đặt ngân sách → không cảnh báo")
    void budgetNotSet() {
        setNow(alertClock, WED);
        expense(expenses, group, an, 9_000_000, LocalDate.of(2026, 12, 2));
        assertTrue(candidates(AlertType.BUDGET).isEmpty());
    }

    // ---------------- R4 – Chi bất thường ----------------

    private void history(int count, long amount) {
        LocalDate today = realNow().toLocalDate();
        for (int i = 1; i <= count; i++) {
            expense(expenses, group, i % 2 == 0 ? an : binh, amount, today.minusDays(i));
        }
    }

    @Test
    @DisplayName("[AL-08] R4: trung bình 30 ngày 200.000đ (8 khoản), khoản mới 900.000đ → cảnh báo")
    void anomalyDetected() {
        history(8, 200_000);
        Expense big = expense(expenses, group, binh, 900_000, realNow().toLocalDate());

        List<AlertCandidate> list = candidates(AlertType.ANOMALOUS_EXPENSE);
        assertEquals(1, list.size());
        assertEquals("ANOMALY:e:" + big.getId(), list.get(0).dedupKey());
        assertTrue(list.get(0).recipientIds().containsAll(List.of(binh.getId(), an.getId())),
                "Gửi người trả và trưởng nhóm");
        assertTrue(list.get(0).postToGroupChat());
    }

    @Test
    @DisplayName("[AL-09] R4: trung bình 200.000đ, khoản mới 550.000đ (< 3 lần) → không cảnh báo")
    void anomalyBelowMultiplier() {
        history(8, 200_000);
        expense(expenses, group, binh, 550_000, realNow().toLocalDate());
        assertTrue(candidates(AlertType.ANOMALOUS_EXPENSE).isEmpty());
    }

    @Test
    @DisplayName("[AL-10] R4: nhóm mới chỉ có 2 khoản chi → chưa đủ lịch sử, không cảnh báo")
    void anomalyNotEnoughHistory() {
        history(2, 200_000);
        expense(expenses, group, binh, 900_000, realNow().toLocalDate());
        assertTrue(candidates(AlertType.ANOMALOUS_EXPENSE).isEmpty());
    }

    // ---------------- R5 – Quỹ sắp cạn ----------------

    @Test
    @DisplayName("[AL-11] R5: quỹ 80.000đ, ngưỡng 100.000đ → cảnh báo")
    void fundLow() {
        fund(funds, group, an, GroupFundTransactionType.CONTRIBUTION, 80_000);
        List<AlertCandidate> list = candidates(AlertType.FUND_LOW);
        assertEquals(1, list.size());
        assertTrue(list.get(0).card().lines().get(0).contains("80,000"));
    }

    @Test
    @DisplayName("[AL-12] R5: đã báo, hôm sau quỹ vẫn 80.000đ → không báo lại")
    void fundLowNotRepeated() {
        fund(funds, group, an, GroupFundTransactionType.CONTRIBUTION, 80_000);
        assertTrue(alertService.deliver(group.getId(), candidates(AlertType.FUND_LOW).get(0)).isPresent());

        setNow(alertClock, realNow().plusDays(1));
        List<AlertCandidate> again = candidates(AlertType.FUND_LOW);
        assertEquals(1, again.size());
        assertTrue(alertService.deliver(group.getId(), again.get(0)).isEmpty(), "Cùng khóa chống lặp");
        assertEquals(1, alertCount());
    }

    @Test
    @DisplayName("[AL-13] R5: quỹ được góp lên 300.000đ rồi tụt xuống 50.000đ → báo lại")
    void fundLowAgainAfterRefill() {
        fund(funds, group, an, GroupFundTransactionType.CONTRIBUTION, 80_000);
        alertService.deliver(group.getId(), candidates(AlertType.FUND_LOW).get(0));

        fund(funds, group, binh, GroupFundTransactionType.CONTRIBUTION, 220_000);
        assertTrue(candidates(AlertType.FUND_LOW).isEmpty(), "Quỹ 300.000đ ≥ ngưỡng");

        fund(funds, group, an, GroupFundTransactionType.EXPENSE_PAYOUT, 250_000);
        List<AlertCandidate> list = candidates(AlertType.FUND_LOW);
        assertEquals(1, list.size());
        assertTrue(alertService.deliver(group.getId(), list.get(0)).isPresent());
        assertEquals(2, alertCount());
    }

    // ---------------- R6 – Tổng kết tuần ----------------

    @Test
    @DisplayName("[AL-14] R6: Chủ nhật 20:30, tuần có 5 khoản chi → 1 thẻ tổng kết, số liệu đúng")
    void weeklySummary() {
        setNow(alertClock, SUNDAY_EVENING);
        LocalDate mon = LocalDate.of(2026, 11, 30);
        expense(expenses, group, an, 100_000, mon);
        expense(expenses, group, an, 200_000, mon.plusDays(2));
        expense(expenses, group, an, 300_000, mon.plusDays(4));
        expense(expenses, group, binh, 400_000, mon.plusDays(5));
        expense(expenses, group, binh, 500_000, mon.plusDays(6));
        expense(expenses, group, binh, 1_000_000, mon.minusDays(3)); // tuần trước

        List<AlertCandidate> list = candidates(AlertType.WEEKLY_SUMMARY);
        assertEquals(1, list.size());
        AlertCandidate c = list.get(0);
        assertEquals("WEEKLY:g:" + group.getId() + ":2026-12-06", c.dedupKey());
        assertEquals("Tổng kết tuần 30/11 – 06/12", c.card().title());
        String text = String.join("\n", c.card().lines());
        assertTrue(text.contains("1,500,000 đ (5 khoản)"), text);
        assertTrue(text.contains("↑ 50%"), text);
        assertTrue(text.contains("An (3 khoản)"), text);
        assertTrue(c.postToGroupChat());

        setNow(alertClock, SUNDAY_EVENING.withHour(19));
        assertTrue(candidates(AlertType.WEEKLY_SUMMARY).isEmpty(), "Trước 20:00 Chủ nhật chưa gửi");
        setNow(alertClock, SUNDAY_EVENING.plusDays(1).withHour(9));
        assertEquals("WEEKLY:g:" + group.getId() + ":2026-12-06",
                candidates(AlertType.WEEKLY_SUMMARY).get(0).dedupKey(), "Thứ Hai chạy bù cho tuần trước");
    }

    @Test
    @DisplayName("[AL-15] R6: tuần không có khoản chi nào → không gửi")
    void weeklySummaryEmptyWeek() {
        setNow(alertClock, SUNDAY_EVENING);
        expense(expenses, group, an, 300_000, LocalDate.of(2026, 11, 25));
        assertTrue(candidates(AlertType.WEEKLY_SUMMARY).isEmpty());
    }

    @Test
    @DisplayName("[AL-16] R6: LLM tắt hoặc lỗi → vẫn có nhận xét bằng câu mẫu")
    void weeklyCommentFallback() {
        WeeklyCommentWriter.WeeklyStats stats = new WeeklyCommentWriter.WeeklyStats(
                BigDecimal.valueOf(1_500_000), BigDecimal.valueOf(1_000_000), 50, "Ăn uống", 5, 2, 1);

        LlmProperties off = new LlmProperties();
        off.setEnabled(false);
        WeeklyCommentWriter.Comment c1 = new WeeklyCommentWriter(failingLlm(), off).write(1L, stats);
        assertFalse(c1.viaAi());

        LlmProperties on = new LlmProperties();
        on.setEnabled(true);
        WeeklyCommentWriter.Comment c2 = new WeeklyCommentWriter(failingLlm(), on).write(1L, stats);
        assertFalse(c2.viaAi());
        assertEquals(WeeklyCommentWriter.template(stats), c2.text());
        assertTrue(c2.text().contains("tăng 50%"));

        // Thẻ tổng kết thật trong test (LLM tắt mặc định) cũng không gắn nhãn AI
        setNow(alertClock, SUNDAY_EVENING);
        expense(expenses, group, an, 100_000, LocalDate.of(2026, 12, 1));
        assertFalse(candidates(AlertType.WEEKLY_SUMMARY).get(0).card().viaAi());
    }

    private static LlmClient failingLlm() {
        return new LlmClient() {
            @Override
            public <T> Result<T> extractJson(Request request, Class<T> responseType) {
                throw new IllegalStateException("LLM down");
            }
        };
    }

    // ---------------- Tích hợp ----------------

    @Test
    @DisplayName("[AL-20] Chạy toàn bộ luật 2 lần liên tiếp → lần 2 không gửi thêm gì (chống lặp, không @Transactional)")
    void runAllTwiceIsIdempotent() {
        setNow(alertClock, WED);
        settlement(settlements, group, binh, an, 150_000, SettlementStatus.PENDING, WED.minusDays(10), null);
        budget(groupSettings, group, 1_000_000);
        expense(expenses, group, an, 1_200_000, LocalDate.of(2026, 12, 3));

        GroupAlertService.RunResult first = alertService.runAll(GroupAlertService.TRIGGER_CRON_ENDPOINT);
        long afterFirst = alertCount();
        assertEquals("OK", first.status());
        assertEquals(2, afterFirst, "R1 quá hạn + R3 vượt ngân sách");

        GroupAlertService.RunResult second = alertService.runAll(GroupAlertService.TRIGGER_CRON_ENDPOINT);
        assertEquals(0, second.alertsSent());
        assertEquals(afterFirst, alertCount());
        assertTrue(jobRuns.findById(second.runId()).map(r -> "OK".equals(r.getStatus())).orElse(false));
    }

    @Test
    @DisplayName("[AL-23] alerts_enabled = false → nhóm không có cảnh báo nào")
    void groupAlertsDisabled() {
        setNow(alertClock, WED);
        GroupAlertSetting s = GroupAlertSetting.defaults(group);
        s.setAlertsEnabled(false);
        alertSettings.save(s);
        settlement(settlements, group, binh, an, 150_000, SettlementStatus.PENDING, WED.minusDays(10), null);
        fund(funds, group, an, GroupFundTransactionType.CONTRIBUTION, 10_000);

        assertTrue(alertService.evaluateGroup(group.getId()).candidates().isEmpty());
    }

    @Test
    @DisplayName("[AL-24] Người đã rời nhóm không nhận cảnh báo")
    void leftMemberGetsNothing() {
        setNow(alertClock, WED);
        User cuong = fx.user("Cường");
        groupMembers.save(GroupMember.builder().group(group).user(cuong).role(GroupRole.MEMBER)
                .status(GroupMemberStatus.INACTIVE).build());
        settlement(settlements, group, cuong, an, 150_000, SettlementStatus.PENDING, WED.minusDays(10), null);
        assertTrue(candidates(AlertType.OVERDUE_DEBT).isEmpty(), "Không nhắc nợ người đã rời nhóm");

        budget(groupSettings, group, 1_000_000);
        expense(expenses, group, an, 1_200_000, LocalDate.of(2026, 12, 3));
        alertService.deliver(group.getId(), candidates(AlertType.BUDGET).get(0));
        verify(fcmPushService).sendToUserTopic(eq(an.getId()), anyString(), anyString(), anyMap());
        verify(fcmPushService).sendToUserTopic(eq(binh.getId()), anyString(), anyString(), anyMap());
        verify(fcmPushService, never()).sendToUserTopic(eq(cuong.getId()), any(), any(), any());
    }

    @Test
    @DisplayName("[AL-26] Server khởi động khi lần chạy gần nhất cách 30 giờ → tự chạy bù 1 lần")
    void startupCatchUp() {
        LocalDateTime t0 = LocalDateTime.of(2031, 1, 1, 8, 0);
        jobRuns.save(AlertJobRun.builder().triggerSource(GroupAlertService.TRIGGER_SCHEDULED)
                .startedAt(t0).finishedAt(t0).status("OK").build());
        boolean saved = alertProperties.isCatchUpOnStartup();
        alertProperties.setCatchUpOnStartup(true);
        try {
            setNow(alertClock, t0.plusHours(2));
            long before = jobRuns.count();
            scheduler.catchUpOnStartup();
            assertEquals(before, jobRuns.count(), "Mới chạy 2 giờ trước → không chạy bù");

            setNow(alertClock, t0.plusHours(30));
            scheduler.catchUpOnStartup();
            Optional<AlertJobRun> latest = jobRuns.findFirstByStatusAndTriggerSourceNotOrderByStartedAtDesc(
                    "OK", GroupAlertService.TRIGGER_PREVIEW);
            assertTrue(latest.isPresent());
            assertEquals(GroupAlertService.TRIGGER_STARTUP, latest.get().getTriggerSource());
            assertEquals(before + 1, jobRuns.count(), "Chạy bù đúng 1 lần");
        } finally {
            alertProperties.setCatchUpOnStartup(saved);
        }
    }
}
