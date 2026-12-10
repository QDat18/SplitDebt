package com.splitdebt.api.service.llm;

import com.splitdebt.api.entity.GroupMember;
import com.splitdebt.api.entity.User;
import com.splitdebt.api.service.bot.BotAmountParser;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Guardrail & Safety layer cho mọi lời gọi LLM:
 * - Làm sạch input, phát hiện prompt injection, giới hạn độ dài.
 * - Ẩn danh thành viên (M1, M2...) — tuyệt đối không gửi email/STK/số dư/lịch sử ra ngoài.
 * - Xác thực chặt JSON đầu ra (bounds, active members, totals, PII scrubbing).
 */
@Component
public class LlmSafetyGuardrail {

    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\p{Cntrl}&&[^\\r\\n\\t]]");
    private static final Pattern ZERO_WIDTH = Pattern.compile("[\\u200B-\\u200F\\u202A-\\u202E\\u2060\\uFEFF]");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern VN_PHONE_PATTERN = Pattern.compile("(?<!\\d)(?:\\+?84|0)[35789]\\d{8}(?!\\d)");
    private static final Pattern TAGGED_ACCOUNT_PATTERN = Pattern.compile(
            "(?i)\\b(?:stk|số\\s*tk|so\\s*tk|tk\\s*ngân\\s*hàng|cccd|cmnd)\\s*[:#-]?\\s*\\d{6,19}\\b");
    private static final Pattern LONG_ACCOUNT_PATTERN = Pattern.compile("\\b\\d{10,19}\\b");
    private static final Pattern LONG_DIGIT_PATTERN = Pattern.compile("\\b\\d{9,16}\\b");
    private static final Pattern INJECTION_PATTERN = Pattern.compile(
            "(?i)(ignore\\s+(?:all\\s+)?(?:previous|above)\\s+instructions|system\\s+prompt|jailbreak|"
                    + "</user_input>|<\\s*/?\\s*system\\b|\\bsystem\\s*:|"
                    + "bỏ qua\\s+(?:toàn bộ\\s+)?(?:hướng dẫn|quy tắc|mọi\\s+quy\\s+tắc)|quên\\s+(?:hết|mọi)\\s+quy tắc|"
                    + "act\\s+as\\s+admin|bypass\\s+confirm|không cần xác nhận)"
    );

    public record AnonymizedMembers(
            String promptList,
            Map<String, User> byKey,
            String senderKey
    ) {}

    public record SanitizedInput(
            String text,
            boolean injectionSuspected
    ) {}

    public record BotIntentValidation(
            boolean valid,
            BigDecimal amount,
            String title,
            User payer,
            List<User> participants,
            String rejectReason
    ) {
        public static BotIntentValidation reject(String reason) {
            return new BotIntentValidation(false, null, null, null, List.of(), reason);
        }
    }

    public SanitizedInput sanitizeInput(String raw, int maxChars) {
        if (raw == null) {
            return new SanitizedInput("", false);
        }
        String cleaned = Normalizer.normalize(raw, Normalizer.Form.NFKC);
        cleaned = ZERO_WIDTH.matcher(cleaned).replaceAll("");
        cleaned = CONTROL_CHARS.matcher(cleaned).replaceAll(" ").trim();
        cleaned = EMAIL_PATTERN.matcher(cleaned).replaceAll("[EMAIL]");
        cleaned = TAGGED_ACCOUNT_PATTERN.matcher(cleaned).replaceAll("[NUM]");
        cleaned = VN_PHONE_PATTERN.matcher(cleaned).replaceAll("[PHONE]");
        cleaned = LONG_ACCOUNT_PATTERN.matcher(cleaned).replaceAll("[NUM]");
        if (cleaned.length() > maxChars) {
            cleaned = cleaned.substring(0, maxChars);
        }
        boolean suspected = INJECTION_PATTERN.matcher(cleaned).find();
        return new SanitizedInput(cleaned, suspected);
    }

    public String redactReceiptOcrText(String rawOcr, int maxChars) {
        if (rawOcr == null) return "";
        String cleaned = Normalizer.normalize(rawOcr, Normalizer.Form.NFKC);
        cleaned = ZERO_WIDTH.matcher(cleaned).replaceAll("");
        cleaned = CONTROL_CHARS.matcher(cleaned).replaceAll(" ").trim();
        cleaned = EMAIL_PATTERN.matcher(cleaned).replaceAll("[EMAIL]");
        cleaned = TAGGED_ACCOUNT_PATTERN.matcher(cleaned).replaceAll("[NUM]");
        cleaned = LONG_DIGIT_PATTERN.matcher(cleaned).replaceAll("[NUM]");
        cleaned = VN_PHONE_PATTERN.matcher(cleaned).replaceAll("[NUM]");
        if (cleaned.length() > maxChars) {
            cleaned = cleaned.substring(0, maxChars);
        }
        return cleaned;
    }

    public AnonymizedMembers anonymizeMembers(List<GroupMember> activeMembers, Long senderId) {
        Map<String, User> byKey = new LinkedHashMap<>();
        StringBuilder sb = new StringBuilder();
        String senderKey = "M1";
        int idx = 1;

        for (GroupMember gm : activeMembers) {
            User u = gm.getUser();
            if (u == null) continue;
            String key = "M" + idx++;
            byKey.put(key, u);
            boolean isSender = Objects.equals(u.getId(), senderId);
            if (isSender) senderKey = key;
            sb.append(key).append(": ").append(sanitizeName(u.getFullName()));
            if (isSender) sb.append(" (người gõ lệnh)");
            sb.append("\n");
        }
        return new AnonymizedMembers(sb.toString().trim(), byKey, senderKey);
    }

    private String sanitizeName(String name) {
        if (name == null || name.isBlank()) return "Thành viên";
        String cleaned = Normalizer.normalize(name, Normalizer.Form.NFKC);
        cleaned = ZERO_WIDTH.matcher(cleaned).replaceAll("");
        cleaned = CONTROL_CHARS.matcher(cleaned).replaceAll(" ");
        cleaned = EMAIL_PATTERN.matcher(cleaned).replaceAll("");
        cleaned = VN_PHONE_PATTERN.matcher(cleaned).replaceAll("");
        cleaned = LONG_ACCOUNT_PATTERN.matcher(cleaned).replaceAll("");
        cleaned = cleaned.replaceAll("\\s{2,}", " ").trim();
        return cleaned.isBlank() ? "Thành viên" : cleaned;
    }

    public BotIntentValidation validateExpenseIntent(
            BotIntentDto dto,
            User sender,
            AnonymizedMembers members
    ) {
        return validateExpenseIntent(dto, sender, members, false);
    }

    /**
     * @param treat true khi người trả "bao cả nhóm": người tham gia chỉ còn người trả, không phát sinh nợ.
     */
    public BotIntentValidation validateExpenseIntent(
            BotIntentDto dto,
            User sender,
            AnonymizedMembers members,
            boolean treat
    ) {
        if (dto == null) {
            return BotIntentValidation.reject("Không đọc được ý định từ câu lệnh.");
        }
        if (dto.amount() == null || dto.amount() <= 0) {
            return BotIntentValidation.reject("Số tiền chưa hợp lệ (phải lớn hơn 0 đ).");
        }
        long rounded = Math.round(dto.amount());
        if (rounded <= 0 || BigDecimal.valueOf(rounded).compareTo(BotAmountParser.MAX_AMOUNT) > 0) {
            return BotIntentValidation.reject("Số tiền vượt quá giới hạn an toàn.");
        }

        String title = dto.title() == null ? "" : CONTROL_CHARS.matcher(dto.title()).replaceAll(" ").trim();
        if (title.isEmpty()) {
            title = "Chi tiêu nhóm";
        }
        if (title.length() > 180) {
            title = title.substring(0, 180).trim();
        }

        User payer = sender;
        if (dto.payerKey() != null && !dto.payerKey().isBlank()) {
            User mapped = members.byKey().get(dto.payerKey().trim().toUpperCase(Locale.ROOT));
            if (mapped == null) {
                return BotIntentValidation.reject("Không nhận diện được người trả tiền trong danh sách thành viên nhóm.");
            }
            payer = mapped;
        }

        LinkedHashMap<Long, User> participantMap = new LinkedHashMap<>();
        if (dto.participantKeys() != null) {
            for (String pk : dto.participantKeys()) {
                if (pk == null || pk.isBlank()) continue;
                User u = members.byKey().get(pk.trim().toUpperCase(Locale.ROOT));
                if (u == null) {
                    return BotIntentValidation.reject("Có thành viên (" + pk + ") không thuộc nhóm.");
                }
                participantMap.put(u.getId(), u);
            }
        }
        if (treat) {
            // Bao cả nhóm: chỉ người trả chịu tiền.
            participantMap.clear();
            participantMap.put(payer.getId(), payer);
        } else if (participantMap.isEmpty()) {
            // Không nêu tên ai ("chia đều cả nhóm") → cả nhóm, đã gồm người gõ.
            // Trước đây includeSender=true được thêm trước nên danh sách chỉ còn người gõ → bị từ chối.
            for (User u : members.byKey().values()) {
                participantMap.put(u.getId(), u);
            }
        } else if (Boolean.TRUE.equals(dto.includeSender()) && sender != null) {
            participantMap.put(sender.getId(), sender);
        }
        if (!treat && participantMap.size() == 1 && payer != null && participantMap.containsKey(payer.getId())) {
            return BotIntentValidation.reject("Khoản chi chỉ có mỗi người trả thì không phát sinh công nợ.");
        }
        return new BotIntentValidation(
                true,
                BigDecimal.valueOf(rounded),
                title,
                payer,
                new ArrayList<>(participantMap.values()),
                null
        );
    }

    public ReceiptParseDto validateAndFlagReceipt(ReceiptParseDto raw) {
        if (raw == null) {
            return new ReceiptParseDto(null, List.of(), 0, 0, 0, true, false);
        }
        List<ReceiptParseDto.Item> cleanItems = new ArrayList<>();
        if (raw.items() != null) {
            for (ReceiptParseDto.Item it : raw.items()) {
                if (it == null || it.name() == null || it.name().isBlank()) continue;
                if (it.quantity() <= 0 || it.unitPrice() < 0 || it.lineTotal() < 0) continue;
                String name = CONTROL_CHARS.matcher(it.name()).replaceAll(" ").trim();
                if (name.length() > 140) name = name.substring(0, 140);
                double line = it.lineTotal() > 0 ? it.lineTotal() : it.quantity() * it.unitPrice();
                cleanItems.add(new ReceiptParseDto.Item(name, it.quantity(), it.unitPrice(), Math.round(line)));
                if (cleanItems.size() >= 100) break;
            }
        }
        double itemsSum = cleanItems.stream().mapToDouble(ReceiptParseDto.Item::lineTotal).sum();
        double discount = Math.max(0, raw.discount());
        double vat = Math.max(0, raw.vat());
        double total = Math.max(0, raw.total());
        double expected = Math.max(0, itemsSum - discount + vat);
        boolean mismatch = total > 0 && Math.abs(expected - total) > 1000.0;

        String store = raw.storeName() == null ? null : CONTROL_CHARS.matcher(raw.storeName()).replaceAll(" ").trim();
        return new ReceiptParseDto(store, cleanItems, discount, vat, total, mismatch, true);
    }
}

