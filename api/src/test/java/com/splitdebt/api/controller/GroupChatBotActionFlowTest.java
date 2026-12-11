package com.splitdebt.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.consent.RegisterConsentsDto;
import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.*;
import com.splitdebt.api.repository.*;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.service.ConsentService;
import com.splitdebt.api.service.FcmPushService;
import com.splitdebt.api.service.GroupChatPushService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Luồng chính của bot sau khi có thẻ xác nhận:
 * gõ lệnh → bot gửi thẻ CONFIRM (chưa ghi gì) → người gõ bấm Xác nhận → mới tạo dữ liệu → /huy hoàn tác.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class GroupChatBotActionFlowTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMemberRepository groupMembers;
    @Autowired private ExpenseRepository expenses;
    @Autowired private com.splitdebt.api.repository.ExpenseParticipantRepository expenseParticipants;
    @Autowired private GroupFundTransactionRepository fundTxs;
    @Autowired private BotPendingActionRepository botActions;
    @Autowired private ConsentService consentService;
    @Autowired private LegalProperties legalProperties;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtils jwtUtils;

    @MockBean private FcmPushService fcmPushService;
    @MockBean private GroupChatPushService groupChatPushService;

    private User khiem;
    private User hung;
    private User hung2;
    private Group group;
    private String khiemToken;
    private String hungToken;

    @BeforeEach
    void setUp() {
        khiem = createConsentedUser("Hoàng Gia Khiêm");
        hung = createConsentedUser("Nguyễn Văn Hùng");
        hung2 = createConsentedUser("Trần Hưng");
        group = groups.save(Group.builder()
                .name("Nhóm Đà Lạt")
                .inviteCode("DL" + UUID.randomUUID().toString().substring(0, 6))
                .owner(khiem)
                .build());
        addMember(khiem, GroupRole.OWNER);
        addMember(hung, GroupRole.MEMBER);
        addMember(hung2, GroupRole.MEMBER);
        khiemToken = jwtUtils.generateJwtToken(khiem.getEmail());
        hungToken = jwtUtils.generateJwtToken(hung.getEmail());
    }

    @Test
    void chiCreatesExpenseOnlyAfterConfirmAndCanBeUndone() throws Exception {
        send(khiemToken, "/chi 300k Lẩu thái @Hùng");

        // Chưa có khoản chi nào, chỉ có thẻ chờ xác nhận
        assertEquals(0, expenses.findAll().stream().filter(e -> e.getGroup().getId().equals(group.getId())).count());
        JsonNode card = lastMessage(khiemToken);
        assertEquals("BOT_CARD", card.get("type").asText());
        assertEquals("CONFIRM", card.get("payload").get("kind").asText());
        assertEquals("PENDING", card.get("action").get("status").asText());
        assertEquals(khiem.getId(), card.get("action").get("requesterId").asLong());
        long actionId = card.get("action").get("id").asLong();

        // Thẻ chỉ là tra cứu/đề xuất → không push cả nhóm
        verify(groupChatPushService, never()).notifyNewMessage(argThat(m -> m.getType() == MessageType.BOT_CARD));

        // Người khác không bấm xác nhận được
        mockMvc.perform(post("/api/groups/{g}/bot/actions/{a}/confirm", group.getId(), actionId)
                        .header("Authorization", "Bearer " + hungToken))
                .andExpect(status().isForbidden());

        // Người gõ lệnh xác nhận → tạo khoản chi 300k chia cho Khiêm + Hùng (người gõ được tính khi có tag)
        mockMvc.perform(post("/api/groups/{g}/bot/actions/{a}/confirm", group.getId(), actionId)
                        .header("Authorization", "Bearer " + khiemToken))
                .andExpect(status().isOk());
        BotPendingAction confirmed = botActions.findById(actionId).orElseThrow();
        assertEquals(BotActionStatus.CONFIRMED, confirmed.getStatus());
        assertEquals("EXPENSE", confirmed.getResultRefType());
        Expense expense = expenses.findById(confirmed.getResultRefId()).orElseThrow();
        assertEquals(0, new BigDecimal("300000").compareTo(expense.getTotalAmount()));
        assertEquals("Lẩu thái", expense.getTitle());
        assertEquals(khiem.getId(), expense.getPayer().getId());

        // Kết quả đã làm → push cả nhóm
        verify(groupChatPushService, atLeastOnce()).notifyNewMessage(argThat(m -> m.getType() == MessageType.BOT_CARD));

        // Bấm xác nhận lần 2 → báo đã xử lý, không tạo thêm
        mockMvc.perform(post("/api/groups/{g}/bot/actions/{a}/confirm", group.getId(), actionId)
                        .header("Authorization", "Bearer " + khiemToken))
                .andExpect(status().isBadRequest());

        // /huy → xoá khoản chi
        send(khiemToken, "/huy");
        assertEquals(BotActionStatus.UNDONE, botActions.findById(actionId).orElseThrow().getStatus());
        assertTrue(expenses.findById(confirmed.getResultRefId()).isEmpty());
    }

    @Test
    void taggingOnlyYourselfIsRejected() throws Exception {
        send(khiemToken, "/chi 90k Trà sữa @Khiêm");
        JsonNode card = lastMessage(khiemToken);
        assertEquals("ERROR", card.get("payload").get("kind").asText());
        assertTrue(card.get("action").isNull());
    }

    @Test
    void cancelLeavesNoData() throws Exception {
        send(khiemToken, "/gopquy 500k Đợt 1");
        long actionId = lastMessage(khiemToken).get("action").get("id").asLong();
        mockMvc.perform(post("/api/groups/{g}/bot/actions/{a}/cancel", group.getId(), actionId)
                        .header("Authorization", "Bearer " + khiemToken))
                .andExpect(status().isOk());
        assertEquals(BotActionStatus.CANCELLED, botActions.findById(actionId).orElseThrow().getStatus());
        assertTrue(fundTxs.findByGroupIdOrderByCreatedAtDesc(group.getId()).isEmpty());
    }

    @Test
    void fundContributionThenSpendRespectsBalance() throws Exception {
        send(khiemToken, "/gopquy 200k Đợt 1");
        long gop = lastMessage(khiemToken).get("action").get("id").asLong();
        mockMvc.perform(post("/api/groups/{g}/bot/actions/{a}/confirm", group.getId(), gop)
                        .header("Authorization", "Bearer " + khiemToken))
                .andExpect(status().isOk());
        assertEquals(1, fundTxs.findByGroupIdOrderByCreatedAtDesc(group.getId()).size());

        // Chi quá số dư → bot từ chối ngay, không tạo đề xuất
        send(khiemToken, "/chiquy 500k Xăng");
        JsonNode card = lastMessage(khiemToken);
        assertEquals("ERROR", card.get("payload").get("kind").asText());
        assertTrue(card.get("action").isNull());
    }

    @Test
    void chiquyIsNotTreatedAsChi() throws Exception {
        // Bản cũ: "/chiquy" bắt đầu bằng "/chi" nên bị tạo thành khoản chi.
        send(khiemToken, "/chiquy 100k Xăng");
        JsonNode card = lastMessage(khiemToken);
        assertNotEquals("CREATE_EXPENSE", card.path("action").path("actionType").asText());
    }

    @Test
    void ambiguousTagAsksBack() throws Exception {
        send(khiemToken, "/chi 100k Cafe @hung");
        JsonNode card = lastMessage(khiemToken);
        assertEquals("CHOICE", card.get("payload").get("kind").asText());
        assertEquals(2, card.get("payload").get("options").size());
        assertTrue(botActions.findAll().stream().noneMatch(a -> a.getGroup().getId().equals(group.getId())));
    }

    @Test
    void naturalLanguageWithAmountNeedsConfirmation() throws Exception {
        send(khiemToken, "@bot đi 3 người hết 2tr không?");
        JsonNode card = lastMessage(khiemToken);
        assertEquals("CONFIRM", card.get("payload").get("kind").asText());
        assertEquals(0, expenses.findAll().stream().filter(e -> e.getGroup().getId().equals(group.getId())).count());
    }

    @Test
    void readOnlyCommandDoesNotPushGroup() throws Exception {
        send(khiemToken, "/sodu");
        JsonNode card = lastMessage(khiemToken);
        assertEquals("INFO", card.get("payload").get("kind").asText());
        verify(groupChatPushService, never()).notifyNewMessage(argThat(m -> m.getType() == MessageType.BOT_CARD));
    }

    @Test
    void unknownNaturalMessageShowsRoleClarificationCard() throws Exception {
        send(khiemToken, "@bot hom nay an gi");
        JsonNode card = lastMessage(khiemToken);
        assertEquals("HELP", card.get("payload").get("kind").asText());
        assertTrue(card.get("payload").get("title").asText().contains("SplitDebt"));
        String lines = card.get("payload").get("lines").toString();
        assertTrue(lines.contains("@bot"));
        assertTrue(lines.contains("/help"));
    }

    @Test
    void helpIsGeneratedFromCommands() throws Exception {
        send(khiemToken, "/help");
        JsonNode card = lastMessage(khiemToken);
        assertEquals("HELP", card.get("payload").get("kind").asText());
        String text = card.get("payload").get("lines").toString();
        for (String cmd : new String[]{"/chi", "/gopquy", "/chiquy", "/huy", "/sodu", "/chot", "/modon", "/vote"}) {
            assertTrue(text.contains(cmd), cmd);
        }
    }

    @Test
    void cannotRegisterWithBotEmail() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "fullName", "Fake Bot",
                                "email", "bot@splitdebt.local",
                                "password", "secret123"))))
                .andExpect(status().is4xxClientError());
    }

    // ------------------------------------------------------------------ helpers

    @Test
    @DisplayName("[FIX-13] \"/chi 180k Bún đậu mình bao cả nhóm\" → khoản chi chỉ có người trả, không ai nợ")
    void treatCreatesExpenseWithPayerOnly() throws Exception {
        send(khiemToken, "/chi 180k Ăn bún đậu mình bao cả nhóm");
        JsonNode card = lastMessage(khiemToken);
        assertEquals("CONFIRM", card.get("payload").get("kind").asText());
        String lines = card.get("payload").get("lines").toString();
        assertTrue(lines.contains("bao cả nhóm"), lines);
        assertFalse(lines.contains("Chia đều"), lines);
        long actionId = card.get("action").get("id").asLong();

        mockMvc.perform(post("/api/groups/{g}/bot/actions/{a}/confirm", group.getId(), actionId)
                        .header("Authorization", "Bearer " + khiemToken))
                .andExpect(status().isOk());
        BotPendingAction confirmed = botActions.findById(actionId).orElseThrow();
        Expense expense = expenses.findById(confirmed.getResultRefId()).orElseThrow();
        assertEquals("Ăn bún đậu", expense.getTitle());
        assertEquals(0, new BigDecimal("180000").compareTo(expense.getTotalAmount()));
        assertEquals(khiem.getId(), expense.getPayer().getId());
        var parts = expenseParticipants.findByExpenseId(expense.getId());
        assertEquals(1, parts.size());
        assertEquals(khiem.getId(), parts.get(0).getUser().getId());

        JsonNode result = lastMessage(khiemToken);
        assertTrue(result.get("payload").get("lines").toString().contains("bao cả nhóm"));
    }

    @Test
    @DisplayName("[FIX-14] \"@bot ... 180k mình bao cả nhóm\" (AI tắt) cũng hiểu là bao")
    void naturalTreatWithoutAi() throws Exception {
        send(khiemToken, "@bot Ăn bún đậu 180k mình bao cả nhóm");
        JsonNode card = lastMessage(khiemToken);
        assertEquals("CONFIRM", card.get("payload").get("kind").asText());
        String lines = card.get("payload").get("lines").toString();
        assertTrue(lines.contains("bao cả nhóm"), lines);
        assertFalse(lines.contains("Chia đều"), lines);
    }

    @Test
    @DisplayName("[FIX-15] Chia đều cả nhóm vẫn chia cho mọi thành viên ACTIVE")
    void normalSplitStillSplitsEveryone() throws Exception {
        send(khiemToken, "/chi 300k Lẩu thái");
        String lines = lastMessage(khiemToken).get("payload").get("lines").toString();
        assertTrue(lines.contains("Chia đều 3 người"), lines);
    }

    private void send(String token, String content) throws Exception {
        mockMvc.perform(post("/api/groups/{gid}/messages", group.getId())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "clientMessageId", UUID.randomUUID().toString(),
                                "content", content))))
                .andExpect(status().isCreated());
    }

    private JsonNode lastMessage(String token) throws Exception {
        String body = mockMvc.perform(get("/api/groups/{gid}/messages", group.getId())
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        JsonNode messages = objectMapper.readTree(body).get("data").get("messages");
        return messages.get(messages.size() - 1);
    }

    private void addMember(User u, GroupRole role) {
        groupMembers.save(GroupMember.builder()
                .group(group).user(u).role(role).status(GroupMemberStatus.ACTIVE).build());
    }

    private User createConsentedUser(String name) {
        User u = users.save(User.builder()
                .email("u-" + UUID.randomUUID() + "@test.local")
                .fullName(name)
                .passwordHash(passwordEncoder.encode("secret123"))
                .build());
        consentService.recordRegistration(
                u,
                new RegisterConsentsDto(legalProperties.getTermsVersion(), legalProperties.getPrivacyVersion(), true),
                "android",
                "1.0.0");
        return u;
    }
}
