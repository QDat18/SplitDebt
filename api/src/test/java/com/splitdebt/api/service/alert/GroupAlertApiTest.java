package com.splitdebt.api.service.alert;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.request.CreateExpenseRequest;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupAlert;
import com.splitdebt.api.entity.GroupMessage;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.entity.enums.MessageType;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.repository.*;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.service.ConsentService;
import com.splitdebt.api.service.FcmPushService;
import com.splitdebt.api.testing.TestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static com.splitdebt.api.service.alert.AlertTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kiểm thử API của trợ lý cảnh báo: endpoint cron có secret, phân quyền cấu hình, lịch sử,
 * chạy thử (demo) và R4 chạy ngay khi tạo khoản chi qua API.
 * Không dùng @Transactional (xem giải thích ở GroupAlertServiceTest).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class GroupAlertApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AlertProperties alertProperties;
    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMemberRepository groupMembers;
    @Autowired private ExpenseRepository expenses;
    @Autowired private SettlementRepository settlements;
    @Autowired private GroupAlertRepository alerts;
    @Autowired private AlertJobRunRepository jobRuns;
    @Autowired private GroupMessageRepository messages;
    @Autowired private GroupAlertService alertService;
    @Autowired private ConsentService consentService;
    @Autowired private LegalProperties legalProperties;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtils jwtUtils;

    @MockBean private FcmPushService fcmPushService;
    @MockBean(name = "alertClock") private Clock alertClock;

    private TestFixtures fx;
    private User owner, admin, member, outsider;
    private Group group;

    @BeforeEach
    void setUp() {
        setNow(alertClock, realNow());
        fx = new TestFixtures(users, groups, groupMembers, consentService, legalProperties, passwordEncoder, jwtUtils);
        owner = fx.user("Owner");
        admin = fx.user("Admin");
        member = fx.user("Member");
        outsider = fx.user("Outsider");
        group = fx.group("Nhóm API cảnh báo", owner);
        fx.add(group, admin, GroupRole.ADMIN);
        fx.add(group, member, GroupRole.MEMBER);
    }

    private String settingsUrl() {
        return "/api/groups/" + group.getId() + "/alert-settings";
    }

    @Test
    @DisplayName("[AL-21] /api/internal/alerts/run thiếu hoặc sai X-Cron-Secret → 401, không chạy; đúng secret → 200")
    void cronEndpointRequiresSecret() throws Exception {
        long before = jobRuns.count();
        mockMvc.perform(post("/api/internal/alerts/run")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/internal/alerts/run").header("X-Cron-Secret", "sai-secret"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/internal/alerts/run").header("X-Cron-Secret", ""))
                .andExpect(status().isUnauthorized());
        assertEquals(before, jobRuns.count(), "Sai secret thì không tạo lượt chạy nào");

        mockMvc.perform(post("/api/internal/alerts/run").header("X-Cron-Secret", "test-cron-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("OK"));
        assertEquals(before + 1, jobRuns.count());
    }

    @Test
    @DisplayName("[AL-22] MEMBER gọi PUT /alert-settings → 403; ADMIN sửa được; MEMBER chỉ xem; người ngoài → 403")
    void settingsPermissions() throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("overdueDays", 5, "fundLowEnabled", false));

        mockMvc.perform(put(settingsUrl()).header("Authorization", fx.token(member))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());

        mockMvc.perform(put(settingsUrl()).header("Authorization", fx.token(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.overdueDays").value(5))
                .andExpect(jsonPath("$.data.fundLowEnabled").value(false));

        mockMvc.perform(get(settingsUrl()).header("Authorization", fx.token(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.overdueDays").value(5))
                .andExpect(jsonPath("$.data.canEdit").value(false));

        mockMvc.perform(get(settingsUrl()).header("Authorization", fx.token(outsider)))
                .andExpect(status().isForbidden());

        mockMvc.perform(put(settingsUrl()).header("Authorization", fx.token(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("overdueDays", 0))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("[AL-22b] Lịch sử cảnh báo: nhắc nợ riêng chỉ người nhận thấy, cảnh báo chung ai cũng thấy")
    void historyVisibility() throws Exception {
        LocalDateTime now = realNow();
        settlements.save(com.splitdebt.api.entity.Settlement.builder()
                .group(group).debtor(member).creditor(owner)
                .amount(java.math.BigDecimal.valueOf(100_000)).status(SettlementStatus.PENDING)
                .requestedAt(now.minusDays(9)).build());
        alertService.runForGroup(group.getId());

        String url = "/api/groups/" + group.getId() + "/alerts?days=30";
        mockMvc.perform(get(url).header("Authorization", fx.token(member)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].type").value("OVERDUE_DEBT"))
                .andExpect(jsonPath("$.data[0].card.kind").value("ALERT_WARN"));
        mockMvc.perform(get(url).header("Authorization", fx.token(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    @DisplayName("[AL-22c] Chạy thử cảnh báo: tắt demo → 404; bật demo: MEMBER → 403, OWNER → 200")
    void previewOnlyOwnerWhenDemoEnabled() throws Exception {
        String url = "/api/groups/" + group.getId() + "/alerts/preview";
        mockMvc.perform(post(url).header("Authorization", fx.token(owner))).andExpect(status().isNotFound());
        alertProperties.setDemoEnabled(true);
        try {
            mockMvc.perform(post(url).header("Authorization", fx.token(member))).andExpect(status().isForbidden());
            mockMvc.perform(post(url).header("Authorization", fx.token(admin))).andExpect(status().isForbidden());
            mockMvc.perform(post(url).header("Authorization", fx.token(owner))).andExpect(status().isOk());
        } finally {
            alertProperties.setDemoEnabled(false);
        }
    }

    @Test
    @DisplayName("[AL-25] Tạo khoản chi bất thường qua API → thẻ R4 xuất hiện ngay trong chat, không chờ 20:00")
    void anomalyCardPostedRightAfterCreate() throws Exception {
        LocalDate today = LocalDate.now();
        for (int i = 1; i <= 6; i++) {
            expense(expenses, group, i % 2 == 0 ? owner : member, 200_000, today.minusDays(i));
        }
        CreateExpenseRequest req = TestFixtures.equalExpense(group.getId(), member.getId(), "Thuê xe", 1_200_000,
                List.of(owner.getId(), admin.getId(), member.getId()));

        String res = mockMvc.perform(post("/api/v1/expenses")
                        .header("Authorization", fx.token(member))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().is2xxSuccessful())
                .andReturn().getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(res);
        long expenseId = json.has("data") ? json.path("data").path("id").asLong() : json.path("id").asLong();

        assertTrue(alerts.existsByDedupKey("ANOMALY:e:" + expenseId), "Cảnh báo R4 đã được ghi");
        GroupAlert alert = alerts.findByGroupIdAndCreatedAtAfterOrderByCreatedAtDesc(group.getId(),
                realNow().minusDays(1)).get(0);
        assertNotNull(alert.getMessageId());
        List<GroupMessage> chat = messages.findByGroupIdOrderByIdDesc(group.getId(), PageRequest.of(0, 5));
        assertTrue(chat.stream().anyMatch(m -> m.getType() == MessageType.BOT_CARD
                && m.getPayload() != null && m.getPayload().contains("ALERT_DANGER")));
    }
}
