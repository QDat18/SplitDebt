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

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kiểm tra khoản chi KHÔNG bị lưu khi chia tiền sai (EX-06, EX-07).
 *
 * Vì sao lớp này KHÔNG có @Transactional:
 * ExpenseServiceImpl.createExpense lưu khoản chi trước rồi mới tính phần chia. Nếu tính chia lỗi,
 * transaction của hàm bị rollback nên CSDL không còn bản ghi. Nhưng trong một lớp test có @Transactional,
 * transaction của service "nhập" vào transaction của test, việc rollback chỉ xảy ra khi test kết thúc,
 * nên ngay sau request vẫn đếm thấy 1 bản ghi → test báo sai. Ở đây mỗi request chạy transaction thật như
 * khi chạy app, nên kết quả phản ánh đúng hành vi thực tế.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ExpenseRollbackNoTxTest {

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

    @Test
    @DisplayName("[EX-06b, EX-07b] Chia phần trăm/số tiền sai → 400 và CSDL không có khoản chi nào")
    void invalidSplitLeavesNoExpense() throws Exception {
        TestFixtures fx = new TestFixtures(users, groups, groupMembers, consentService, legalProperties, passwordEncoder, jwtUtils);
        User an = fx.user("An");
        User binh = fx.user("Bình");
        Group group = fx.group("Rollback", an);
        fx.add(group, binh, GroupRole.MEMBER);

        CreateExpenseRequest percent = TestFixtures.equalExpense(group.getId(), an.getId(), "Sai %", 200_000,
                List.of(an.getId(), binh.getId()));
        percent.setSplitType(SplitType.PERCENT);
        percent.setParticipants(List.of(
                ExpenseParticipantRequest.builder().userId(an.getId()).percentage(new BigDecimal("60")).build(),
                ExpenseParticipantRequest.builder().userId(binh.getId()).percentage(new BigDecimal("30")).build()));

        CreateExpenseRequest amount = TestFixtures.equalExpense(group.getId(), an.getId(), "Sai tiền", 200_000,
                List.of(an.getId(), binh.getId()));
        amount.setSplitType(SplitType.AMOUNT);
        amount.setParticipants(List.of(
                ExpenseParticipantRequest.builder().userId(an.getId()).amount(new BigDecimal("100000")).build(),
                ExpenseParticipantRequest.builder().userId(binh.getId()).amount(new BigDecimal("50000")).build()));

        for (CreateExpenseRequest req : List.of(percent, amount)) {
            mockMvc.perform(post("/api/v1/expenses")
                            .header("Authorization", fx.token(an))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isBadRequest());
        }
        assertEquals(0, expenses.findByGroupId(group.getId()).size());
    }
}
