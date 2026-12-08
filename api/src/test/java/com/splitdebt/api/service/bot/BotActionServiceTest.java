package com.splitdebt.api.service.bot;

import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.*;
import com.splitdebt.api.repository.*;
import com.splitdebt.api.service.FcmPushService;
import com.splitdebt.api.service.GroupChatPushService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Các tình huống lỗi của vòng đời hành động bot: hết hạn, thực hiện thất bại, quá hạn hoàn tác. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class BotActionServiceTest {

    @Autowired private BotActionService service;
    @Autowired private UserRepository users;
    @Autowired private GroupRepository groups;
    @Autowired private GroupMemberRepository groupMembers;
    @Autowired private BotPendingActionRepository actions;
    @Autowired private ExpenseRepository expenses;

    @MockBean private FcmPushService fcmPushService;
    @MockBean private GroupChatPushService groupChatPushService;

    private User owner;
    private User other;
    private Group group;

    @BeforeEach
    void setUp() {
        owner = users.save(User.builder().email("o-" + UUID.randomUUID() + "@t.local").fullName("Owner").passwordHash("x").build());
        other = users.save(User.builder().email("m-" + UUID.randomUUID() + "@t.local").fullName("Member").passwordHash("x").build());
        group = groups.save(Group.builder().name("G").inviteCode("G" + UUID.randomUUID().toString().substring(0, 8)).owner(owner).build());
        groupMembers.save(GroupMember.builder().group(group).user(owner).role(GroupRole.OWNER).status(GroupMemberStatus.ACTIVE).build());
        groupMembers.save(GroupMember.builder().group(group).user(other).role(GroupRole.MEMBER).status(GroupMemberStatus.ACTIVE).build());
    }

    @AfterEach
    void resetClock() {
        service.setClock(Clock.systemDefaultZone());
    }

    private Long proposeExpense(List<Long> participants) {
        BotReply reply = service.propose(new BotContext(group, owner, 1L, false), BotActionType.CREATE_EXPENSE,
                new BotActionService.ExpensePayload(new BigDecimal("100000"), "Cafe", owner.getId(), participants),
                "Tạo khoản chi?", List.of());
        return reply.card().actionId();
    }

    @Test
    void expiredProposalCannotBeConfirmed() {
        Long id = proposeExpense(List.of(owner.getId(), other.getId()));
        service.setClock(Clock.offset(Clock.systemDefaultZone(), Duration.ofMinutes(11)));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.confirm(group.getId(), id, owner.getId()));
        assertTrue(ex.getMessage().contains("hết hạn"));
        assertEquals(BotActionStatus.EXPIRED, actions.findById(id).orElseThrow().getStatus());
    }

    @Test
    void failedExecutionIsRecordedAndCreatesNothing() {
        User outsider = users.save(User.builder().email("x-" + UUID.randomUUID() + "@t.local").fullName("Outsider").passwordHash("x").build());
        Long id = proposeExpense(List.of(owner.getId(), outsider.getId()));
        long before = expenses.count();
        assertThrows(RuntimeException.class, () -> service.confirm(group.getId(), id, owner.getId()));
        assertEquals(before, expenses.count());
    }

    @Test
    void undoWindowIsEnforced() {
        Long id = proposeExpense(List.of(owner.getId(), other.getId()));
        service.confirm(group.getId(), id, owner.getId());
        service.setClock(Clock.offset(Clock.systemDefaultZone(), Duration.ofMinutes(11)));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.undo(group.getId(), id, owner.getId()));
        assertTrue(ex.getMessage().contains("phút"));
        assertEquals(BotActionStatus.CONFIRMED, actions.findById(id).orElseThrow().getStatus());
    }

    @Test
    void dtoShowsUndoDeadlineOnlyWhenConfirmed() {
        Long id = proposeExpense(List.of(owner.getId(), other.getId()));
        assertNull(service.toDto(actions.findById(id).orElseThrow()).undoableUntil());
        var dto = service.confirm(group.getId(), id, owner.getId());
        assertEquals("CONFIRMED", dto.status());
        assertNotNull(dto.undoableUntil());
    }
}
