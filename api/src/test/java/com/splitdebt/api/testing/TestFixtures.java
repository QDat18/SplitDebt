package com.splitdebt.api.testing;

import com.splitdebt.api.config.LegalProperties;
import com.splitdebt.api.dto.consent.RegisterConsentsDto;
import com.splitdebt.api.dto.request.CreateExpenseRequest;
import com.splitdebt.api.dto.request.ExpenseParticipantRequest;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.entity.enums.SplitType;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.security.JwtUtils;
import com.splitdebt.api.service.ConsentService;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Trách nhiệm file: Hàm dựng dữ liệu dùng chung cho các test kiểm thử theo vai trò và kiểm thử đầu vào.
 * Gom về một chỗ để các bảng kiểm thử trong docs/testing dùng cùng một bộ dữ liệu.
 */
public record TestFixtures(
        UserRepository users,
        GroupRepository groups,
        GroupMemberRepository groupMembers,
        ConsentService consentService,
        LegalProperties legalProperties,
        PasswordEncoder passwordEncoder,
        JwtUtils jwtUtils
) {

    public User user(String name) {
        User u = users.save(User.builder()
                .email("t-" + UUID.randomUUID() + "@test.local")
                .fullName(name)
                .passwordHash(passwordEncoder.encode("secret123"))
                .build());
        consentService.recordRegistration(
                u,
                new RegisterConsentsDto(legalProperties.getTermsVersion(), legalProperties.getPrivacyVersion(), true),
                "android",
                "1.0.0");
        return u;
    }

    public Group group(String name, User owner) {
        Group g = groups.save(Group.builder()
                .name(name)
                .inviteCode("T" + UUID.randomUUID().toString().substring(0, 8))
                .owner(owner)
                .build());
        add(g, owner, GroupRole.OWNER);
        return g;
    }

    public void add(Group g, User u, GroupRole role) {
        groupMembers.save(GroupMember.builder()
                .group(g).user(u).role(role).status(GroupMemberStatus.ACTIVE).build());
    }

    public String token(User u) {
        return "Bearer " + jwtUtils.generateJwtToken(u.getEmail());
    }

    /** Khoản chi chia đều, người trả là payer. */
    public static CreateExpenseRequest equalExpense(Long groupId, Long payerId, String title, long amount, List<Long> participantIds) {
        CreateExpenseRequest req = new CreateExpenseRequest();
        req.setGroupId(groupId);
        req.setPayerId(payerId);
        req.setTitle(title);
        req.setTotalAmount(BigDecimal.valueOf(amount));
        req.setExpenseDate(LocalDate.now());
        req.setSplitType(SplitType.EQUAL);
        req.setParticipants(participantIds.stream()
                .map(id -> ExpenseParticipantRequest.builder().userId(id).build())
                .toList());
        return req;
    }
}
