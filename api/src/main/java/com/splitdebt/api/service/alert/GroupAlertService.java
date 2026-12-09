package com.splitdebt.api.service.alert;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.repository.*;
import com.splitdebt.api.service.NotificationService;
import com.splitdebt.api.service.alert.rules.AnomalousExpenseRule;
import com.splitdebt.api.service.bot.BotMessenger;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Trách nhiệm file: Điều phối "Trợ lý cảnh báo tự động".
 *
 * Luồng: quét từng nhóm → chạy các luật đang bật (R1–R6) trong transaction chỉ đọc → với mỗi ứng viên,
 * ghi bản ghi group_alerts (dedup_key UNIQUE) trong transaction riêng → nếu ghi được thì đăng thẻ chat
 * và gửi thông báo cá nhân. Ghi trùng khóa = cảnh báo đã gửi → bỏ qua. Nhờ vậy chạy lại bao nhiêu lần
 * (lịch 20:00, chạy bù khi khởi động, GitHub Actions cron) cũng không gửi trùng.
 *
 * Lỗi ở một nhóm/một luật không làm dừng cả lượt chạy.
 */
@Slf4j
@Service
public class GroupAlertService {

    public static final String TRIGGER_SCHEDULED = "SCHEDULED";
    public static final String TRIGGER_STARTUP = "STARTUP_CATCH_UP";
    public static final String TRIGGER_CRON_ENDPOINT = "CRON_ENDPOINT";
    public static final String TRIGGER_PREVIEW = "PREVIEW";

    private final List<AlertRule> rules;
    private final AnomalousExpenseRule anomalousExpenseRule;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final GroupAlertRepository groupAlertRepository;
    private final GroupAlertSettingRepository groupAlertSettingRepository;
    private final AlertJobRunRepository alertJobRunRepository;
    private final ExpenseRepository expenseRepository;
    private final UserRepository userRepository;
    private final BotMessenger botMessenger;
    private final NotificationService notificationService;
    private final AlertProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final TransactionTemplate readTx;
    private final TransactionTemplate writeTx;

    public GroupAlertService(List<AlertRule> rules,
                             AnomalousExpenseRule anomalousExpenseRule,
                             GroupRepository groupRepository,
                             GroupMemberRepository groupMemberRepository,
                             GroupAlertRepository groupAlertRepository,
                             GroupAlertSettingRepository groupAlertSettingRepository,
                             AlertJobRunRepository alertJobRunRepository,
                             ExpenseRepository expenseRepository,
                             UserRepository userRepository,
                             BotMessenger botMessenger,
                             NotificationService notificationService,
                             AlertProperties properties,
                             ObjectMapper objectMapper,
                             @Qualifier("alertClock") Clock clock,
                             PlatformTransactionManager txManager) {
        this.rules = rules;
        this.anomalousExpenseRule = anomalousExpenseRule;
        this.groupRepository = groupRepository;
        this.groupMemberRepository = groupMemberRepository;
        this.groupAlertRepository = groupAlertRepository;
        this.groupAlertSettingRepository = groupAlertSettingRepository;
        this.alertJobRunRepository = alertJobRunRepository;
        this.expenseRepository = expenseRepository;
        this.userRepository = userRepository;
        this.botMessenger = botMessenger;
        this.notificationService = notificationService;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.readTx = new TransactionTemplate(txManager);
        this.readTx.setReadOnly(true);
        this.readTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.writeTx = new TransactionTemplate(txManager);
        this.writeTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Kết quả một lượt chạy. */
    public record RunResult(Long runId, int groupsScanned, int alertsSent, String status) {}

    public LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** Quét toàn bộ nhóm. Được gọi bởi lịch 20:00, chạy bù khi khởi động và endpoint cron. */
    public RunResult runAll(String trigger) {
        if (!properties.isEnabled()) {
            log.info("Alerts disabled (app.alerts.enabled=false), skip run trigger={}", trigger);
            return new RunResult(null, 0, 0, "DISABLED");
        }
        AlertJobRun run = writeTx.execute(st -> alertJobRunRepository.save(AlertJobRun.builder()
                .triggerSource(trigger)
                .startedAt(now())
                .status("RUNNING")
                .build()));
        int groups = 0;
        int sent = 0;
        String status = "OK";
        String error = null;
        try {
            List<Long> groupIds = readTx.execute(st -> groupRepository.findAll().stream().map(Group::getId).toList());
            for (Long gid : groupIds) {
                groups++;
                try {
                    sent += deliverAll(evaluateGroup(gid)).size();
                } catch (RuntimeException ex) {
                    log.warn("Alert run failed for group {}: {}", gid, ex.getMessage());
                }
            }
        } catch (RuntimeException ex) {
            status = "FAILED";
            error = ex.getMessage();
            log.error("Alert run failed", ex);
        }
        final int g = groups, s = sent;
        final String st2 = status, err = error;
        writeTx.executeWithoutResult(st -> alertJobRunRepository.findById(run.getId()).ifPresent(r -> {
            r.setFinishedAt(now());
            r.setGroupsScanned(g);
            r.setAlertsSent(s);
            r.setStatus(st2);
            r.setErrorMessage(err != null && err.length() > 500 ? err.substring(0, 500) : err);
            alertJobRunRepository.save(r);
        }));
        log.info("Alert run {} trigger={} groups={} sent={}", run.getId(), trigger, g, s);
        return new RunResult(run.getId(), g, s, st2);
    }

    /** Chạy luật cho một nhóm (dùng cho xem trước/demo). Trả về các cảnh báo vừa gửi thật. */
    public List<GroupAlert> runForGroup(Long groupId) {
        return deliverAll(evaluateGroup(groupId));
    }

    /** R4 theo sự kiện: sau khi khoản chi mới đã commit thì kiểm tra ngay, không chờ 20:00. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onExpenseCreated(ExpenseCreatedEvent event) {
        if (!properties.isEnabled() || event == null || event.expenseId() == null) return;
        try {
            Optional<AlertCandidate> c = readTx.execute(st -> {
                Optional<AlertContext> ctx = buildContext(event.groupId());
                if (ctx.isEmpty() || !anomalousExpenseRule.enabledFor(ctx.get().setting())) return Optional.empty();
                return expenseRepository.findById(event.expenseId())
                        .flatMap(e -> anomalousExpenseRule.checkExpense(ctx.get(), e));
            });
            if (c != null && c.isPresent()) {
                deliver(event.groupId(), c.get());
            }
        } catch (RuntimeException ex) {
            log.warn("Anomaly check failed for expense {}: {}", event.expenseId(), ex.getMessage());
        }
    }

    /** Chạy mọi luật đang bật của một nhóm, trả về danh sách ứng viên (chưa gửi). */
    public GroupCandidates evaluateGroup(Long groupId) {
        List<AlertCandidate> out = readTx.execute(st -> {
            Optional<AlertContext> ctxOpt = buildContext(groupId);
            if (ctxOpt.isEmpty()) return List.<AlertCandidate>of();
            AlertContext ctx = ctxOpt.get();
            List<AlertCandidate> list = new ArrayList<>();
            for (AlertRule rule : rules) {
                if (!rule.enabledFor(ctx.setting())) continue;
                try {
                    list.addAll(rule.evaluate(ctx));
                } catch (RuntimeException ex) {
                    log.warn("Alert rule {} failed for group {}: {}", rule.type(), groupId, ex.getMessage());
                }
            }
            return list;
        });
        return new GroupCandidates(groupId, out == null ? List.of() : out);
    }

    public record GroupCandidates(Long groupId, List<AlertCandidate> candidates) {}

    private Optional<AlertContext> buildContext(Long groupId) {
        Group group = groupRepository.findById(groupId).orElse(null);
        if (group == null) return Optional.empty();
        GroupAlertSetting setting = groupAlertSettingRepository.findByGroupId(groupId)
                .orElseGet(() -> GroupAlertSetting.defaults(group));
        if (!setting.isAlertsEnabled()) return Optional.empty();
        List<GroupMember> active = groupMemberRepository.findByGroupIdAndStatus(groupId, GroupMemberStatus.ACTIVE);
        if (active.isEmpty()) return Optional.empty();
        return Optional.of(new AlertContext(group, setting, now(), active));
    }

    private List<GroupAlert> deliverAll(GroupCandidates gc) {
        List<GroupAlert> sent = new ArrayList<>();
        for (AlertCandidate c : gc.candidates()) {
            try {
                deliver(gc.groupId(), c).ifPresent(sent::add);
            } catch (RuntimeException ex) {
                log.warn("Deliver alert {} failed: {}", c.dedupKey(), ex.getMessage());
            }
        }
        return sent;
    }

    /**
     * Gửi một cảnh báo đúng 1 lần.
     * Bước 1 kiểm tra nhanh existsByDedupKey; bước 2 insert trong transaction riêng —
     * nếu 2 lượt chạy song song cùng insert thì ràng buộc UNIQUE chặn lượt sau.
     */
    public Optional<GroupAlert> deliver(Long groupId, AlertCandidate c) {
        if (groupAlertRepository.existsByDedupKey(c.dedupKey())) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(writeTx.execute(st -> doDeliver(groupId, c)));
        } catch (DataIntegrityViolationException dup) {
            log.debug("Alert {} already delivered by another run", c.dedupKey());
            return Optional.empty();
        }
    }

    private GroupAlert doDeliver(Long groupId, AlertCandidate c) {
        Group group = groupRepository.findById(groupId).orElseThrow();
        GroupAlert alert = groupAlertRepository.saveAndFlush(GroupAlert.builder()
                .group(group)
                .type(c.type())
                .dedupKey(c.dedupKey())
                .groupWide(c.groupWide())
                .recipientIds(toJson(c.recipientIds()))
                .title(c.card().title())
                .payload(toJson(c.card()))
                .build());

        if (c.postToGroupChat()) {
            GroupMessage msg = botMessenger.postCard(group, c.card(), false);
            alert.setMessageId(msg.getId());
        }

        List<Long> recipients = c.recipientIds();
        if ((recipients == null || recipients.isEmpty()) && c.groupWide()) {
            recipients = groupMemberRepository.findByGroupIdAndStatus(groupId, GroupMemberStatus.ACTIVE).stream()
                    .map(m -> m.getUser().getId())
                    .toList();
        }
        Map<String, String> data = new HashMap<>(c.data() == null ? Map.of() : c.data());
        data.putIfAbsent("groupId", String.valueOf(groupId));
        data.put("alertType", c.type().name());
        for (Long uid : new LinkedHashSet<>(recipients == null ? List.<Long>of() : recipients)) {
            if (!groupMemberRepository.existsByGroupIdAndUserIdAndStatus(groupId, uid, GroupMemberStatus.ACTIVE)) continue;
            userRepository.findById(uid).ifPresent(u ->
                    notificationService.createAndPush(u, c.pushTitle(), c.pushBody(), c.type().notificationType(), data));
        }
        return groupAlertRepository.save(alert);
    }

    /** Người dùng có được xem cảnh báo này trong lịch sử không. */
    public boolean visibleTo(GroupAlert alert, Long userId) {
        if (alert.isGroupWide()) return true;
        return parseIds(alert.getRecipientIds()).contains(userId);
    }

    public List<Long> parseIds(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<Long>>() {});
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    private String toJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            return null;
        }
    }
}
