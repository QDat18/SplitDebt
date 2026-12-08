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
import com.splitdebt.api.repository.*;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
public class GroupBoardControllerTest {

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
    private NotificationRepository notifications;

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
                .name("Lớp CNTT")
                .inviteCode("CL" + UUID.randomUUID().toString().substring(0, 6))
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
    void announcementCreatesNotificationChatSummaryAndSupportsAckCommentsPin() throws Exception {
        User owner = createConsentedUser("An");
        User member = createConsentedUser("Binh");
        Group group = createGroupWithMembers(owner, member);
        String ownerToken = jwtUtils.generateJwtToken(owner.getEmail());
        String memberToken = jwtUtils.generateJwtToken(member.getEmail());

        MvcResult created = mockMvc.perform(post("/api/v1/groups/{id}/board", group.getId())
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "type", "ANNOUNCEMENT",
                                "title", "Chốt lịch đi Đà Lạt",
                                "content", "Mọi người xem kỹ lịch trình và thả đồng ý nhé",
                                "pinned", true
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.type", is("ANNOUNCEMENT")))
                .andExpect(jsonPath("$.data.pinned", is(true)))
                .andReturn();

        long postId = objectMapper.readTree(created.getResponse().getContentAsString())
                .get("data").get("id").asLong();

        // Notification created for member (not author)
        assertTrue(notifications.findAll().stream()
                .anyMatch(n -> n.getUser().getId().equals(member.getId())
                        && "GROUP_BOARD_POST".equals(n.getType())));

        // Summary posted to Group Chat
        assertTrue(groupMessages.findByGroupIdOrderByIdDesc(
                        group.getId(),
                        org.springframework.data.domain.PageRequest.of(0, 20)
                ).stream()
                .anyMatch(m -> m.getContent().contains("Chốt lịch đi Đà Lạt")));

        // Member acknowledges and comments
        mockMvc.perform(post("/api/v1/groups/{id}/board/{pid}/ack", group.getId(), postId)
                        .header("Authorization", "Bearer " + memberToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ackCount", is(1)))
                .andExpect(jsonPath("$.data.ackedByMe", is(true)));

        mockMvc.perform(post("/api/v1/groups/{id}/board/{pid}/comments", group.getId(), postId)
                        .header("Authorization", "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("content", "Mình đồng ý đi thứ 6!"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.comments", hasSize(1)))
                .andExpect(jsonPath("$.data.comments[0].content", is("Mình đồng ý đi thứ 6!")));
    }

    @Test
    void pollVotingAnonymousAddOptionAndCloseDeleteFlow() throws Exception {
        User owner = createConsentedUser("An");
        User member = createConsentedUser("Chi");
        Group group = createGroupWithMembers(owner, member);
        String ownerToken = jwtUtils.generateJwtToken(owner.getEmail());
        String memberToken = jwtUtils.generateJwtToken(member.getEmail());

        MvcResult created = mockMvc.perform(post("/api/v1/groups/{id}/board", group.getId())
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "type", "POLL",
                                "title", "Cuối tuần ăn gì?",
                                "allowMultiple", false,
                                "anonymous", true,
                                "allowAddOption", true,
                                "options", List.of("Lẩu Thái", "Nướng BBQ")
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.options", hasSize(2)))
                .andReturn();

        JsonNode data = objectMapper.readTree(created.getResponse().getContentAsString()).get("data");
        long postId = data.get("id").asLong();
        long opt1Id = data.get("options").get(0).get("id").asLong();
        long opt2Id = data.get("options").get(1).get("id").asLong();

        // Member votes option 1, then switches to option 2 (single choice)
        mockMvc.perform(post("/api/v1/groups/{id}/board/{pid}/vote", group.getId(), postId)
                        .header("Authorization", "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("optionIds", List.of(opt1Id)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalVoters", is(1)));

        mockMvc.perform(post("/api/v1/groups/{id}/board/{pid}/vote", group.getId(), postId)
                        .header("Authorization", "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("optionIds", List.of(opt2Id)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.options[0].voteCount", is(0)))
                .andExpect(jsonPath("$.data.options[1].voteCount", is(1)))
                .andExpect(jsonPath("$.data.options[1].voters", empty()));

        // Member adds a 3rd option
        mockMvc.perform(post("/api/v1/groups/{id}/board/{pid}/options", group.getId(), postId)
                        .header("Authorization", "Bearer " + memberToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("text", "Ốc đêm"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.options", hasSize(3)));

        // Owner closes poll -> voting blocked
        mockMvc.perform(patch("/api/v1/groups/{id}/board/{pid}/close", group.getId(), postId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.closed", is(true)));

        // Owner deletes poll
        mockMvc.perform(delete("/api/v1/groups/{id}/board/{pid}", group.getId(), postId)
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/groups/{id}/board", group.getId())
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", empty()));
    }
}
