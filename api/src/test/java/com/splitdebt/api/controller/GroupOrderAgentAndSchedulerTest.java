package com.splitdebt.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.consent.RegisterConsentsDto;
import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.*;
import com.splitdebt.api.repository.*;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.service.*;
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
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
public class GroupOrderAgentAndSchedulerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMemberRepository groupMembers;
    @Autowired private GroupOrderSessionRepository orderSessions;
    @Autowired private GroupOrderItemRepository orderItems;
    @Autowired private GroupFundTransactionRepository fundTxs;
    @Autowired private GroupMessageRepository groupMessages;
    @Autowired private GroupPostRepository groupPosts;
    @Autowired private GroupOrderService groupOrderService;
    @Autowired private GroupOrderScheduler groupOrderScheduler;
    @Autowired private ConsentService consentService;
    @Autowired private LegalProperties legalProperties;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtils jwtUtils;

    @MockBean
    private FcmPushService fcmPushService;

    private User createConsentedUser(String prefix) {
        User u = users.save(User.builder()
                .email(prefix + "-" + UUID.randomUUID() + "@test.local")
                .fullName(prefix)
                .passwordHash(passwordEncoder.encode("secret123"))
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
                .name("Team Trà Sữa")
                .inviteCode("TS" + UUID.randomUUID().toString().substring(0, 6))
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
    void schedulerWarnsMissingMembersAndAutoLocksAtDeadline() {
        User an = createConsentedUser("An");
        User minh = createConsentedUser("Minh");
        Group group = createGroupWithMembers(an, minh);

        var dto = groupOrderService.createSession(
                group.getId(), "Phúc Long", null, ShippingSplitMode.PROPORTIONAL, 3, an.getId()
        );
        groupOrderService.addItem(dto.id(), "Ô long sữa", 1, new BigDecimal("45000"), null, an.getId());

        int warned = groupOrderScheduler.processDeadlines(LocalDateTime.now());
        assertEquals(1, warned);
        assertTrue(orderSessions.findById(dto.id()).orElseThrow().isDeadlineWarningSent());
        assertTrue(groupMessages.findByGroupIdOrderByIdDesc(group.getId(), PageRequest.of(0, 20))
                .stream()
                .anyMatch(m -> m.getContent().contains("@Minh")));

        // Move deadline past now -> auto lock
        GroupOrderSession session = orderSessions.findById(dto.id()).orElseThrow();
        session.setDeadline(LocalDateTime.now().minusMinutes(1));
        orderSessions.saveAndFlush(session);

        int locked = groupOrderScheduler.processDeadlines(LocalDateTime.now());
        assertEquals(1, locked);
        assertEquals(GroupOrderStatus.LOCKED, orderSessions.findById(dto.id()).orElseThrow().getStatus());
    }

    @Test
    void splitDiscountSeparatelyAndPayFromGroupFund() {
        User an = createConsentedUser("An");
        User lan = createConsentedUser("Lan");
        Group group = createGroupWithMembers(an, lan);

        fundTxs.save(GroupFundTransaction.builder()
                .group(group)
                .user(an)
                .createdBy(an)
                .type(GroupFundTransactionType.CONTRIBUTION)
                .amount(new BigDecimal("500000"))
                .note("Góp quỹ")
                .build());

        var dto = groupOrderService.createSession(
                group.getId(), "Cơm tấm", null, ShippingSplitMode.EQUAL, 30, an.getId()
        );
        groupOrderService.addItem(dto.id(), "Cơm sườn", 1, new BigDecimal("60000"), null, an.getId());
        groupOrderService.addItem(dto.id(), "Cơm gà", 1, new BigDecimal("40000"), null, lan.getId());

        @SuppressWarnings("unchecked")
        Map<String, Object> res = (Map<String, Object>) groupOrderService.convertOrder(
                dto.id(),
                new BigDecimal("20000"),
                BigDecimal.ZERO,
                new BigDecimal("20000"),
                ShippingSplitMode.EQUAL,
                ShippingSplitMode.PROPORTIONAL,
                true,
                an.getId()
        );

        assertEquals(Boolean.TRUE, res.get("paidFromFund"));
        assertEquals(GroupOrderStatus.CONVERTED, orderSessions.findById(dto.id()).orElseThrow().getStatus());
        assertTrue(fundTxs.findByGroupIdOrderByCreatedAtDesc(group.getId()).stream()
                .anyMatch(tx -> tx.getType() == GroupFundTransactionType.EXPENSE_PAYOUT
                        && tx.getAmount().compareTo(new BigDecimal("100000")) == 0));
    }

    @Test
    void chatBotAgentOpensOrderAddsItemAndCreatesPoll() throws Exception {
        User an = createConsentedUser("An");
        Group group = createGroupWithMembers(an, null);
        String token = jwtUtils.generateJwtToken(an.getEmail());

        mockMvc.perform(post("/api/groups/{gid}/messages", group.getId())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "clientMessageId", UUID.randomUUID().toString(),
                                "content", "/modon Katinat 25p"
                        ))))
                .andExpect(status().isCreated());

        var openSession = orderSessions.findFirstByGroupIdAndStatusOrderByCreatedAtDesc(
                group.getId(), GroupOrderStatus.OPEN);
        assertTrue(openSession.isPresent());
        assertEquals("Katinat", openSession.get().getStoreName());

        mockMvc.perform(post("/api/groups/{gid}/messages", group.getId())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "clientMessageId", UUID.randomUUID().toString(),
                                "content", "/dat 55k Bơ già dừa non"
                        ))))
                .andExpect(status().isCreated());

        assertTrue(orderItems.findBySessionIdOrderByCreatedAtAsc(openSession.get().getId())
                .stream()
                .anyMatch(i -> i.getItemName().contains("Bơ già dừa non")
                        && i.getUnitPrice().compareTo(new BigDecimal("55000")) == 0));

        mockMvc.perform(post("/api/groups/{gid}/messages", group.getId())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "clientMessageId", UUID.randomUUID().toString(),
                                "content", "/vote Chiều uống gì? | Katinat | Phúc Long"
                        ))))
                .andExpect(status().isCreated());

        assertTrue(groupPosts.findByGroupIdOrderByPinnedDescCreatedAtDesc(group.getId())
                .stream()
                .anyMatch(p -> p.getType() == GroupPostType.POLL && p.getTitle().equals("Chiều uống gì?")));
    }
}

