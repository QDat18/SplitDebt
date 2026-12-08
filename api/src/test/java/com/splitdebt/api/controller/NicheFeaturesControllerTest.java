package com.splitdebt.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.consent.RegisterConsentsDto;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.RecurringExpense;
import com.splitdebt.api.entity.Settlement;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.entity.enums.SettlementStatus;
import com.splitdebt.api.repository.*;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.service.ConsentService;
import com.splitdebt.api.service.FcmPushService;
import com.splitdebt.api.service.RecurringExpenseScheduler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
public class NicheFeaturesControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository users;

    @Autowired
    private GroupRepository groups;

    @Autowired
    private GroupMemberRepository groupMembers;

    @Autowired
    private SettlementRepository settlements;

    @Autowired
    private GroupMessageRepository groupMessages;

    @Autowired
    private RecurringExpenseRepository recurringExpenses;

    @Autowired
    private ExpenseRepository expenses;

    @Autowired private com.splitdebt.api.repository.BotPendingActionRepository botPendingActions;

    @Autowired
    private RecurringExpenseScheduler recurringExpenseScheduler;

    @Autowired
    private ConsentService consentService;

    @Autowired
    private LegalProperties legalProperties;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtUtils jwtUtils;

    @MockBean
    private FcmPushService fcmPushService;

    private User createConsentedUser(String prefix) {
        User u = users.save(User.builder()
                .email(prefix + "-" + UUID.randomUUID() + "@test.local")
                .fullName(prefix)
                .passwordHash(passwordEncoder.encode("secret123"))
                .bankBin("970436")
                .bankAccountNumber("1234567890")
                .bankAccountName(prefix.toUpperCase())
                .build());
        consentService.recordRegistration(
                u,
                new RegisterConsentsDto(legalProperties.getTermsVersion(), legalProperties.getPrivacyVersion(), true),
                "android",
                "1.0.0"
        );
        return u;
    }

    private Group createGroupWithMembers(User owner, User member) {
        Group group = groups.save(Group.builder()
                .name("Da Lat Trip")
                .inviteCode("DL" + UUID.randomUUID().toString().substring(0, 6))
                .owner(owner)
                .build());
        groupMembers.save(GroupMember.builder()
                .group(group).user(owner).role(GroupRole.OWNER).status(GroupMemberStatus.ACTIVE).build());
        if (member != null) {
            groupMembers.save(GroupMember.builder()
                    .group(group).user(member).role(GroupRole.MEMBER).status(GroupMemberStatus.ACTIVE).build());
        }
        return group;
    }

    @Test
    void guestMemberCreationAndPublicBillHtmlWithVietQr() throws Exception {
        User owner = createConsentedUser("HostUser");
        String token = "Bearer " + jwtUtils.generateJwtToken(owner.getEmail());
        Group group = createGroupWithMembers(owner, null);

        // Add guest member
        MvcResult guestRes = mockMvc.perform(post("/api/groups/" + group.getId() + "/guests")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("fullName", "Minh"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.fullName", is("Minh (Khách)")))
                .andReturn();

        long guestId = objectMapper.readTree(guestRes.getResponse().getContentAsString())
                .path("data").path("userId").asLong();

        // Create expense shared with guest
        MvcResult expRes = mockMvc.perform(post("/api/v1/expenses")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "groupId", group.getId(),
                                "payerId", owner.getId(),
                                "title", "Lau bo Ba Toa",
                                "description", "An toi Da Lat",
                                "totalAmount", 300000,
                                "expenseDate", LocalDate.now().toString(),
                                "splitType", "EQUAL",
                                "participants", List.of(
                                        Map.of("userId", owner.getId()),
                                        Map.of("userId", guestId)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.shareToken", not(emptyOrNullString())))
                .andReturn();

        String shareToken = objectMapper.readTree(expRes.getResponse().getContentAsString())
                .path("data").path("shareToken").asText();

        // Unauthenticated GET /public/bills/{shareToken}
        mockMvc.perform(get("/public/bills/" + shareToken))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(allOf(
                        containsString("Lau bo Ba Toa"),
                        containsString("Minh (Khách)"),
                        containsString("img.vietqr.io")
                )));
    }

    @Test
    void groupFundContributeSpendRefundAndBalanceMath() throws Exception {
        User u1 = createConsentedUser("Treasurer");
        User u2 = createConsentedUser("MemberTwo");
        String token = "Bearer " + jwtUtils.generateJwtToken(u1.getEmail());
        Group group = createGroupWithMembers(u1, u2);

        // Two members contribute 1,000,000 each => total 2,000,000
        mockMvc.perform(post("/api/v1/groups/" + group.getId() + "/fund/contribute")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", u1.getId(),
                                "amount", 1000000,
                                "note", "Gop quy dot 1"
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/groups/" + group.getId() + "/fund/contribute")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", u2.getId(),
                                "amount", 1000000,
                                "note", "Gop quy dot 1"
                        ))))
                .andExpect(status().isCreated());

        // Spend 600,000 => equalShare = 300,000 each, net = 700,000 each, currentBalance = 1,400,000
        mockMvc.perform(post("/api/v1/groups/" + group.getId() + "/fund/spend")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "amount", 600000,
                                "note", "Do xang & ve"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currentBalance", is(1400000)))
                .andExpect(jsonPath("$.data.totalSpent", is(600000)));

        // Refund 700,000 to u2 => currentBalance = 700,000, u2 net = 0, u1 net = 700,000
        mockMvc.perform(post("/api/v1/groups/" + group.getId() + "/fund/refund")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "userId", u2.getId(),
                                "amount", 700000,
                                "note", "Hoan tien cuoi chuyen"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currentBalance", is(700000)))
                .andExpect(jsonPath("$.data.totalRefunded", is(700000)))
                .andExpect(jsonPath("$.data.memberBalances[?(@.userId==" + u1.getId() + ")].netRefundOrTopUp", hasItem(700000)))
                .andExpect(jsonPath("$.data.memberBalances[?(@.userId==" + u2.getId() + ")].netRefundOrTopUp", hasItem(0)));
    }

    @Test
    void settlementBotNudgeAndUserPositiveBadges() throws Exception {
        User creditor = createConsentedUser("Creditor");
        User debtor = createConsentedUser("Debtor");
        String creditorToken = "Bearer " + jwtUtils.generateJwtToken(creditor.getEmail());
        String debtorToken = "Bearer " + jwtUtils.generateJwtToken(debtor.getEmail());
        Group group = createGroupWithMembers(creditor, debtor);

        Settlement pending = settlements.save(Settlement.builder()
                .group(group)
                .creditor(creditor)
                .debtor(debtor)
                .amount(BigDecimal.valueOf(75000))
                .status(SettlementStatus.PENDING)
                .requestedAt(LocalDateTime.now().minusHours(5))
                .build());

        settlements.save(Settlement.builder()
                .group(group)
                .creditor(creditor)
                .debtor(debtor)
                .amount(BigDecimal.valueOf(50000))
                .status(SettlementStatus.CONFIRMED)
                .requestedAt(LocalDateTime.now().minusHours(4))
                .paidAt(LocalDateTime.now().minusHours(2))
                .confirmedAt(LocalDateTime.now().minusHours(1))
                .build());

        // Funny bot nudge
        mockMvc.perform(post("/api/groups/" + group.getId() + "/settlements/" + pending.getId() + "/nudge")
                        .header("Authorization", creditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("tone", "FUNNY"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tone", is("FUNNY")))
                .andExpect(jsonPath("$.data.message", containsString("[SplitDebt]")));

        boolean hasBotMsg = groupMessages.findBySenderIdOrderByIdAsc(creditor.getId()).stream()
                .anyMatch(m -> m.getGroup().getId().equals(group.getId())
                        && m.getContent().contains("[SplitDebt]"));
        assertTrue(hasBotMsg);

        // Positive badges for debtor (fast payer)
        mockMvc.perform(get("/api/users/me/badges")
                        .header("Authorization", debtorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.confirmedPaymentsCount", is(1)))
                .andExpect(jsonPath("$.data.badges", not(empty())))
                .andExpect(jsonPath("$.data.badges[0].code", is("FAST_PAYER")));
    }

    @Test
    void publicOrderSummaryHtmlRendersBreakdown() throws Exception {
        User owner = createConsentedUser("OrderHost");
        String token = "Bearer " + jwtUtils.generateJwtToken(owner.getEmail());
        Group group = createGroupWithMembers(owner, null);

        MvcResult createRes = mockMvc.perform(post("/api/v1/groups/" + group.getId() + "/orders")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "storeName", "Phuc Long Tra Sua",
                                "shippingSplitMode", "PROPORTIONAL",
                                "deadlineMinutes", 30
                        ))))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode created = objectMapper.readTree(createRes.getResponse().getContentAsString());
        long orderId = created.path("data").path("id").asLong();
        String shareToken = created.path("data").path("shareToken").asText();

        mockMvc.perform(post("/api/v1/orders/" + orderId + "/items")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "itemName", "Tra O Long Sua",
                                "quantity", 1,
                                "unitPrice", 55000,
                                "note", "It da"
                        ))))
                .andExpect(status().isOk());

        // Unauthenticated GET /public/orders/{shareToken}
        mockMvc.perform(get("/public/orders/" + shareToken))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(allOf(
                        containsString("Phuc Long Tra Sua"),
                        containsString("Tra O Long Sua"),
                        containsString("55,000")
                )));
    }

    @Test
    void botCommands_replyInGroupChat() throws Exception {
        User owner = createConsentedUser("BotHost");
        User member = createConsentedUser("BotMember");
        String token = "Bearer " + jwtUtils.generateJwtToken(owner.getEmail());
        Group group = createGroupWithMembers(owner, member);

        mockMvc.perform(post("/api/groups/" + group.getId() + "/messages")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "/help",
                                "clientMessageId", UUID.randomUUID().toString()
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/groups/" + group.getId() + "/messages")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "/sodu",
                                "clientMessageId", UUID.randomUUID().toString()
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/groups/" + group.getId() + "/messages")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages[*].senderName", hasItem("SplitDebt Bot")))
                .andExpect(jsonPath("$.data.messages[*].content", hasItem(containsString("/nhacno"))));
    }

    @Test
    void equalSplitWithOcrItems_persistsItemsAndRendersOnPublicBill() throws Exception {
        User owner = createConsentedUser("OcrHost");
        User member = createConsentedUser("OcrMember");
        String token = "Bearer " + jwtUtils.generateJwtToken(owner.getEmail());
        Group group = createGroupWithMembers(owner, member);

        MvcResult res = mockMvc.perform(post("/api/v1/expenses")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "groupId", group.getId(),
                                "payerId", owner.getId(),
                                "title", "Quan An OCR",
                                "totalAmount", 300000,
                                "expenseDate", LocalDate.now().toString(),
                                "splitType", "EQUAL",
                                "participants", List.of(
                                        Map.of("userId", owner.getId()),
                                        Map.of("userId", member.getId())
                                ),
                                "items", List.of(
                                        Map.of("itemName", "Lau Thai", "quantity", 1, "unitPrice", 250000),
                                        Map.of("itemName", "Tra Dao", "quantity", 1, "unitPrice", 50000)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.items[*].itemName", containsInAnyOrder("Lau Thai", "Tra Dao")))
                .andReturn();

        String shareToken = objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("shareToken").asText();

        mockMvc.perform(get("/public/bills/" + shareToken))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(
                        containsString("Lau Thai"),
                        containsString("Tra Dao")
                )));
    }

    @Test
    void recurringExpenseScheduler_createsExpenseAdvancesDateAndNotifies() {
        User owner = createConsentedUser("RecHost");
        User member = createConsentedUser("RecMember");
        Group group = createGroupWithMembers(owner, member);

        LocalDate today = LocalDate.now();
        RecurringExpense rec = recurringExpenses.save(RecurringExpense.builder()
                .group(group)
                .payer(owner)
                .title("Tien Tro")
                .amount(BigDecimal.valueOf(3000000))
                .dayOfMonth(today.getDayOfMonth())
                .nextRunDate(today)
                .active(true)
                .build());

        int count = recurringExpenseScheduler.runDueRecurringExpenses(today);
        assertTrue(count >= 1);

        RecurringExpense updated = recurringExpenses.findById(rec.getId()).orElseThrow();
        assertTrue(updated.getNextRunDate().isAfter(today));

        boolean hasCreatedExpense = expenses.findByGroupId(group.getId()).stream()
                .anyMatch(e -> e.getTitle().contains("Tien Tro"));
        assertTrue(hasCreatedExpense);
    }

    @Test
    void botNaturalLanguageExpenseAndFundCommands() throws Exception {
        User owner = createConsentedUser("Nguyen Van Hung");
        User member = createConsentedUser("Tran Thi Lan");
        String token = "Bearer " + jwtUtils.generateJwtToken(owner.getEmail());
        Group group = createGroupWithMembers(owner, member);

        // /chi with k shorthand & accent-insensitive @mentions
        mockMvc.perform(post("/api/groups/" + group.getId() + "/messages")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "/chi 240k Lẩu thái @lan @toi",
                                "clientMessageId", UUID.randomUUID().toString()
                        ))))
                .andExpect(status().isCreated());

        // @bot shorthand 1tr5
        mockMvc.perform(post("/api/groups/" + group.getId() + "/messages")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "@bot 1tr5 Tiền phòng",
                                "clientMessageId", UUID.randomUUID().toString()
                        ))))
                .andExpect(status().isCreated());

        // /gopquy command
        mockMvc.perform(post("/api/groups/" + group.getId() + "/messages")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "content", "/gopquy 500k Đợt 1",
                                "clientMessageId", UUID.randomUUID().toString()
                        ))))
                .andExpect(status().isCreated());

        // Lệnh ghi tiền giờ chỉ tạo thẻ chờ xác nhận, chưa ghi dữ liệu
        assertTrue(expenses.findByGroupId(group.getId()).isEmpty());
        var pendingActions = botPendingActions.findAll().stream()
                .filter(a -> a.getGroup().getId().equals(group.getId()))
                .toList();
        assertEquals(3, pendingActions.size());
        for (var action : pendingActions) {
            mockMvc.perform(post("/api/groups/" + group.getId() + "/bot/actions/" + action.getId() + "/confirm")
                            .header("Authorization", token))
                    .andExpect(status().isOk());
        }

        List<com.splitdebt.api.entity.Expense> groupExpenses = expenses.findByGroupId(group.getId());
        assertTrue(groupExpenses.stream().anyMatch(e ->
                e.getTotalAmount().compareTo(BigDecimal.valueOf(240000)) == 0));
        assertTrue(groupExpenses.stream().anyMatch(e ->
                e.getTotalAmount().compareTo(BigDecimal.valueOf(1500000)) == 0));

        mockMvc.perform(get("/api/groups/" + group.getId() + "/messages")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messages[*].content",
                        hasItem(containsString("240,000 đ"))))
                .andExpect(jsonPath("$.data.messages[*].content",
                        hasItem(containsString("1,500,000 đ"))));
    }
}

