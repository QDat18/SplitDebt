package com.splitdebt.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.entity.Expense;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.ExpenseConfirmationStatus;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.repository.ExpenseRepository;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.service.ConsentService;
import com.splitdebt.api.service.FcmPushService;
import com.splitdebt.api.testing.TestFixtures;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phân trang tab "Chi tiêu": GET /api/v1/expenses/group/{id}/page. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ExpensePageTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMemberRepository groupMembers;
    @Autowired private ExpenseRepository expenses;
    @Autowired private jakarta.persistence.EntityManager entityManager;
    @Autowired private ConsentService consentService;
    @Autowired private LegalProperties legalProperties;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtils jwtUtils;
    @MockBean private FcmPushService fcmPushService;

    private TestFixtures fx;
    private User khiem, duy, outsider;
    private Group group;
    private final List<Long> createdIds = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        fx = new TestFixtures(users, groups, groupMembers, consentService, legalProperties, passwordEncoder, jwtUtils);
        khiem = fx.user("Khiêm");
        duy = fx.user("Duy");
        outsider = fx.user("Người ngoài");
        group = fx.group("Nhóm phân trang", khiem);
        fx.add(group, duy, GroupRole.MEMBER);
        // 25 khoản, mỗi khoản 10.000đ × i, ngày chi xen kẽ để chắc chắn sắp theo thời điểm tạo
        for (int i = 1; i <= 25; i++) {
            var req = TestFixtures.equalExpense(group.getId(), khiem.getId(), "Khoản " + i, 10_000L * i,
                    List.of(khiem.getId(), duy.getId()));
            req.setExpenseDate(LocalDate.now().minusDays(i % 7));
            String res = mockMvc.perform(post("/api/v1/expenses").header("Authorization", fx.token(khiem))
                            .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(req)))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            createdIds.add(objectMapper.readTree(res).path("data").path("id").asLong());
        }
    }

    private JsonNode page(User u, String query) throws Exception {
        String res = mockMvc.perform(get("/api/v1/expenses/group/{id}/page" + query, group.getId())
                        .header("Authorization", fx.token(u)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(res).path("data");
    }

    @Test
    @DisplayName("[PG-01] 25 khoản, trang 10: trang 0 có 10 khoản mới nhất, còn trang sau; tổng tiền tính cả nhóm")
    void firstPage() throws Exception {
        JsonNode d = page(khiem, "?page=0&size=10");
        assertEquals(10, d.path("items").size());
        assertEquals(25, d.path("totalElements").asLong());
        assertTrue(d.path("hasMore").asBoolean());
        assertEquals("Khoản 25", d.path("items").get(0).path("title").asText(), "Khoản mới thêm đứng đầu");
        assertEquals("Khoản 16", d.path("items").get(9).path("title").asText());
        // 10.000 × (1+…+25) = 3.250.000
        assertEquals(0, new java.math.BigDecimal("3250000").compareTo(d.path("groupTotalAmount").decimalValue()));
        assertEquals(25, d.path("groupExpenseCount").asLong());
    }

    @Test
    @DisplayName("[PG-02] Trang cuối có 5 khoản, hết trang; ghép 3 trang không trùng, không thiếu")
    void lastPageAndNoDuplicates() throws Exception {
        List<Long> seen = new ArrayList<>();
        for (int p = 0; p < 3; p++) {
            JsonNode d = page(khiem, "?page=" + p + "&size=10");
            d.path("items").forEach(e -> seen.add(e.path("id").asLong()));
            if (p == 2) {
                assertEquals(5, d.path("items").size());
                assertFalse(d.path("hasMore").asBoolean());
            }
        }
        assertEquals(25, seen.size());
        assertEquals(25, seen.stream().distinct().count());
        assertTrue(seen.containsAll(createdIds));
    }

    @Test
    @DisplayName("[PG-03] Lọc 'Chờ tôi duyệt' và 'Cần xem lại' trên server, đếm đúng")
    void filters() throws Exception {
        assertEquals(25, page(duy, "?filter=PENDING_ME&size=10").path("totalElements").asLong(),
                "Duy chưa duyệt khoản nào");
        assertEquals(0, page(khiem, "?filter=PENDING_ME").path("totalElements").asLong(),
                "Người trả tự được tính là đã duyệt");

        Expense e = expenses.findById(createdIds.get(3)).orElseThrow();
        e.setConfirmationStatus(ExpenseConfirmationStatus.DISPUTED);
        expenses.save(e);
        JsonNode disputed = page(khiem, "?filter=DISPUTED");
        assertEquals(1, disputed.path("totalElements").asLong());
        assertEquals(createdIds.get(3), disputed.path("items").get(0).path("id").asLong());
        assertEquals(25, disputed.path("groupExpenseCount").asLong(), "Tổng nhóm không phụ thuộc bộ lọc");
    }

    @Test
    @DisplayName("[PG-04] Người ngoài nhóm → 403; bộ lọc sai → 400; size quá lớn bị giới hạn 50")
    void guards() throws Exception {
        mockMvc.perform(get("/api/v1/expenses/group/{id}/page", group.getId())
                        .header("Authorization", fx.token(outsider)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/expenses/group/{id}/page?filter=ABC", group.getId())
                        .header("Authorization", fx.token(khiem)))
                .andExpect(status().isBadRequest());
        assertEquals(50, page(khiem, "?size=500").path("size").asInt());
        assertEquals(0, page(khiem, "?page=-3").path("page").asInt());
    }

    @Test
    @DisplayName("[PG-05] Trang 20 khoan khong bi N+1 query (batch participants + items)")
    void batchLoadingKeepsSqlCountConstantAndFast() throws Exception {
        entityManager.flush();
        entityManager.clear();

        SessionFactory sf = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class);
        Statistics stats = sf.getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();

        long startNs = System.nanoTime();
        JsonNode p0 = page(khiem, "?page=0&size=20");
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
        long sqlCount = stats.getPrepareStatementCount();

        System.out.printf("EXPENSE_PAGE_BENCHMARK items=%d sqlCount=%d elapsedMs=%d%n",
                p0.path("items").size(), sqlCount, elapsedMs);

        assertEquals(20, p0.path("items").size());
        assertTrue(sqlCount <= 12, "Expected <= 12 SQL statements for 20 items, got " + sqlCount);
    }
}
