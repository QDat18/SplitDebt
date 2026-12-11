package com.splitdebt.api.service;

import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.response.ExpenseResponse;
import com.splitdebt.api.entity.Expense;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.repository.ExpenseRepository;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.testing.TestFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** [FIX-21] Danh sách chi tiêu nhóm: khoản vừa tạo đứng đầu, kể cả khi ngày chi cũ hơn. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class ExpenseListOrderTest {

    @Autowired private ExpenseService expenseService;
    @Autowired private ExpenseRepository expenses;
    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMemberRepository groupMembers;
    @Autowired private ConsentService consentService;
    @Autowired private LegalProperties legalProperties;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtils jwtUtils;
    @MockBean private FcmPushService fcmPushService;

    private Expense save(Group g, User payer, String title, LocalDate date) {
        return expenses.save(Expense.builder().group(g).payer(payer).title(title)
                .totalAmount(BigDecimal.valueOf(100_000)).expenseDate(date)
                .shareToken(UUID.randomUUID().toString()).build());
    }

    @Test
    @DisplayName("[FIX-21] Khoản tạo sau nằm trên, kể cả khi ngày chi cũ hơn")
    void newestFirstWithinSameDay() {
        TestFixtures fx = new TestFixtures(users, groups, groupMembers, consentService, legalProperties, passwordEncoder, jwtUtils);
        User an = fx.user("An");
        Group g = fx.group("Nhóm thứ tự", an);
        LocalDate today = LocalDate.now();

        save(g, an, "Cũ hôm qua", today.minusDays(1));
        save(g, an, "Sáng nay", today);
        save(g, an, "Vừa quét hoá đơn (ngày 9 hôm trước)", today.minusDays(9));

        List<String> titles = expenseService.getExpensesByGroupId(g.getId(), an.getId())
                .stream().map(ExpenseResponse::getTitle).toList();
        assertEquals(List.of("Vừa quét hoá đơn (ngày 9 hôm trước)", "Sáng nay", "Cũ hôm qua"), titles);
    }
}
