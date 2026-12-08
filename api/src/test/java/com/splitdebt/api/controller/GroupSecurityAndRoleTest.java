package com.splitdebt.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.consent.RegisterConsentsDto;
import com.splitdebt.api.dto.request.CreateExpenseRequest;
import com.splitdebt.api.dto.request.ExpenseParticipantRequest;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.entity.enums.ShippingSplitMode;
import com.splitdebt.api.entity.enums.SplitType;
import com.splitdebt.api.repository.*;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.service.*;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
public class GroupSecurityAndRoleTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMemberRepository groupMembers;
    @Autowired private ExpenseService expenseService;
    @Autowired private GroupOrderService groupOrderService;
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
                .name("Nhóm Test Bảo Mật")
                .inviteCode("SC" + UUID.randomUUID().toString().substring(0, 6))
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
    void leaveGroupAndRemoveMemberBlockedWith409WhenOutstandingDebtExists() throws Exception {
        User owner = createConsentedUser("An");
        User debtor = createConsentedUser("Binh");
        Group group = createGroupWithMembers(owner, debtor);

        CreateExpenseRequest req = new CreateExpenseRequest();
        req.setGroupId(group.getId());
        req.setPayerId(owner.getId());
        req.setTitle("Tiền ăn");
        req.setTotalAmount(new BigDecimal("100000"));
        req.setExpenseDate(LocalDate.now());
        req.setSplitType(SplitType.EQUAL);
        ExpenseParticipantRequest p1 = new ExpenseParticipantRequest();
        p1.setUserId(owner.getId());
        ExpenseParticipantRequest p2 = new ExpenseParticipantRequest();
        p2.setUserId(debtor.getId());
        req.setParticipants(List.of(p1, p2));
        expenseService.createExpense(req, owner.getId());

        String ownerToken = jwtUtils.generateJwtToken(owner.getEmail());
        String debtorToken = jwtUtils.generateJwtToken(debtor.getEmail());

        // TC008: debtor tries to leave -> 409 Conflict
        mockMvc.perform(delete("/api/groups/{gid}/members/me", group.getId())
                        .header("Authorization", "Bearer " + debtorToken))
                .andExpect(status().isConflict());

        // Admin/Owner tries to remove debtor with debt -> 409 Conflict
        mockMvc.perform(delete("/api/groups/{gid}/members/{uid}", group.getId(), debtor.getId())
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isConflict());
    }

    @Test
    void publicOrderRequiresShareTokenAndRejectsSequentialOrderId() throws Exception {
        User owner = createConsentedUser("An");
        Group group = createGroupWithMembers(owner, null);

        var dto = groupOrderService.createSession(
                group.getId(), "Highlands", null, ShippingSplitMode.PROPORTIONAL, 30, owner.getId()
        );
        assertNotNull(dto.shareToken());
        assertFalse(dto.shareToken().isBlank());

        // Sequential orderId is rejected (404)
        mockMvc.perform(get("/public/orders/{token}", dto.id()))
                .andExpect(status().isNotFound());

        // Random UUID shareToken succeeds (200)
        mockMvc.perform(get("/public/orders/{token}", dto.shareToken()))
                .andExpect(status().isOk());
    }

    @Test
    void ownerCanPromoteAdminAndTransferOwnershipToLeaveGroup() throws Exception {
        User owner = createConsentedUser("An");
        User member = createConsentedUser("Chi");
        Group group = createGroupWithMembers(owner, member);

        String ownerToken = jwtUtils.generateJwtToken(owner.getEmail());
        String memberToken = jwtUtils.generateJwtToken(member.getEmail());

        // Non-owner cannot change roles -> 403
        mockMvc.perform(put("/api/groups/{gid}/members/{uid}/role", group.getId(), member.getId())
                        .header("Authorization", "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", "ADMIN"))))
                .andDo(org.springframework.test.web.servlet.result.MockMvcResultHandlers.print())
                .andExpect(status().isForbidden());

        // Owner promotes member to ADMIN
        mockMvc.perform(put("/api/groups/{gid}/members/{uid}/role", group.getId(), member.getId())
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", "ADMIN"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role", is("ADMIN")));

        // Owner transfers OWNER to member -> old owner becomes ADMIN and can leave cleanly (no debt)
        mockMvc.perform(put("/api/groups/{gid}/members/{uid}/role", group.getId(), member.getId())
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", "OWNER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.role", is("OWNER")));

        mockMvc.perform(delete("/api/groups/{gid}/members/me", group.getId())
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());

        assertEquals(GroupRole.OWNER, groupMembers.findByGroupIdAndUserId(group.getId(), member.getId())
                .orElseThrow().getRole());
    }
}
