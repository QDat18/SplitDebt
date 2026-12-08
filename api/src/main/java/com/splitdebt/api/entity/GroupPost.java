package com.splitdebt.api.entity;

import com.splitdebt.api.entity.enums.GroupPostType;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "group_posts")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GroupPost extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "group_id", nullable = false)
    private Group group;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id", nullable = false)
    private User author;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 30)
    private GroupPostType type;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    @Column(name = "pinned", nullable = false)
    @Builder.Default
    private boolean pinned = false;

    @Column(name = "allow_multiple", nullable = false)
    @Builder.Default
    private boolean allowMultiple = false;

    @Column(name = "anonymous", nullable = false)
    @Builder.Default
    private boolean anonymous = false;

    @Column(name = "allow_add_option", nullable = false)
    @Builder.Default
    private boolean allowAddOption = false;

    @Column(name = "closed", nullable = false)
    @Builder.Default
    private boolean closed = false;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;
}

