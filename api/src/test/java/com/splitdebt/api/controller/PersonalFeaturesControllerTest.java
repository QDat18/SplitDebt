package com.splitdebt.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.consent.RegisterConsentsDto;
import com.splitdebt.api.entity.User;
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

import java.time.YearMonth;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
public class PersonalFeaturesControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository users;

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

    @Test
    void personalExpenseUpdatesMonthlyBudgetAndQuickIouLifecycle() throws Exception {
        User user = createConsentedUser("PersonalUser");
        User other = createConsentedUser("OtherUser");
        String token = "Bearer " + jwtUtils.generateJwtToken(user.getEmail());
        String otherToken = "Bearer " + jwtUtils.generateJwtToken(other.getEmail());
        String month = YearMonth.now().toString();

        // Set budget limit 100k
        mockMvc.perform(put("/api/v1/budgets")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "month", month,
                                "limitAmount", 100000
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.limitAmount", is(100000)));

        // Add personal expense 85k -> budget WARNING_80
        MvcResult peRes = mockMvc.perform(post("/api/v1/personal-expenses")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "title", "Ca phe & do xang",
                                "categoryName", "Cá nhân",
                                "amount", 85000
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long peId = objectMapper.readTree(peRes.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        mockMvc.perform(get("/api/v1/budgets?month=" + month)
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.personalSpent", is(85000)))
                .andExpect(jsonPath("$.data.alertLevel", is("WARNING_80")));

        // Other user cannot delete personal expense
        mockMvc.perform(delete("/api/v1/personal-expenses/" + peId)
                        .header("Authorization", otherToken))
                .andExpect(status().isForbidden());

        // Create Quick IOU (LEND 200k) and settle it
        MvcResult iouRes = mockMvc.perform(post("/api/v1/ious")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "counterpartyName", "Minh",
                                "direction", "LEND",
                                "amount", 200000,
                                "note", "Cho muon di choi"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        long iouId = objectMapper.readTree(iouRes.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        mockMvc.perform(get("/api/v1/ious")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalToReceive", is(200000)));

        mockMvc.perform(post("/api/v1/ious/" + iouId + "/settle")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.settled", is(true)));

        mockMvc.perform(get("/api/v1/ious")
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalToReceive", is(0)));
    }
}

