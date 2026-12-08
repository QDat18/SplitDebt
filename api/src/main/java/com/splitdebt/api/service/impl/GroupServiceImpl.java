/**
 * Trách nhiệm file: Triển khai nghiệp vụ Group Service Impl, điều phối repository, phân quyền và các quy tắc dữ liệu liên quan.
 */

package com.splitdebt.api.service.impl;

import com.splitdebt.api.dto.AddMemberRequestDto;
import com.splitdebt.api.dto.GroupMemberResponseDto;
import com.splitdebt.api.dto.GroupRequestDto;
import com.splitdebt.api.dto.GroupResponseDto;
import com.splitdebt.api.entity.Group;
import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.exception.GroupNotFoundException;
import com.splitdebt.api.exception.GroupPermissionException;
import com.splitdebt.api.exception.MemberAlreadyExistsException;
import com.splitdebt.api.exception.OutstandingBalanceException;
import com.splitdebt.api.exception.UserNotFoundException;
import com.splitdebt.api.repository.GroupMemberRepository;
import com.splitdebt.api.repository.GroupRepository;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.GroupAccessService;
import com.splitdebt.api.service.GroupService;
import com.splitdebt.api.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class GroupServiceImpl implements GroupService {

    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final UserRepository userRepository;
    private final com.splitdebt.api.service.DebtCalculationService debtCalculationService;
    private final GroupAccessService groupAccessService;
    private final com.splitdebt.api.repository.GroupMessageRepository groupMessageRepository;
    private final NotificationService notificationService;

    @Override
    @Transactional
    public GroupResponseDto createGroup(GroupRequestDto request, Long currentUserId) {
        if (request.getName() == null || request.getName().isBlank() || request.getName().trim().length() > 150) {
            throw new IllegalArgumentException("Tên nhóm phải có từ 1 đến 150 ký tự");
        }
        if (request.getDescription() != null && request.getDescription().codePointCount(0, request.getDescription().length()) > 500) {
            throw new IllegalArgumentException("Mô tả nhóm tối đa 500 ký tự");
        }
        User currentUser = requireUser(currentUserId);

        Group group = Group.builder()
                .name(request.getName().trim())
                .description(request.getDescription())
                .owner(currentUser)
                .inviteCode(java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 20))
                .build();

        Group savedGroup = groupRepository.save(group);

        GroupMember ownerMember = GroupMember.builder()
                .group(savedGroup)
                .user(currentUser)
                .role(GroupRole.OWNER)
                .build();

        groupMemberRepository.save(ownerMember);

        return mapToGroupResponseDto(savedGroup, GroupRole.OWNER, 1);
    }

    @Override
    @Transactional(readOnly = true)
    public GroupResponseDto getGroupDetails(Long groupId, Long currentUserId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Group not found with ID: " + groupId));

        GroupMember currentMember = groupMemberRepository.findByGroupIdAndUserId(groupId, currentUserId)
                .orElseThrow(() -> new GroupPermissionException("You are not a member of this group"));

        int memberCount = groupMemberRepository.countByGroupId(groupId);
        Long lastReadId = currentMember.getLastReadMessageId() != null ? currentMember.getLastReadMessageId() : 0L;
        int unreadCount = (int) groupMessageRepository.countUnread(groupId, lastReadId, currentUserId);

        return mapToGroupResponseDto(group, currentMember.getRole(), memberCount, null, unreadCount);
    }

    @Override
    @Transactional
    public GroupResponseDto updateGroup(Long groupId, GroupRequestDto request, Long currentUserId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Group not found with ID: " + groupId));

        groupAccessService.requireAdmin(groupId, currentUserId);
        GroupMember currentMember = groupMemberRepository.findByGroupIdAndUserId(groupId, currentUserId)
                .orElseThrow(() -> new GroupPermissionException("You are not a member of this group"));

        if (request.getName() != null && !request.getName().isBlank()) {
            if (request.getName().trim().length() > 150) throw new IllegalArgumentException("Tên nhóm tối đa 150 ký tự");
            group.setName(request.getName().trim());
        }
        if (request.getDescription() != null) {
            if (request.getDescription().codePointCount(0, request.getDescription().length()) > 500) {
                throw new IllegalArgumentException("Mô tả nhóm tối đa 500 ký tự");
            }
            group.setDescription(request.getDescription());
        }

        Group updatedGroup = groupRepository.save(group);
        int memberCount = groupMemberRepository.countByGroupId(groupId);
        Long lastReadId = currentMember.getLastReadMessageId() != null ? currentMember.getLastReadMessageId() : 0L;
        int unreadCount = (int) groupMessageRepository.countUnread(groupId, lastReadId, currentUserId);

        return mapToGroupResponseDto(updatedGroup, currentMember.getRole(), memberCount, null, unreadCount);
    }

    @Override
    @Transactional
    public void deleteGroup(Long groupId, Long currentUserId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Group not found with ID: " + groupId));

        groupAccessService.requireAdmin(groupId, currentUserId);

        groupMessageRepository.deleteByGroupId(groupId);

        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        groupMemberRepository.deleteAll(members);
        groupRepository.delete(group);
    }

    @Override
    @Transactional(readOnly = true)
    public List<GroupResponseDto> getUserGroups(Long currentUserId) {
        requireUser(currentUserId);

        List<GroupMember> userMemberships = groupMemberRepository.findByUserId(currentUserId);
        if (userMemberships.isEmpty()) {
            return java.util.Collections.emptyList();
        }

        List<Long> groupIds = userMemberships.stream()
                .map(m -> m.getGroup().getId())
                .distinct()
                .collect(Collectors.toList());

        java.util.Map<Long, Integer> memberCounts = new java.util.HashMap<>();
        try {
            List<Object[]> counts = groupMemberRepository.countMembersByGroupIds(groupIds);
            for (Object[] row : counts) {
                Long gId = (Long) row[0];
                int c = ((Number) row[1]).intValue();
                memberCounts.put(gId, c);
            }
        } catch (Exception ignored) {}

        return userMemberships.stream().map(membership -> {
            Group group = membership.getGroup();
            int count = memberCounts.getOrDefault(group.getId(), 1);
            java.math.BigDecimal userBalance = java.math.BigDecimal.ZERO;
            try {
                var snapshot = debtCalculationService.calculate(group.getId());
                if (snapshot != null && snapshot.netBalances() != null) {
                    userBalance = snapshot.netBalances().stream()
                            .filter(nb -> java.util.Objects.equals(nb.userId(), currentUserId))
                            .map(com.splitdebt.api.dto.settlement.NetBalanceDto::netBalance)
                            .findFirst()
                            .orElse(java.math.BigDecimal.ZERO);
                }
            } catch (Exception e) {
                // Fallback to ZERO
            }
            Long lastReadId = membership.getLastReadMessageId() != null ? membership.getLastReadMessageId() : 0L;
            int unreadCount = (int) groupMessageRepository.countUnread(group.getId(), lastReadId, currentUserId);
            return mapToGroupResponseDto(group, membership.getRole(), count, userBalance, unreadCount);
        }).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public GroupMemberResponseDto addGroupMember(Long groupId, AddMemberRequestDto request, Long currentUserId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Group not found with ID: " + groupId));

        groupAccessService.requireAdmin(groupId, currentUserId);
        GroupMember currentMember = groupMemberRepository.findByGroupIdAndUserId(groupId, currentUserId)
                .orElseThrow(() -> new GroupPermissionException("You are not a member of this group"));

        User targetUser;
        if (request.getUserId() != null) {
            targetUser = userRepository.findById(request.getUserId())
                    .orElseThrow(() -> new UserNotFoundException("User not found with ID: " + request.getUserId()));
        } else if (request.getEmail() != null && !request.getEmail().isBlank()) {
            targetUser = userRepository.findByEmail(request.getEmail().trim().toLowerCase(java.util.Locale.ROOT))
                    .orElseThrow(() -> new UserNotFoundException("Email chưa đăng ký tài khoản SplitDebt"));
        } else {
            throw new IllegalArgumentException("Either userId or email must be provided");
        }

        if (targetUser.getDeletedAt() != null) {
            throw new UserNotFoundException("Không tìm thấy người dùng");
        }

        if (groupMemberRepository.existsByGroupIdAndUserId(groupId, targetUser.getId())) {
            throw new MemberAlreadyExistsException("User is already a member of this group");
        }

        GroupRole assignedRole = request.getRole() != null ? request.getRole() : GroupRole.MEMBER;
        if (assignedRole == GroupRole.OWNER ||
                (assignedRole == GroupRole.ADMIN && currentMember.getRole() != GroupRole.OWNER)) {
            throw new GroupPermissionException("Chỉ chủ nhóm được thêm quản trị viên; không thể thêm chủ nhóm thứ hai");
        }

        GroupMember newMember = GroupMember.builder()
                .group(group)
                .user(targetUser)
                .role(assignedRole)
                .lastReadMessageId(groupMessageRepository.findLatestMessageId(group.getId()))
                .build();

        GroupMember savedMember = groupMemberRepository.save(newMember);

        return mapToMemberResponseDto(savedMember);
    }

    @Override
    @Transactional
    public GroupMemberResponseDto addGuestMember(Long groupId, String fullName, Long currentUserId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Group not found with ID: " + groupId));
        groupAccessService.requireActiveMember(groupId, currentUserId);

        if (fullName == null || fullName.trim().isEmpty()) {
            throw new IllegalArgumentException("Tên thành viên khách không được để trống");
        }
        String cleanName = fullName.trim();
        if (!cleanName.endsWith("(Khách)")) {
            cleanName = cleanName + " (Khách)";
        }
        if (cleanName.length() > 100) {
            cleanName = cleanName.substring(0, 100);
        }

        User guestUser = userRepository.save(User.builder()
                .fullName(cleanName)
                .email("guest-" + java.util.UUID.randomUUID() + "@guest.splitdebt.local")
                .passwordHash("GUEST_NO_LOGIN")
                .guest(true)
                .build());

        GroupMember savedMember = groupMemberRepository.save(GroupMember.builder()
                .group(group)
                .user(guestUser)
                .role(GroupRole.MEMBER)
                .status(com.splitdebt.api.entity.enums.GroupMemberStatus.ACTIVE)
                .lastReadMessageId(groupMessageRepository.findLatestMessageId(group.getId()))
                .build());

        return mapToMemberResponseDto(savedMember);
    }

    @Override
    @Transactional(readOnly = true)
    public List<GroupMemberResponseDto> getGroupMembers(Long groupId, Long currentUserId) {
        if (!groupRepository.existsById(groupId)) {
            throw new GroupNotFoundException("Group not found with ID: " + groupId);
        }

        if (!groupMemberRepository.existsByGroupIdAndUserId(groupId, currentUserId)) {
            throw new GroupPermissionException("You are not a member of this group");
        }

        List<GroupMember> members = groupMemberRepository.findByGroupId(groupId);
        return members.stream().map(this::mapToMemberResponseDto).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public void leaveGroup(Long groupId, Long currentUserId) {
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Group not found with ID: " + groupId));

        GroupMember currentMember = groupMemberRepository.findByGroupIdAndUserId(groupId, currentUserId)
                .orElseThrow(() -> new GroupPermissionException("You are not a member of this group"));

        requireZeroGroupBalance(
                group,
                currentUserId,
                "Bạn cần thanh toán hết công nợ trong nhóm trước khi rời nhóm."
        );

        if (currentMember.getRole() == GroupRole.OWNER) {
            int ownerCount = groupMemberRepository.countByGroupIdAndRole(groupId, GroupRole.OWNER);
            int totalMembers = groupMemberRepository.countByGroupId(groupId);

            if (ownerCount <= 1 && totalMembers > 1) {
                throw new GroupPermissionException("As the sole OWNER, you cannot leave the group while other members exist. Promote another member or delete group.");
            } else if (totalMembers == 1) {
                // Sole member leaving -> delete group
                groupMemberRepository.delete(currentMember);
                groupRepository.delete(group);
                return;
            }
        }

        groupMemberRepository.delete(currentMember);
    }

    @Override
    @Transactional
    public void removeMember(Long groupId, Long memberUserId, Long currentUserId) {
        if (memberUserId.equals(currentUserId)) {
            leaveGroup(groupId, currentUserId);
            return;
        }

        groupAccessService.requireAdmin(groupId, currentUserId);
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Group not found with ID: " + groupId));
        GroupMember callerMember = groupMemberRepository.findByGroupIdAndUserId(groupId, currentUserId)
                .orElseThrow(() -> new GroupPermissionException("You are not a member of this group"));

        GroupMember targetMember = groupMemberRepository.findByGroupIdAndUserId(groupId, memberUserId)
                .orElseThrow(() -> new UserNotFoundException("Target user is not a member of this group"));

        if (targetMember.getRole() == GroupRole.OWNER && callerMember.getRole() != GroupRole.OWNER) {
            throw new GroupPermissionException("ADMIN cannot remove an OWNER");
        }

        requireZeroGroupBalance(
                group,
                memberUserId,
                "Thành viên này còn công nợ chưa thanh toán trong nhóm."
        );

        groupMemberRepository.delete(targetMember);
    }

    @Override
    @Transactional
    public GroupMemberResponseDto updateMemberRole(
            Long groupId,
            Long targetUserId,
            GroupRole newRole,
            Long currentUserId
    ) {
        if (newRole == null) {
            throw new IllegalArgumentException("Vai trò mới không được để trống");
        }
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Group not found with ID: " + groupId));
        GroupMember caller = groupMemberRepository.findByGroupIdAndUserId(groupId, currentUserId)
                .orElseThrow(() -> new GroupPermissionException("You are not a member of this group"));
        if (caller.getRole() != GroupRole.OWNER) {
            throw new GroupPermissionException("Chỉ Chủ nhóm mới có quyền thay đổi vai trò thành viên");
        }

        GroupMember target = groupMemberRepository.findByGroupIdAndUserId(groupId, targetUserId)
                .orElseThrow(() -> new UserNotFoundException("Target user is not a member of this group"));
        if (target.getUser() != null && Boolean.TRUE.equals(target.getUser().getGuest())) {
            throw new IllegalArgumentException("Không thể cấp quyền quản trị cho thành viên Khách");
        }

        if (newRole == GroupRole.OWNER) {
            if (!Objects.equals(targetUserId, currentUserId)) {
                caller.setRole(GroupRole.ADMIN);
                target.setRole(GroupRole.OWNER);
                group.setOwner(target.getUser());
                groupMemberRepository.save(caller);
                groupMemberRepository.save(target);
                groupRepository.save(group);
            }
        } else {
            if (Objects.equals(targetUserId, currentUserId)) {
                throw new GroupPermissionException("Chủ nhóm không thể tự hạ quyền; hãy chuyển quyền Chủ nhóm cho thành viên khác trước.");
            }
            target.setRole(newRole);
            groupMemberRepository.save(target);
        }

        return mapToMemberResponseDto(target);
    }

    private void requireZeroGroupBalance(Group group, Long userId, String message) {
        var snapshot = debtCalculationService.calculate(group.getId());
        BigDecimal balance = snapshot.netBalances().stream()
                .filter(nb -> Objects.equals(nb.userId(), userId))
                .map(com.splitdebt.api.dto.settlement.NetBalanceDto::netBalance)
                .findFirst()
                .orElse(BigDecimal.ZERO);
        if (balance.abs().compareTo(new BigDecimal("0.01")) >= 0) {
            throw new OutstandingBalanceException(
                    message,
                    List.of(new OutstandingBalanceException.GroupBalance(
                            group.getId(),
                            group.getName(),
                            balance
                    ))
            );
        }
    }

    private User requireUser(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"));
    }

    @Override
    @Transactional
    public GroupResponseDto joinGroupByInviteCode(String inviteCode, Long currentUserId) {
        if (inviteCode == null || inviteCode.trim().isEmpty()) {
            throw new IllegalArgumentException("Mã mời không được để trống");
        }

        Group group = groupRepository.findByInviteCode(inviteCode.trim())
                .orElseThrow(() -> new GroupNotFoundException("Mã mời không hợp lệ hoặc nhóm không tồn tại"));

        User currentUser = requireUser(currentUserId);

        java.util.Optional<GroupMember> existingMember = groupMemberRepository.findByGroupIdAndUserId(group.getId(), currentUserId);
        if (existingMember.isPresent()) {
            throw new IllegalArgumentException("Bạn đã ở trong nhóm này rồi");
        }

        GroupMember newMember = GroupMember.builder()
                .group(group)
                .user(currentUser)
                .role(GroupRole.MEMBER)
                .lastReadMessageId(groupMessageRepository.findLatestMessageId(group.getId()))
                .build();
        groupMemberRepository.save(newMember);

        notifyExistingMembersOnJoin(group, currentUser);

        int memberCount = groupMemberRepository.countByGroupId(group.getId());
        return mapToGroupResponseDto(group, GroupRole.MEMBER, memberCount, null, 0);
    }

    private void notifyExistingMembersOnJoin(Group group, User newMemberUser) {
        String memberName = newMemberUser.getFullName() != null && !newMemberUser.getFullName().isBlank()
                ? newMemberUser.getFullName()
                : newMemberUser.getEmail();
        String title = "Thành viên mới vào nhóm";
        String content = memberName + " đã tham gia nhóm \"" + group.getName() + "\"";
        java.util.Map<String, String> data = java.util.Map.of(
                "groupId", String.valueOf(group.getId()),
                "newMemberId", String.valueOf(newMemberUser.getId())
        );
        List<GroupMember> members = groupMemberRepository.findByGroupId(group.getId());
        if (members == null) {
            return;
        }
        for (GroupMember member : members) {
            User recipient = member.getUser();
            if (recipient != null && !recipient.getId().equals(newMemberUser.getId())) {
                notificationService.createAndPush(recipient, title, content, "GROUP_MEMBER_JOINED", data);
            }
        }
    }

    private GroupResponseDto mapToGroupResponseDto(Group group, GroupRole currentUserRole, int memberCount) {
        return mapToGroupResponseDto(group, currentUserRole, memberCount, null, 0);
    }

    private GroupResponseDto mapToGroupResponseDto(Group group, GroupRole currentUserRole, int memberCount, java.math.BigDecimal userBalance) {
        return mapToGroupResponseDto(group, currentUserRole, memberCount, userBalance, 0);
    }

    private GroupResponseDto mapToGroupResponseDto(Group group, GroupRole currentUserRole, int memberCount, java.math.BigDecimal userBalance, int unreadMessageCount) {
        User creator = group.getOwner();
        return GroupResponseDto.builder()
                .id(group.getId())
                .name(group.getName())
                .description(group.getDescription())
                .createdById(creator != null ? creator.getId() : null)
                .createdByName(creator != null ? creator.getFullName() : "Unknown")
                .currentUserRole(currentUserRole)
                .memberCount(memberCount)
                .inviteCode(group.getInviteCode())
                .userBalance(userBalance)
                .unreadMessageCount(unreadMessageCount)
                .createdAt(group.getCreatedAt())
                .updatedAt(group.getUpdatedAt())
                .build();
    }

    private GroupMemberResponseDto mapToMemberResponseDto(GroupMember member) {
        User u = member.getUser();
        return GroupMemberResponseDto.builder()
                .id(member.getId())
                .groupId(member.getGroup().getId())
                .userId(u.getId())
                .fullName(u.getFullName())
                .email(u.getEmail())
                .avatarUrl(u.getAvatarUrl())
                .role(member.getRole())
                .joinedAt(member.getJoinedAt())
                .build();
    }
}
