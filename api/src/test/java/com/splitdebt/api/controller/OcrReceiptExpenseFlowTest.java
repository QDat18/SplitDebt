package com.splitdebt.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.service.ConsentService;
import com.splitdebt.api.service.FcmPushService;
import com.splitdebt.api.testing.TestFixtures;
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

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tái hiện lỗi "quét OCR, lưu khoản chi nhưng không thấy ở tab Chi tiêu" với đúng payload app gửi
 * sau khi quét hoá đơn Mỳ cay Seoul Won (6 món, 336.000đ, ngày 01/12, chia theo món).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class OcrReceiptExpenseFlowTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMemberRepository groupMembers;
    @Autowired private ConsentService consentService;
    @Autowired private LegalProperties legalProperties;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtils jwtUtils;
    @MockBean private FcmPushService fcmPushService;

    private JsonNode body(String s) throws Exception {
        return objectMapper.readTree(s);
    }

    @Test
    @DisplayName("[FIX-30] Khoản chi từ hoá đơn (ngày cũ hơn) lưu thành công và đứng ĐẦU tab Chi tiêu")
    void ocrItemSplitExpenseIsSavedAndListedFirst() throws Exception {
        TestFixtures fx = new TestFixtures(users, groups, groupMembers, consentService, legalProperties, passwordEncoder, jwtUtils);
        User khiem = fx.user("Hoang Gia Khiem");
        User duy = fx.user("Nguyễn Quang Duy");
        Group g = fx.group("Ninh Bình", khiem);
        fx.add(g, duy, GroupRole.MEMBER);
        LocalDate today = LocalDate.now();

        // Các khoản tạo trước đó, ngày chi gần hơn ngày trên hoá đơn
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/v1/expenses").header("Authorization", fx.token(khiem))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "groupId", g.getId(), "payerId", khiem.getId(), "title", "Khoản " + i,
                                    "totalAmount", 200000, "expenseDate", today.minusDays(i % 2).toString(),
                                    "splitType", "EQUAL",
                                    "participants", List.of(Map.of("userId", khiem.getId()), Map.of("userId", duy.getId()))))))
                    .andExpect(status().isCreated());
        }

        // Payload y như create_expense_screen gửi sau khi quét hoá đơn (chế độ chia theo món)
        Object[][] items = {
                {"Mỳ kim chi bò", 54000}, {"Mỳ kim chi bò Mỹ cuốn nấm", 57000}, {"Mỳ thêm (món thêm mì) x3", 72000},
                {"Mỳ kim chi bò", 54000}, {"Mỳ lẩu thái bò Mỹ nấm trứng", 63000}, {"Coca Cola x2", 36000}};
        List<Map<String, Object>> itemPayload = new ArrayList<>();
        for (Object[] it : items) {
            itemPayload.add(Map.of("itemName", it[0], "quantity", 1, "unitPrice", it[1],
                    "participants", List.of(Map.of("userId", khiem.getId()), Map.of("userId", duy.getId()))));
        }
        LocalDate receiptDate = today.minusDays(9);
        String created = mockMvc.perform(post("/api/v1/expenses").header("Authorization", fx.token(khiem))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "groupId", g.getId(), "payerId", khiem.getId(), "title", "Mỳ cay Seoul Won",
                                "description", "", "totalAmount", 336000, "expenseDate", receiptDate.toString(),
                                "splitType", "ITEM",
                                "participants", List.of(
                                        Map.of("userId", khiem.getId(), "amount", 168000, "percentage", 0, "weight", 1),
                                        Map.of("userId", duy.getId(), "amount", 168000, "percentage", 0, "weight", 1)),
                                "items", itemPayload))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        long newId = body(created).path("data").path("id").asLong();
        assertTrue(newId > 0, "Khoản chi từ hoá đơn phải được lưu");

        String list = mockMvc.perform(get("/api/v1/expenses/group/{id}", g.getId())
                        .header("Authorization", fx.token(khiem)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode data = body(list).path("data");
        assertEquals(6, data.size());
        assertEquals(newId, data.get(0).path("id").asLong(),
                "Khoản vừa lưu phải nằm đầu danh sách dù ngày trên hoá đơn cũ hơn");
        assertEquals("Mỳ cay Seoul Won", data.get(0).path("title").asText());
        assertEquals(receiptDate.toString(), data.get(0).path("expenseDate").asText(),
                "Vẫn giữ đúng ngày trên hoá đơn");
    }
}
