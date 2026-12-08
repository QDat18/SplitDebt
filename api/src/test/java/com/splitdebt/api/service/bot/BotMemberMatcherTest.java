package com.splitdebt.api.service.bot;

import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.User;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BotMemberMatcherTest {

    private static User user(long id, String name) {
        User u = User.builder().fullName(name).email(id + "@t.local").build();
        u.setId(id);
        return u;
    }

    private static List<GroupMember> members(User... users) {
        return java.util.Arrays.stream(users).map(u -> GroupMember.builder().user(u).build()).toList();
    }

    private final User me = user(1, "Hoàng Gia Khiêm");
    private final User hung = user(2, "Nguyễn Văn Hùng");
    private final User hung2 = user(3, "Trần Hưng");
    private final User anh = user(4, "Trần Anh");
    private final User an = user(5, "Nguyễn Văn An");

    @Test
    void accentDistinguishesHungAndHung() {
        var all = members(me, hung, hung2);
        assertEquals(hung, ((BotMemberMatcher.Found) BotMemberMatcher.match("Hùng", me, all)).user());
        assertEquals(hung2, ((BotMemberMatcher.Found) BotMemberMatcher.match("Hưng", me, all)).user());
    }

    @Test
    void plainTagMatchingTwoPeopleIsAmbiguous() {
        var r = BotMemberMatcher.match("hung", me, members(me, hung, hung2));
        assertInstanceOf(BotMemberMatcher.Ambiguous.class, r);
        assertEquals(2, ((BotMemberMatcher.Ambiguous) r).candidates().size());
    }

    @Test
    void exactWordBeatsPrefix() {
        // Bản cũ: "@an" khớp "Anh" nếu Anh đứng trước trong danh sách.
        var r = BotMemberMatcher.match("an", me, members(me, anh, an));
        assertEquals(an, ((BotMemberMatcher.Found) r).user());
    }

    @Test
    void prefixWhenUnique() {
        var r = BotMemberMatcher.match("khi", me, members(me, hung, anh));
        assertEquals(me, ((BotMemberMatcher.Found) r).user());
    }

    @Test
    void selfAliases() {
        for (String tag : List.of("toi", "tôi", "tui", "me", "mình")) {
            assertEquals(me, ((BotMemberMatcher.Found) BotMemberMatcher.match(tag, me, members(me))).user(), tag);
        }
    }

    @Test
    void fullNameWrittenTogether() {
        // Thẻ hỏi lại gợi ý tag dạng viết liền, nên dạng này phải khớp đúng 1 người.
        var r = BotMemberMatcher.match("TrầnHưng", me, members(me, hung, hung2));
        assertEquals(hung2, ((BotMemberMatcher.Found) r).user());
    }

    @Test
    void notFound() {
        assertInstanceOf(BotMemberMatcher.NotFound.class, BotMemberMatcher.match("Lan", me, members(me, hung)));
    }
}
