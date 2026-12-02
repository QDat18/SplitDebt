package com.splitdebt.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.consent.RegisterConsentsDto;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupMessageRepository;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.service.ConsentService;
import com.splitdebt.api.service.FcmPushService;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
public class ExpenseConfirmationTest {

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
    private GroupMessageRepository groupMessages;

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
        String email = prefix + "-" + UUID.randomUUID() + "@test.local";
        User user = users.save(User.builder()
                .email(email)
                .fullName(prefix)
                .passwordHash(passwordEncoder.encode("secret123"))
                .build());
        consentService.recordRegistration(
                user,
                new RegisterConsentsDto(
                        legalProperties.getTermsVersion(),
                        legalProperties.getPrivacyVersion(),
                        true
                ),
                "android",
                "1.0.0"
        );
        return user;
    }

    @Test
    void confirmDisputeAndResetOnEditLifecycle() throws Exception {
        User payer = createConsentedUser("Payer");
        User member = createConsentedUser("Member");
        String payerToken = jwtUtils.generateJwtToken(payer.getEmail());
        String memberToken = jwtUtils.generateJwtToken(member.getEmail());

        Group group = groups.save(Group.builder()
                .name("Test Confirm Group")
                .inviteCode("CF" + UUID.randomUUID().toString().substring(0, 6))
                .owner(payer)
                .build());
        groupMembers.save(GroupMember.builder()
                .group(group).user(payer).role(GroupRole.OWNER).status(GroupMemberStatus.ACTIVE).build());
        groupMembers.save(GroupMember.builder()
                .group(group).user(member).role(GroupRole.MEMBER).status(GroupMemberStatus.ACTIVE).build());

        Map<String, Object> createPayload = Map.of(
                "groupId", group.getId(),
                "payerId", payer.getId(),
                "title", "Bun dau",
                "description", "An trua",
                "totalAmount", 200000,
                "expenseDate", LocalDate.now().toString(),
                "splitType", "EQUAL",
                "participants", List.of(
                        Map.of("userId", payer.getId()),
                        Map.of("userId", member.getId())
                )
        );

        MvcResult created = mockMvc.perform(post("/api/v1/expenses")
                        .header("Authorization", "Bearer " + payerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createPayload)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.confirmationStatus", is("PENDING_CONFIRMATION")))
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(created.getResponse().getContentAsString());
        long expenseId = createdJson.path("data").path("id").asLong();

        // Rejecting without comment must return 400
        mockMvc.perform(post("/api/v1/expenses/" + expenseId + "/confirm")
                        .header("Authorization", "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "REJECTED",
                                "comment", "   "
                        ))))
                .andExpect(status().isBadRequest());

        // Rejecting with comment sets DISPUTED
        mockMvc.perform(post("/api/v1/expenses/" + expenseId + "/confirm")
                        .header("Authorization", "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "REJECTED",
                                "comment", "Minh khong uong tra sua"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.confirmationStatus", is("DISPUTED")));

        // Payer edits expense -> resets member approval to PENDING and writes chat log
        Map<String, Object> updatePayload = Map.of(
                "groupId", group.getId(),
                "payerId", payer.getId(),
                "title", "Bun dau",
                "description", "Da bo tra sua",
                "totalAmount", 160000,
                "expenseDate", LocalDate.now().toString(),
                "splitType", "EQUAL",
                "participants", List.of(
                        Map.of("userId", payer.getId()),
                        Map.of("userId", member.getId())
                )
        );

        mockMvc.perform(put("/api/v1/expenses/" + expenseId)
                        .header("Authorization", "Bearer " + payerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updatePayload)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.confirmationStatus", is("PENDING_CONFIRMATION")))
                .andExpect(jsonPath("$.data.editedAt", notNullValue()))
                .andExpect(jsonPath("$.data.totalAmount", is(160000)));

        boolean hasSystemMsg = groupMessages.findBySenderIdOrderByIdAsc(payer.getId()).stream()
                .anyMatch(m -> m.getGroup().getId().equals(group.getId())
                        && m.getContent().contains("đã chỉnh sửa khoản chi"));
        assertTrue(hasSystemMsg);

        // Member approves -> expense becomes CONFIRMED
        mockMvc.perform(post("/api/v1/expenses/" + expenseId + "/confirm")
                        .header("Authorization", "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "APPROVED",
                                "comment", "Ok roi nhe"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.confirmationStatus", is("CONFIRMED")))
                .andExpect(jsonPath("$.data.participants[?(@.userId==" + member.getId() + ")].approvalComment",
                        org.hamcrest.Matchers.hasItem(containsString("Ok roi nhe"))));
    }
}
