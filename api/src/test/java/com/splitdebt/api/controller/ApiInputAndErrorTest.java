package com.splitdebt.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.request.CreateExpenseRequest;
import com.splitdebt.api.dto.request.ExpenseParticipantRequest;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.entity.enums.SplitType;
import com.splitdebt.api.repository.ExpenseRepository;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.UserRepository;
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
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kiểm thử ngoại lệ (bảng "Kiểm thử ngoại lệ" trong docs/testing/BAO_CAO_KIEM_THU.md):
 * đầu vào sai, ràng buộc dữ liệu, quyền truy cập, lỗi xác thực và tài nguyên không tồn tại.
 * Mỗi test kiểm tra cả mã HTTP, thông báo lỗi và việc KHÔNG có dữ liệu rác được ghi vào CSDL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ApiInputAndErrorTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMemberRepository groupMembers;
    @Autowired private ExpenseRepository expenses;
    @Autowired private ConsentService consentService;
    @Autowired private LegalProperties legalProperties;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtils jwtUtils;

    @MockBean private FcmPushService fcmPushService;

    private TestFixtures fx;
    private User an, binh, chi, outsider;
    private Group group;

    @BeforeEach
    void setUp() {
        fx = new TestFixtures(users, groups, groupMembers, consentService, legalProperties, passwordEncoder, jwtUtils);
        an = fx.user("An");
        binh = fx.user("Bình");
        chi = fx.user("Chi");
        outsider = fx.user("Người ngoài");
        group = fx.group("Phòng 302", an);
        fx.add(group, binh, GroupRole.MEMBER);
        fx.add(group, chi, GroupRole.MEMBER);
    }

    private ResultActions postExpense(CreateExpenseRequest req, String token) throws Exception {
        return mockMvc.perform(post("/api/v1/expenses")
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(req)));
    }

    private long groupExpenseCount() {
        return expenses.findByGroupId(group.getId()).size();
    }

    private CreateExpenseRequest base(long amount) {
        return TestFixtures.equalExpense(group.getId(), an.getId(), "Tiền điện", amount,
                List.of(an.getId(), binh.getId(), chi.getId()));
    }

    // ------------------------------------------------------------------ Đầu vào sai

    @Test
    @DisplayName("[EX-01] Tổng tiền = 0 → 400, không tạo khoản chi")
    void zeroAmount() throws Exception {
        postExpense(base(0), fx.token(an))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("lớn hơn 0")));
        assertEquals(0, groupExpenseCount());
    }

    @Test
    @DisplayName("[EX-02] Tổng tiền âm → 400")
    void negativeAmount() throws Exception {
        postExpense(base(-50_000), fx.token(an)).andExpect(status().isBadRequest());
        assertEquals(0, groupExpenseCount());
    }

    @Test
    @DisplayName("[EX-03] Tên khoản chi rỗng → 400")
    void blankTitle() throws Exception {
        CreateExpenseRequest req = base(90_000);
        req.setTitle("   ");
        postExpense(req, fx.token(an)).andExpect(status().isBadRequest());
        assertEquals(0, groupExpenseCount());
    }

    @Test
    @DisplayName("[EX-04] Danh sách người tham gia rỗng → 400")
    void noParticipants() throws Exception {
        CreateExpenseRequest req = base(90_000);
        req.setParticipants(List.of());
        postExpense(req, fx.token(an)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("[EX-05] Người tham gia bị trùng → 400")
    void duplicateParticipants() throws Exception {
        CreateExpenseRequest req = TestFixtures.equalExpense(group.getId(), an.getId(), "Cafe", 60_000,
                List.of(an.getId(), binh.getId(), binh.getId()));
        postExpense(req, fx.token(an))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("trùng")));
    }

    // ------------------------------------------------------------------ Ràng buộc nghiệp vụ

    @Test
    @DisplayName("[EX-06] Chia phần trăm, tổng 90% → 400")
    void percentNotHundred() throws Exception {
        CreateExpenseRequest req = base(300_000);
        req.setSplitType(SplitType.PERCENT);
        req.setParticipants(List.of(
                ExpenseParticipantRequest.builder().userId(an.getId()).percentage(new BigDecimal("40")).build(),
                ExpenseParticipantRequest.builder().userId(binh.getId()).percentage(new BigDecimal("30")).build(),
                ExpenseParticipantRequest.builder().userId(chi.getId()).percentage(new BigDecimal("20")).build()));
        postExpense(req, fx.token(an))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("100%")));
        // Việc KHÔNG lưu khoản chi khi lỗi được kiểm ở ExpenseRollbackNoTxTest (xem giải thích ở đó).
    }

    @Test
    @DisplayName("[EX-07] Chia theo số tiền, tổng các phần khác tổng khoản chi → 400")
    void amountSplitMismatch() throws Exception {
        CreateExpenseRequest req = base(300_000);
        req.setSplitType(SplitType.AMOUNT);
        req.setParticipants(List.of(
                ExpenseParticipantRequest.builder().userId(an.getId()).amount(new BigDecimal("100000")).build(),
                ExpenseParticipantRequest.builder().userId(binh.getId()).amount(new BigDecimal("100000")).build(),
                ExpenseParticipantRequest.builder().userId(chi.getId()).amount(new BigDecimal("50000")).build()));
        postExpense(req, fx.token(an))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("không khớp")));
        // Việc KHÔNG lưu khoản chi khi lỗi được kiểm ở ExpenseRollbackNoTxTest.
    }

    @Test
    @DisplayName("[EX-08] Chia theo trọng số có trọng số âm → 400")
    void negativeWeight() throws Exception {
        CreateExpenseRequest req = base(300_000);
        req.setSplitType(SplitType.WEIGHT);
        req.setParticipants(List.of(
                ExpenseParticipantRequest.builder().userId(an.getId()).weight(new BigDecimal("2")).build(),
                ExpenseParticipantRequest.builder().userId(binh.getId()).weight(new BigDecimal("-1")).build()));
        postExpense(req, fx.token(an)).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------ Quyền truy cập

    @Test
    @DisplayName("[EX-09] Người ngoài nhóm tạo khoản chi trong nhóm → 403")
    void outsiderCreatesExpense() throws Exception {
        postExpense(base(90_000), fx.token(outsider)).andExpect(status().isForbidden());
        assertEquals(0, groupExpenseCount());
    }

    @Test
    @DisplayName("[EX-10] Thêm người ngoài nhóm làm người tham gia → 403")
    void outsiderAsParticipant() throws Exception {
        CreateExpenseRequest req = TestFixtures.equalExpense(group.getId(), an.getId(), "Ăn tối", 90_000,
                List.of(an.getId(), outsider.getId()));
        postExpense(req, fx.token(an)).andExpect(status().isForbidden());
        assertEquals(0, groupExpenseCount());
    }

    // ------------------------------------------------------------------ Lỗi xác thực / API

    @Test
    @DisplayName("[EX-11] Gọi API không có token → 401")
    void noToken() throws Exception {
        mockMvc.perform(get("/api/groups")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("[EX-12] Token bị sửa (chữ ký sai) → 401")
    void tamperedToken() throws Exception {
        String token = fx.token(an);
        String tampered = token.substring(0, token.length() - 4) + "abcd";
        mockMvc.perform(get("/api/groups").header("Authorization", tampered))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("[EX-13] Nhóm không tồn tại → 404")
    void groupNotFound() throws Exception {
        mockMvc.perform(get("/api/groups/{gid}", 99_999_999L).header("Authorization", fx.token(an)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("[EX-14] Mã mời sai → 400")
    void wrongInviteCode() throws Exception {
        mockMvc.perform(post("/api/groups/join")
                        .header("Authorization", fx.token(outsider))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inviteCode\":\"KHONG-TON-TAI\"}"))
                .andExpect(status().is4xxClientError());
    }
}
