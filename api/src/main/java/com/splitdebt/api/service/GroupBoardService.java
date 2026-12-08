package com.splitdebt.api.service;

import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.GroupMemberStatus;
import com.splitdebt.api.entity.enums.GroupPostType;
import com.splitdebt.api.entity.enums.GroupRole;
import com.splitdebt.api.exception.GroupNotFoundException;
import com.splitdebt.api.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class GroupBoardService {

    private final GroupPostRepository postRepository;
    private final GroupPostOptionRepository optionRepository;
    private final GroupPostVoteRepository voteRepository;
    private final GroupPostCommentRepository commentRepository;
    private final GroupPostAckRepository ackRepository;
    private final GroupRepository groupRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final GroupAccessService groupAccessService;
    private final NotificationService notificationService;
    private final GroupChatBotService groupChatBotService;

    public record CreatePostCommand(
            GroupPostType type,
            String title,
            String content,
            boolean pinned,
            boolean allowMultiple,
            boolean anonymous,
            boolean allowAddOption,
            LocalDateTime expiresAt,
            List<String> options
    ) {}

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listPosts(Long groupId, Long viewerUserId) {
        groupAccessService.requireActiveMember(groupId, viewerUserId);
        List<GroupPost> posts = postRepository.findByGroupIdOrderByPinnedDescCreatedAtDesc(groupId);
        if (posts.isEmpty()) {
            return List.of();
        }
        boolean viewerIsAdmin = isAdminOrOwner(groupId, viewerUserId);
        List<Long> postIds = posts.stream().map(GroupPost::getId).toList();

        Map<Long, List<GroupPostOption>> optionsByPost = optionRepository
                .findByPostIdInOrderBySortOrderAscIdAsc(postIds)
                .stream()
                .collect(Collectors.groupingBy(o -> o.getPost().getId(), LinkedHashMap::new, Collectors.toList()));
        Map<Long, List<GroupPostVote>> votesByPost = voteRepository
                .findByPostIdIn(postIds)
                .stream()
                .collect(Collectors.groupingBy(v -> v.getPost().getId()));
        Map<Long, List<GroupPostComment>> commentsByPost = commentRepository
                .findByPostIdInOrderByCreatedAtAsc(postIds)
                .stream()
                .collect(Collectors.groupingBy(c -> c.getPost().getId(), LinkedHashMap::new, Collectors.toList()));
        Map<Long, List<GroupPostAck>> acksByPost = ackRepository
                .findByPostIdIn(postIds)
                .stream()
                .collect(Collectors.groupingBy(a -> a.getPost().getId()));

        List<Map<String, Object>> result = new ArrayList<>(posts.size());
        for (GroupPost post : posts) {
            Long pid = post.getId();
            result.add(toPostDto(
                    post,
                    viewerUserId,
                    viewerIsAdmin,
                    optionsByPost.getOrDefault(pid, List.of()),
                    votesByPost.getOrDefault(pid, List.of()),
                    commentsByPost.getOrDefault(pid, List.of()),
                    acksByPost.getOrDefault(pid, List.of())
            ));
        }
        return result;
    }

    @Transactional
    public Map<String, Object> createPost(Long groupId, User author, CreatePostCommand cmd) {
        groupAccessService.requireActiveMember(groupId, author.getId());
        Group group = groupRepository.findById(groupId)
                .orElseThrow(() -> new GroupNotFoundException("Không tìm thấy nhóm"));

        if (cmd.title() == null || cmd.title().trim().isEmpty()) {
            throw new IllegalArgumentException("Tiêu đề không được để trống");
        }
        GroupPostType type = cmd.type() == null ? GroupPostType.ANNOUNCEMENT : cmd.type();
        List<String> cleanOptions = cmd.options() == null
                ? List.of()
                : cmd.options().stream()
                        .filter(Objects::nonNull)
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .distinct()
                        .toList();

        if (type == GroupPostType.POLL && cleanOptions.size() < 2) {
            throw new IllegalArgumentException("Bình chọn cần ít nhất 2 phương án");
        }
        if (cleanOptions.size() > 10) {
            throw new IllegalArgumentException("Tối đa 10 phương án cho mỗi bình chọn");
        }

        GroupPost post = postRepository.save(GroupPost.builder()
                .group(group)
                .author(author)
                .type(type)
                .title(cmd.title().trim())
                .content(cmd.content() != null ? cmd.content().trim() : null)
                .pinned(cmd.pinned())
                .allowMultiple(type == GroupPostType.POLL && cmd.allowMultiple())
                .anonymous(type == GroupPostType.POLL && cmd.anonymous())
                .allowAddOption(type == GroupPostType.POLL && cmd.allowAddOption())
                .closed(false)
                .expiresAt(cmd.expiresAt())
                .build());

        List<GroupPostOption> savedOptions = new ArrayList<>();
        if (type == GroupPostType.POLL) {
            for (int i = 0; i < cleanOptions.size(); i++) {
                savedOptions.add(optionRepository.save(GroupPostOption.builder()
                        .post(post)
                        .optionText(cleanOptions.get(i))
                        .sortOrder(i)
                        .build()));
            }
        }

        notifyGroupMembersOfNewPost(group, author, post);
        postSummaryToGroupChat(group, author, post, savedOptions);

        boolean viewerIsAdmin = isAdminOrOwner(groupId, author.getId());
        return toPostDto(post, author.getId(), viewerIsAdmin, savedOptions, List.of(), List.of(), List.of());
    }

    @Transactional
    public Map<String, Object> vote(Long groupId, Long postId, User user, List<Long> optionIds) {
        groupAccessService.requireActiveMember(groupId, user.getId());
        GroupPost post = requirePost(groupId, postId);
        if (post.getType() != GroupPostType.POLL) {
            throw new IllegalArgumentException("Bài viết này không phải bình chọn");
        }
        if (isEffectivelyClosed(post)) {
            throw new IllegalStateException("Bình chọn đã đóng hoặc hết hạn");
        }

        List<GroupPostOption> options = optionRepository.findByPostIdOrderBySortOrderAscIdAsc(postId);
        Map<Long, GroupPostOption> optionById = options.stream()
                .collect(Collectors.toMap(GroupPostOption::getId, o -> o));

        List<Long> requested = optionIds == null ? List.of() : optionIds.stream().filter(Objects::nonNull).distinct().toList();
        if (!post.isAllowMultiple() && requested.size() > 1) {
            throw new IllegalArgumentException("Bình chọn này chỉ cho phép chọn 1 phương án");
        }
        for (Long oid : requested) {
            if (!optionById.containsKey(oid)) {
                throw new IllegalArgumentException("Phương án không hợp lệ: " + oid);
            }
        }

        voteRepository.deleteByPostIdAndUserId(postId, user.getId());
        voteRepository.flush();

        for (Long oid : requested) {
            voteRepository.save(GroupPostVote.builder()
                    .post(post)
                    .option(optionById.get(oid))
                    .user(user)
                    .build());
        }

        return getSinglePostDto(groupId, post, user.getId());
    }

    @Transactional
    public Map<String, Object> addOption(Long groupId, Long postId, User user, String optionText) {
        groupAccessService.requireActiveMember(groupId, user.getId());
        GroupPost post = requirePost(groupId, postId);
        if (post.getType() != GroupPostType.POLL) {
            throw new IllegalArgumentException("Bài viết này không phải bình chọn");
        }
        if (!post.isAllowAddOption()) {
            throw new IllegalStateException("Bình chọn này không cho phép thêm phương án mới");
        }
        if (isEffectivelyClosed(post)) {
            throw new IllegalStateException("Bình chọn đã đóng hoặc hết hạn");
        }
        String clean = optionText == null ? "" : optionText.trim();
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("Nội dung phương án không được để trống");
        }
        List<GroupPostOption> existing = optionRepository.findByPostIdOrderBySortOrderAscIdAsc(postId);
        if (existing.size() >= 10) {
            throw new IllegalArgumentException("Tối đa 10 phương án cho mỗi bình chọn");
        }
        boolean duplicate = existing.stream().anyMatch(o -> o.getOptionText().equalsIgnoreCase(clean));
        if (duplicate) {
            throw new IllegalArgumentException("Phương án này đã tồn tại");
        }
        optionRepository.save(GroupPostOption.builder()
                .post(post)
                .optionText(clean)
                .sortOrder(existing.size())
                .build());
        return getSinglePostDto(groupId, post, user.getId());
    }

    @Transactional
    public Map<String, Object> toggleAck(Long groupId, Long postId, User user) {
        groupAccessService.requireActiveMember(groupId, user.getId());
        GroupPost post = requirePost(groupId, postId);
        Optional<GroupPostAck> existing = ackRepository.findByPostIdAndUserId(postId, user.getId());
        if (existing.isPresent()) {
            ackRepository.delete(existing.get());
        } else {
            ackRepository.save(GroupPostAck.builder()
                    .post(post)
                    .user(user)
                    .build());
        }
        ackRepository.flush();
        return getSinglePostDto(groupId, post, user.getId());
    }

    @Transactional
    public Map<String, Object> addComment(Long groupId, Long postId, User author, String content) {
        groupAccessService.requireActiveMember(groupId, author.getId());
        GroupPost post = requirePost(groupId, postId);
        String clean = content == null ? "" : content.trim();
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("Nội dung bình luận không được để trống");
        }
        commentRepository.save(GroupPostComment.builder()
                .post(post)
                .author(author)
                .content(clean)
                .build());
        commentRepository.flush();

        if (post.getAuthor() != null && !post.getAuthor().getId().equals(author.getId())) {
            notificationService.createAndPush(
                    post.getAuthor(),
                    "💬 Ý kiến mới trong " + post.getGroup().getName(),
                    author.getFullName() + " đã bình luận về \"" + post.getTitle() + "\"",
                    "GROUP_BOARD_POST",
                    Map.of("groupId", String.valueOf(groupId), "postId", String.valueOf(postId))
            );
        }
        return getSinglePostDto(groupId, post, author.getId());
    }

    @Transactional
    public Map<String, Object> togglePin(Long groupId, Long postId, User user) {
        groupAccessService.requireActiveMember(groupId, user.getId());
        GroupPost post = requirePost(groupId, postId);
        requireCanManage(groupId, post, user.getId());
        post.setPinned(!post.isPinned());
        postRepository.save(post);
        return getSinglePostDto(groupId, post, user.getId());
    }

    @Transactional
    public Map<String, Object> toggleClose(Long groupId, Long postId, User user) {
        groupAccessService.requireActiveMember(groupId, user.getId());
        GroupPost post = requirePost(groupId, postId);
        requireCanManage(groupId, post, user.getId());
        post.setClosed(!post.isClosed());
        postRepository.save(post);
        return getSinglePostDto(groupId, post, user.getId());
    }

    @Transactional
    public void deletePost(Long groupId, Long postId, User user) {
        groupAccessService.requireActiveMember(groupId, user.getId());
        GroupPost post = requirePost(groupId, postId);
        requireCanManage(groupId, post, user.getId());
        voteRepository.deleteByPostId(postId);
        optionRepository.deleteByPostId(postId);
        commentRepository.deleteByPostId(postId);
        ackRepository.deleteByPostId(postId);
        postRepository.delete(post);
    }

    private GroupPost requirePost(Long groupId, Long postId) {
        return postRepository.findByIdAndGroupId(postId, groupId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy bài đăng trong nhóm"));
    }

    private void requireCanManage(Long groupId, GroupPost post, Long userId) {
        boolean isAuthor = post.getAuthor() != null && post.getAuthor().getId().equals(userId);
        if (!isAuthor && !isAdminOrOwner(groupId, userId)) {
            throw new IllegalStateException("Chỉ người tạo bài hoặc Quản trị viên mới có quyền thực hiện");
        }
    }

    private boolean isAdminOrOwner(Long groupId, Long userId) {
        return groupMemberRepository.findByGroupIdAndUserId(groupId, userId)
                .filter(m -> m.getStatus() == GroupMemberStatus.ACTIVE)
                .map(m -> m.getRole() == GroupRole.OWNER || m.getRole() == GroupRole.ADMIN)
                .orElse(false);
    }

    private boolean isEffectivelyClosed(GroupPost post) {
        return post.isClosed() || (post.getExpiresAt() != null && post.getExpiresAt().isBefore(LocalDateTime.now()));
    }

    private Map<String, Object> getSinglePostDto(Long groupId, GroupPost post, Long viewerUserId) {
        Long pid = post.getId();
        boolean viewerIsAdmin = isAdminOrOwner(groupId, viewerUserId);
        return toPostDto(
                post,
                viewerUserId,
                viewerIsAdmin,
                optionRepository.findByPostIdOrderBySortOrderAscIdAsc(pid),
                voteRepository.findByPostId(pid),
                commentRepository.findByPostIdOrderByCreatedAtAsc(pid),
                ackRepository.findByPostIdIn(List.of(pid))
        );
    }

    private Map<String, Object> toPostDto(
            GroupPost post,
            Long viewerUserId,
            boolean viewerIsAdmin,
            List<GroupPostOption> options,
            List<GroupPostVote> votes,
            List<GroupPostComment> comments,
            List<GroupPostAck> acks
    ) {
        Map<Long, List<GroupPostVote>> votesByOption = votes.stream()
                .collect(Collectors.groupingBy(v -> v.getOption().getId()));
        long totalVoters = votes.stream()
                .map(v -> v.getUser() != null ? v.getUser().getId() : null)
                .filter(Objects::nonNull)
                .distinct()
                .count();
        long totalVotesCount = votes.size();

        List<Map<String, Object>> optionDtos = new ArrayList<>(options.size());
        for (GroupPostOption opt : options) {
            List<GroupPostVote> optVotes = votesByOption.getOrDefault(opt.getId(), List.of());
            boolean selectedByMe = optVotes.stream()
                    .anyMatch(v -> v.getUser() != null && v.getUser().getId().equals(viewerUserId));
            List<String> voters = post.isAnonymous()
                    ? List.of()
                    : optVotes.stream()
                            .map(v -> v.getUser() != null ? v.getUser().getFullName() : "")
                            .filter(s -> !s.isEmpty())
                            .toList();
            double pct = totalVotesCount == 0 ? 0.0 : (optVotes.size() * 100.0) / totalVotesCount;

            Map<String, Object> od = new LinkedHashMap<>();
            od.put("id", opt.getId());
            od.put("text", opt.getOptionText());
            od.put("sortOrder", opt.getSortOrder());
            od.put("voteCount", optVotes.size());
            od.put("percentage", Math.round(pct * 10.0) / 10.0);
            od.put("selectedByMe", selectedByMe);
            od.put("voters", voters);
            optionDtos.add(od);
        }

        List<Map<String, Object>> commentDtos = comments.stream().map(c -> {
            Map<String, Object> cd = new LinkedHashMap<>();
            cd.put("id", c.getId());
            cd.put("authorId", c.getAuthor() != null ? c.getAuthor().getId() : null);
            cd.put("authorName", c.getAuthor() != null ? c.getAuthor().getFullName() : "Thành viên");
            cd.put("content", c.getContent());
            cd.put("createdAt", c.getCreatedAt());
            return cd;
        }).toList();

        boolean ackedByMe = acks.stream()
                .anyMatch(a -> a.getUser() != null && a.getUser().getId().equals(viewerUserId));
        boolean isAuthor = post.getAuthor() != null && post.getAuthor().getId().equals(viewerUserId);

        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", post.getId());
        dto.put("groupId", post.getGroup() != null ? post.getGroup().getId() : null);
        dto.put("authorId", post.getAuthor() != null ? post.getAuthor().getId() : null);
        dto.put("authorName", post.getAuthor() != null ? post.getAuthor().getFullName() : "Thành viên");
        dto.put("type", post.getType().name());
        dto.put("title", post.getTitle());
        dto.put("content", post.getContent());
        dto.put("pinned", post.isPinned());
        dto.put("allowMultiple", post.isAllowMultiple());
        dto.put("anonymous", post.isAnonymous());
        dto.put("allowAddOption", post.isAllowAddOption());
        dto.put("closed", isEffectivelyClosed(post));
        dto.put("expiresAt", post.getExpiresAt());
        dto.put("createdAt", post.getCreatedAt());
        dto.put("canManage", isAuthor || viewerIsAdmin);
        dto.put("totalVoters", totalVoters);
        dto.put("options", optionDtos);
        dto.put("ackCount", acks.size());
        dto.put("ackedByMe", ackedByMe);
        dto.put("comments", commentDtos);
        return dto;
    }

    private void notifyGroupMembersOfNewPost(Group group, User author, GroupPost post) {
        List<GroupMember> members = groupMemberRepository.findByGroupIdAndStatus(
                group.getId(), GroupMemberStatus.ACTIVE
        );
        boolean isPoll = post.getType() == GroupPostType.POLL;
        String title = (isPoll ? "📊 Bình chọn mới trong " : "📢 Thông báo mới trong ") + group.getName();
        String body = author.getFullName() + ": " + post.getTitle();
        Map<String, String> payload = Map.of(
                "groupId", String.valueOf(group.getId()),
                "postId", String.valueOf(post.getId()),
                "postType", post.getType().name()
        );
        for (GroupMember m : members) {
            User target = m.getUser();
            if (target == null || target.getId().equals(author.getId())) {
                continue;
            }
            if (Boolean.TRUE.equals(target.getGuest())) {
                continue;
            }
            notificationService.createAndPush(target, title, body, "GROUP_BOARD_POST", payload);
        }
    }

    private void postSummaryToGroupChat(Group group, User author, GroupPost post, List<GroupPostOption> options) {
        StringBuilder sb = new StringBuilder();
        if (post.getType() == GroupPostType.POLL) {
            sb.append("📊 Bình chọn mới: ").append(post.getTitle()).append("\n");
            sb.append("• Người tạo: ").append(author.getFullName()).append("\n");
            for (int i = 0; i < Math.min(options.size(), 5); i++) {
                sb.append("• ").append(options.get(i).getOptionText()).append("\n");
            }
            if (options.size() > 5) {
                sb.append("• ... và ").append(options.size() - 5).append(" phương án khác\n");
            }
            sb.append("Mở tab Bảng tin trong nhóm để bình chọn nhé!");
        } else {
            sb.append("📢 Thông báo mới: ").append(post.getTitle()).append("\n");
            sb.append("• Người đăng: ").append(author.getFullName()).append("\n");
            if (post.getContent() != null && !post.getContent().isBlank()) {
                String preview = post.getContent().length() > 140
                        ? post.getContent().substring(0, 137) + "..."
                        : post.getContent();
                sb.append("• Nội dung: ").append(preview).append("\n");
            }
            sb.append("Mở tab Bảng tin trong nhóm để xem và nêu ý kiến!");
        }
        groupChatBotService.postBotNotice(group, sb.toString());
    }
}
