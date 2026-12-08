package com.splitdebt.api.controller;

import com.splitdebt.api.dto.ApiResponse;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.entity.enums.GroupPostType;
import com.splitdebt.api.exception.UserNotFoundException;
import com.splitdebt.api.repository.UserRepository;
import com.splitdebt.api.service.GroupBoardService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Tag(name = "9. Group Board", description = "Bảng tin, thông báo & bình chọn trong nhóm")
@RestController
@RequestMapping("/api/v1/groups/{groupId}/board")
@RequiredArgsConstructor
public class GroupBoardController {

    private final GroupBoardService boardService;
    private final UserRepository userRepository;

    private User currentUser() {
        String email = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản"));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> list(@PathVariable Long groupId) {
        User me = currentUser();
        return ResponseEntity.ok(ApiResponse.ok(boardService.listPosts(groupId, me.getId())));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> create(
            @PathVariable Long groupId,
            @RequestBody CreatePostRequest request
    ) {
        User me = currentUser();
        GroupPostType type = request.getType() != null ? request.getType() : GroupPostType.ANNOUNCEMENT;
        Map<String, Object> created = boardService.createPost(
                groupId,
                me,
                new GroupBoardService.CreatePostCommand(
                        type,
                        request.getTitle(),
                        request.getContent(),
                        Boolean.TRUE.equals(request.getPinned()),
                        Boolean.TRUE.equals(request.getAllowMultiple()),
                        Boolean.TRUE.equals(request.getAnonymous()),
                        Boolean.TRUE.equals(request.getAllowAddOption()),
                        request.getExpiresAt(),
                        request.getOptions()
                )
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(HttpStatus.CREATED.value(), "Đã đăng lên Bảng tin nhóm", created));
    }

    @PostMapping("/{postId}/vote")
    public ResponseEntity<ApiResponse<Map<String, Object>>> vote(
            @PathVariable Long groupId,
            @PathVariable Long postId,
            @RequestBody VoteRequest request
    ) {
        User me = currentUser();
        return ResponseEntity.ok(ApiResponse.ok(
                boardService.vote(groupId, postId, me, request.getOptionIds())
        ));
    }

    @PostMapping("/{postId}/options")
    public ResponseEntity<ApiResponse<Map<String, Object>>> addOption(
            @PathVariable Long groupId,
            @PathVariable Long postId,
            @RequestBody AddOptionRequest request
    ) {
        User me = currentUser();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(
                        HttpStatus.CREATED.value(),
                        "Đã thêm phương án mới",
                        boardService.addOption(groupId, postId, me, request.getText())
                ));
    }

    @PostMapping("/{postId}/ack")
    public ResponseEntity<ApiResponse<Map<String, Object>>> toggleAck(
            @PathVariable Long groupId,
            @PathVariable Long postId
    ) {
        User me = currentUser();
        return ResponseEntity.ok(ApiResponse.ok(boardService.toggleAck(groupId, postId, me)));
    }

    @PostMapping("/{postId}/comments")
    public ResponseEntity<ApiResponse<Map<String, Object>>> addComment(
            @PathVariable Long groupId,
            @PathVariable Long postId,
            @RequestBody AddCommentRequest request
    ) {
        User me = currentUser();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>(
                        HttpStatus.CREATED.value(),
                        "Đã gửi ý kiến",
                        boardService.addComment(groupId, postId, me, request.getContent())
                ));
    }

    @PatchMapping("/{postId}/pin")
    public ResponseEntity<ApiResponse<Map<String, Object>>> togglePin(
            @PathVariable Long groupId,
            @PathVariable Long postId
    ) {
        User me = currentUser();
        return ResponseEntity.ok(ApiResponse.ok(boardService.togglePin(groupId, postId, me)));
    }

    @PatchMapping("/{postId}/close")
    public ResponseEntity<ApiResponse<Map<String, Object>>> toggleClose(
            @PathVariable Long groupId,
            @PathVariable Long postId
    ) {
        User me = currentUser();
        return ResponseEntity.ok(ApiResponse.ok(boardService.toggleClose(groupId, postId, me)));
    }

    @DeleteMapping("/{postId}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @PathVariable Long groupId,
            @PathVariable Long postId
    ) {
        User me = currentUser();
        boardService.deletePost(groupId, postId, me);
        return ResponseEntity.ok(ApiResponse.ok("Đã xoá bài đăng", null));
    }

    @Data
    public static class CreatePostRequest {
        private GroupPostType type;
        private String title;
        private String content;
        private Boolean pinned;
        private Boolean allowMultiple;
        private Boolean anonymous;
        private Boolean allowAddOption;
        private LocalDateTime expiresAt;
        private List<String> options;
    }

    @Data
    public static class VoteRequest {
        private List<Long> optionIds;
    }

    @Data
    public static class AddOptionRequest {
        private String text;
    }

    @Data
    public static class AddCommentRequest {
        private String content;
    }
}
