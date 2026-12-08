package com.splitdebt.api.service.bot;

import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.User;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;

/**
 * Tìm thành viên theo tên được tag (@Hung, @Lan, @toi).
 *
 * Khác bản cũ: không tự chọn người đầu tiên khi có nhiều người khớp.
 * So khớp theo thứ tự ưu tiên, mỗi bậc gom TẤT CẢ người khớp:
 *   1. Trùng cả họ tên, viết liền hoặc có cách (có dấu, vd @TrầnHưng) → 2. trùng một từ trong tên (có dấu)
 *   3. trùng cả họ tên (bỏ dấu)  → 4. trùng một từ trong tên (bỏ dấu)
 *   5. một từ trong tên bắt đầu bằng tag (bỏ dấu)
 * Bậc đầu tiên có người khớp sẽ quyết định: 1 người → chọn, từ 2 người → hỏi lại.
 * Nhờ vậy "@Hùng" phân biệt được với "@Hưng", còn "@hung" (không dấu) khi cả hai cùng nhóm thì bot hỏi lại.
 */
public final class BotMemberMatcher {

    private BotMemberMatcher() {}

    public sealed interface Result permits Found, Ambiguous, NotFound {}

    public record Found(User user) implements Result {}

    public record Ambiguous(String tag, List<User> candidates) implements Result {}

    public record NotFound(String tag) implements Result {}

    public static Result match(String rawTag, User sender, List<GroupMember> activeMembers) {
        String accentTag = BotText.lowerKeepAccents(rawTag);
        String plainTag = BotText.normalize(rawTag);
        if (plainTag.isEmpty()) return new NotFound(rawTag);
        if (plainTag.equals("toi") || plainTag.equals("tui") || plainTag.equals("me") || plainTag.equals("minh")) {
            return new Found(sender);
        }

        List<User> users = new ArrayList<>();
        for (GroupMember gm : activeMembers) {
            if (gm.getUser() != null) users.add(gm.getUser());
        }

        List<BiPredicate<String, String>> tiersAccent = List.of(
                (full, tag) -> full.equals(tag) || full.replace(" ", "").equals(tag),
                (full, tag) -> List.of(full.split("\\s+")).contains(tag)
        );
        for (BiPredicate<String, String> tier : tiersAccent) {
            Result r = collect(rawTag, users, u -> stripGuest(BotText.lowerKeepAccents(u.getFullName())), accentTag, tier);
            if (r != null) return r;
        }

        List<BiPredicate<String, String>> tiersPlain = List.of(
                (full, tag) -> full.equals(tag) || full.replace(" ", "").equals(tag),
                (full, tag) -> List.of(full.split("\\s+")).contains(tag),
                (full, tag) -> {
                    for (String token : full.split("\\s+")) {
                        if (token.startsWith(tag)) return true;
                    }
                    return false;
                }
        );
        for (BiPredicate<String, String> tier : tiersPlain) {
            Result r = collect(rawTag, users, u -> stripGuest(BotText.normalize(u.getFullName())), plainTag, tier);
            if (r != null) return r;
        }
        return new NotFound(rawTag);
    }

    private static Result collect(String rawTag, List<User> users, java.util.function.Function<User, String> nameOf,
                                  String tag, BiPredicate<String, String> tier) {
        Map<Long, User> hits = new LinkedHashMap<>();
        for (User u : users) {
            String name = nameOf.apply(u);
            if (!name.isEmpty() && tier.test(name, tag)) {
                hits.put(u.getId(), u);
            }
        }
        if (hits.size() == 1) return new Found(hits.values().iterator().next());
        if (hits.size() > 1) return new Ambiguous(rawTag, new ArrayList<>(hits.values()));
        return null;
    }

    private static String stripGuest(String name) {
        return name.replace(" (khách)", "").replace(" (khach)", "").trim();
    }
}
