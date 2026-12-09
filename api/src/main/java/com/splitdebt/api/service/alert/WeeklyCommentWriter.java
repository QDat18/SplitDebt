package com.splitdebt.api.service.alert;

import com.splitdebt.api.service.llm.LlmClient;
import com.splitdebt.api.service.llm.LlmProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Trách nhiệm file: Viết 1–2 câu nhận xét cho bản tổng kết tuần (R6).
 *
 * - Khi app.llm.enabled = true: nhờ LLM viết, nhưng CHỈ gửi số liệu tổng hợp
 *   (tổng tiền, % thay đổi, tên danh mục, số giao dịch) — không gửi tên người, email hay chi tiết khoản chi.
 * - LLM tắt / lỗi / trả về rỗng: dùng câu mẫu theo luật. Bản tổng kết không bao giờ bị chặn vì LLM.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WeeklyCommentWriter {

    public record WeeklyStats(
            BigDecimal total,
            BigDecimal previousTotal,
            Integer changePercent,
            String topCategory,
            int expenseCount,
            int openDebtors,
            int settleTransfers
    ) {}

    public record Comment(String text, boolean viaAi) {}

    /** Đầu ra LLM theo schema. */
    public record LlmComment(String comment) {}

    private static final Map<String, Object> SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of("comment", Map.of(
                    "type", "string",
                    "description", "1-2 câu tiếng Việt, tối đa 200 ký tự, giọng thân thiện, không nêu tên người")),
            "required", List.of("comment"),
            "additionalProperties", false
    );

    private static final String SYSTEM_PROMPT = """
            Bạn viết lời nhận xét ngắn cho bản tổng kết chi tiêu tuần của một nhóm bạn trong ứng dụng chia tiền.
            Chỉ dựa vào số liệu được cung cấp, không bịa thêm số. Viết 1-2 câu tiếng Việt, tối đa 200 ký tự,
            thân thiện, có thể kèm một gợi ý tiết kiệm hoặc nhắc chốt nợ. Không nêu tên người.
            """;

    private final LlmClient llmClient;
    private final LlmProperties llmProperties;

    public Comment write(Long groupId, WeeklyStats s) {
        if (llmProperties.isEnabled()) {
            try {
                String user = "Số liệu tuần này: tổng chi " + s.total().toPlainString() + " VND"
                        + ", tuần trước " + s.previousTotal().toPlainString() + " VND"
                        + (s.changePercent() != null ? ", thay đổi " + s.changePercent() + "%" : "")
                        + ", danh mục chi nhiều nhất: " + s.topCategory()
                        + ", số khoản chi: " + s.expenseCount()
                        + ", số người còn nợ: " + s.openDebtors()
                        + ", số lần chuyển khoản để chốt hết nợ: " + s.settleTransfers() + ".";
                LlmClient.Result<LlmComment> r = llmClient.extractJson(
                        new LlmClient.Request("WEEKLY_SUMMARY", groupId, null, SYSTEM_PROMPT, user, SCHEMA),
                        LlmComment.class);
                if (r.isOk() && r.data().comment() != null && !r.data().comment().isBlank()) {
                    String text = r.data().comment().replaceAll("\\p{Cntrl}", " ").trim();
                    if (text.length() > 220) text = text.substring(0, 220).trim() + "…";
                    return new Comment(text, true);
                }
            } catch (RuntimeException ex) {
                log.warn("Weekly comment LLM failed, using template: {}", ex.getMessage());
            }
        }
        return new Comment(template(s), false);
    }

    /** Câu mẫu theo luật khi không dùng LLM. */
    static String template(WeeklyStats s) {
        String first;
        if (s.changePercent() == null) {
            first = "Tuần đầu tiên nhóm ghi chép chi tiêu, tiếp tục duy trì nhé!";
        } else if (s.changePercent() >= 20) {
            first = "Chi tiêu tăng " + s.changePercent() + "% so với tuần trước, chủ yếu ở mục " + s.topCategory() + ".";
        } else if (s.changePercent() <= -20) {
            first = "Nhóm đã tiết kiệm " + Math.abs(s.changePercent()) + "% so với tuần trước, tuyệt vời!";
        } else {
            first = "Chi tiêu tuần này khá ổn định so với tuần trước.";
        }
        String second = s.openDebtors() > 0
                ? " Chốt sổ chỉ cần " + s.settleTransfers() + " lần chuyển khoản."
                : " Cả nhóm đang sòng phẳng.";
        return first + second;
    }
}
