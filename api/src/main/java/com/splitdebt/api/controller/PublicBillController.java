/**
 * Trách nhiệm file: Cung cấp trang HTML hóa đơn công khai (Read-only) và đơn đặt nhóm công khai kèm VietQR cho thành viên Khách không cần cài app.
 */

package com.splitdebt.api.controller;

import com.splitdebt.api.entity.*;
import com.splitdebt.api.entity.enums.ApprovalStatus;
import com.splitdebt.api.repository.*;
import com.splitdebt.api.service.GroupOrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

@Controller
@RequestMapping("/public")
@RequiredArgsConstructor
public class PublicBillController {

    private final ExpenseRepository expenseRepository;
    private final ExpenseParticipantRepository expenseParticipantRepository;
    private final ExpenseItemRepository expenseItemRepository;
    private final GroupOrderSessionRepository groupOrderSessionRepository;
    private final GroupOrderItemRepository groupOrderItemRepository;
    private final GroupOrderService groupOrderService;

    @GetMapping(value = "/bills/{shareToken}", produces = "text/html; charset=UTF-8")
    @Transactional(readOnly = true)
    public ResponseEntity<String> getPublicBill(@PathVariable String shareToken) {
        Expense expense = expenseRepository.findByShareToken(shareToken).orElse(null);
        if (expense == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.parseMediaType("text/html; charset=UTF-8"))
                    .body(wrapPage("Không tìm thấy hóa đơn", "<div class='card'><h2>Không tìm thấy hóa đơn</h2><p class='muted'>Liên kết chia sẻ không tồn tại hoặc đã hết hạn.</p></div>"));
        }

        List<ExpenseParticipant> participants = expenseParticipantRepository.findByExpenseId(expense.getId());
        List<ExpenseItem> items = expenseItemRepository.findByExpenseId(expense.getId());
        User payer = expense.getPayer();

        StringBuilder body = new StringBuilder();
        body.append("<div class='hero'>")
                .append("<div class='brand'>SPLITDEBT • HÓA ĐƠN CÔNG KHAI</div>")
                .append("<h1>").append(esc(expense.getTitle())).append("</h1>")
                .append("<div class='meta'>Nhóm: <strong>").append(esc(expense.getGroup().getName()))
                .append("</strong> • Ngày: ").append(expense.getExpenseDate())
                .append("<br/>Chủ chi: <strong>").append(esc(payer.getFullName())).append("</strong></div>")
                .append("<div class='total-box'><span class='total-label'>Tổng hóa đơn</span><span class='total-val'>")
                .append(formatVnd(expense.getTotalAmount())).append("</span></div>")
                .append("</div>");

        if (!items.isEmpty()) {
            body.append("<div class='card'><h3>Chi tiết món</h3><table><thead><tr><th>Món</th><th class='num'>SL</th><th class='num'>Thành tiền</th></tr></thead><tbody>");
            for (ExpenseItem it : items) {
                body.append("<tr><td>").append(esc(it.getItemName()))
                        .append("</td><td class='num'>").append(it.getQuantity().stripTrailingZeros().toPlainString())
                        .append("</td><td class='num'>").append(formatVnd(it.getTotalPrice()))
                        .append("</td></tr>");
            }
            body.append("</tbody></table></div>");
        }

        body.append("<div class='card'><h3>Phần chia từng người</h3><table><thead><tr><th>Thành viên</th><th class='num'>Số tiền</th><th>Trạng thái</th></tr></thead><tbody>");
        for (ExpenseParticipant p : participants) {
            ApprovalStatus st = p.getApprovalStatus() != null ? p.getApprovalStatus() : ApprovalStatus.PENDING;
            String badge = switch (st) {
                case APPROVED -> "<span class='pill pill-ok'>Đã đồng ý</span>";
                case REJECTED -> "<span class='pill pill-warn'>Cần xem lại</span>";
                case PENDING -> "<span class='pill pill-muted'>Chờ xác nhận</span>";
            };
            body.append("<tr><td>").append(esc(p.getUser().getFullName()))
                    .append("</td><td class='num'><strong>").append(formatVnd(p.getAmount())).append("</strong>")
                    .append("</td><td>").append(badge).append("</td></tr>");
        }
        body.append("</tbody></table></div>");

        appendVietQrSection(body, payer, participants.stream()
                .filter(p -> !p.getUser().getId().equals(payer.getId()) && p.getAmount() != null && p.getAmount().compareTo(BigDecimal.ZERO) > 0)
                .map(p -> new QrTarget(p.getUser().getFullName(), p.getAmount()))
                .toList());

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/html; charset=UTF-8"))
                .body(wrapPage("Hóa đơn: " + expense.getTitle(), body.toString()));
    }

    @GetMapping(value = "/orders/{shareToken}", produces = "text/html; charset=UTF-8")
    @Transactional(readOnly = true)
    public ResponseEntity<String> getPublicOrder(@PathVariable String shareToken) {
        GroupOrderSession session = groupOrderSessionRepository.findByShareToken(shareToken).orElse(null);
        if (session == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.parseMediaType("text/html; charset=UTF-8"))
                    .body(wrapPage("Không tìm thấy đơn nhóm", "<div class='card'><h2>Không tìm thấy phiên đặt đơn</h2><p class='muted'>Đơn nhóm này không tồn tại hoặc đã bị xóa.</p></div>"));
        }

        List<GroupOrderItem> items = groupOrderItemRepository.findBySessionIdOrderByCreatedAtAsc(session.getId());
        List<GroupOrderService.MemberBreakdown> breakdown = groupOrderService.calculateBreakdown(items, session);
        BigDecimal grandTotal = breakdown.stream()
                .map(GroupOrderService.MemberBreakdown::finalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        StringBuilder body = new StringBuilder();
        body.append("<div class='hero'>")
                .append("<div class='brand'>SPLITDEBT • ĐƠN ĐẶT NHÓM</div>")
                .append("<h1>").append(esc(session.getStoreName())).append("</h1>")
                .append("<div class='meta'>Nhóm: <strong>").append(esc(session.getGroup().getName()))
                .append("</strong> • Chủ đơn: <strong>").append(esc(session.getCreator().getFullName())).append("</strong>")
                .append("<br/>Trạng thái: <strong>").append(esc(session.getStatus().name())).append("</strong></div>")
                .append("<div class='total-box'><span class='total-label'>Tổng đơn</span><span class='total-val'>")
                .append(formatVnd(grandTotal)).append("</span></div>")
                .append("</div>");

        if (!items.isEmpty()) {
            body.append("<div class='card'><h3>Danh sách món đã chọn</h3><table><thead><tr><th>Người đặt</th><th>Món</th><th class='num'>SL</th><th class='num'>Đơn giá</th></tr></thead><tbody>");
            for (GroupOrderItem it : items) {
                String label = esc(it.getItemName());
                if (it.getNote() != null && !it.getNote().isBlank()) {
                    label += " <span class='muted'>(" + esc(it.getNote()) + ")</span>";
                }
                body.append("<tr><td>").append(esc(it.getUser().getFullName()))
                        .append("</td><td>").append(label)
                        .append("</td><td class='num'>").append(it.getQuantity())
                        .append("</td><td class='num'>").append(formatVnd(it.getUnitPrice()))
                        .append("</td></tr>");
            }
            body.append("</tbody></table></div>");
        }

        body.append("<div class='card'><h3>Chia tiền 3 tầng (Món + Ship - Giảm giá)</h3><table><thead><tr><th>Thành viên</th><th class='num'>Món</th><th class='num'>Ship</th><th class='num'>Giảm</th><th class='num'>Thực trả</th></tr></thead><tbody>");
        for (GroupOrderService.MemberBreakdown b : breakdown) {
            body.append("<tr><td>").append(esc(b.fullName()))
                    .append("</td><td class='num'>").append(formatVnd(b.itemsTotal()))
                    .append("</td><td class='num'>+").append(formatVnd(b.shippingShare()))
                    .append("</td><td class='num'>-").append(formatVnd(b.discountShare()))
                    .append("</td><td class='num'><strong>").append(formatVnd(b.finalAmount())).append("</strong></td></tr>");
        }
        body.append("</tbody></table></div>");

        User creator = session.getCreator();
        appendVietQrSection(body, creator, breakdown.stream()
                .filter(b -> !b.userId().equals(creator.getId()) && b.finalAmount().compareTo(BigDecimal.ZERO) > 0)
                .map(b -> new QrTarget(b.fullName(), b.finalAmount()))
                .toList());

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/html; charset=UTF-8"))
                .body(wrapPage("Đơn nhóm: " + session.getStoreName(), body.toString()));
    }

    private record QrTarget(String memberName, BigDecimal amount) {}

    private void appendVietQrSection(StringBuilder body, User recipient, List<QrTarget> targets) {
        if (recipient.getBankBin() == null || recipient.getBankBin().isBlank()
                || recipient.getBankAccountNumber() == null || recipient.getBankAccountNumber().isBlank()
                || targets.isEmpty()) {
            return;
        }
        String bin = recipient.getBankBin().trim();
        String stk = recipient.getBankAccountNumber().trim();
        String accName = recipient.getBankAccountName() != null && !recipient.getBankAccountName().isBlank()
                ? recipient.getBankAccountName().trim()
                : recipient.getFullName();
        String encodedName = URLEncoder.encode(accName, StandardCharsets.UTF_8);

        body.append("<div class='card'><h3>Quét VietQR chuyển khoản cho ").append(esc(recipient.getFullName()))
                .append("</h3><p class='muted'>Ngân hàng BIN ").append(esc(bin))
                .append(" • STK: <strong>").append(esc(stk)).append("</strong></p><div class='qr-grid'>");
        for (QrTarget target : targets) {
            long rounded = target.amount().setScale(0, RoundingMode.HALF_UP).longValue();
            String qrUrl = "https://img.vietqr.io/image/" + URLEncoder.encode(bin, StandardCharsets.UTF_8)
                    + "-" + URLEncoder.encode(stk, StandardCharsets.UTF_8)
                    + "-compact2.png?amount=" + rounded
                    + "&addInfo=SPLITDEBT&accountName=" + encodedName;
            body.append("<div class='qr-card'><div class='qr-title'>").append(esc(target.memberName()))
                    .append("</div><div class='qr-amt'>").append(formatVnd(target.amount()))
                    .append("</div><img src='").append(esc(qrUrl)).append("' alt='VietQR' loading='lazy'/></div>");
        }
        body.append("</div></div>");
    }

    private String wrapPage(String title, String contentHtml) {
        return """
                <!DOCTYPE html>
                <html lang="vi">
                <head>
                  <meta charset="UTF-8"/>
                  <meta name="viewport" content="width=device-width, initial-scale=1.0"/>
                  <title>%s - SplitDebt</title>
                  <style>
                    * { box-sizing: border-box; }
                    body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background: #F8FAFC; color: #0F172A; line-height: 1.5; }
                    .container { max-width: 760px; margin: 0 auto; padding: 20px 16px 40px; }
                    .hero { background: linear-gradient(135deg, #0A1628 0%%, #1D4ED8 100%%); color: #FFFFFF; border-radius: 20px; padding: 24px; margin-bottom: 16px; box-shadow: 0 12px 30px rgba(10, 22, 40, 0.16); }
                    .brand { font-size: 12px; font-weight: 700; letter-spacing: 0.08em; color: #4ADE80; margin-bottom: 8px; }
                    .hero h1 { margin: 0 0 8px; font-size: 24px; }
                    .meta { font-size: 14px; color: #CBD5E1; }
                    .total-box { margin-top: 16px; padding-top: 14px; border-top: 1px solid rgba(255,255,255,0.16); display: flex; justify-content: space-between; align-items: baseline; }
                    .total-label { font-size: 14px; color: #CBD5E1; }
                    .total-val { font-size: 26px; font-weight: 800; color: #4ADE80; }
                    .card { background: #FFFFFF; border-radius: 16px; padding: 18px; margin-bottom: 14px; box-shadow: 0 2px 10px rgba(15, 23, 42, 0.05); border: 1px solid #E2E8F0; }
                    .card h3 { margin: 0 0 12px; font-size: 16px; color: #0A1628; }
                    .muted { color: #64748B; font-size: 13px; }
                    table { width: 100%%; border-collapse: collapse; font-size: 14px; }
                    th, td { padding: 10px 8px; border-bottom: 1px solid #F1F5F9; text-align: left; }
                    th { color: #64748B; font-weight: 600; font-size: 12px; text-transform: uppercase; }
                    .num { text-align: right; white-space: nowrap; }
                    .pill { display: inline-block; padding: 3px 10px; border-radius: 999px; font-size: 12px; font-weight: 600; }
                    .pill-ok { background: #DCFCE7; color: #166534; }
                    .pill-warn { background: #FEE2E2; color: #991B1B; }
                    .pill-muted { background: #F1F5F9; color: #475569; }
                    .qr-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(210px, 1fr)); gap: 12px; margin-top: 12px; }
                    .qr-card { border: 1px solid #E2E8F0; border-radius: 12px; padding: 12px; text-align: center; background: #F8FAFC; }
                    .qr-title { font-weight: 700; font-size: 14px; }
                    .qr-amt { color: #1D4ED8; font-weight: 700; margin: 4px 0 8px; }
                    .qr-card img { width: 100%%; max-width: 220px; border-radius: 8px; background: #FFF; }
                    .footer { text-align: center; margin-top: 20px; font-size: 12px; color: #94A3B8; }
                  </style>
                </head>
                <body>
                  <div class="container">
                    %s
                    <div class="footer">Chia sẻ minh bạch bởi SplitDebt — Không cần cài ứng dụng để xem hóa đơn</div>
                  </div>
                </body>
                </html>
                """.formatted(esc(title), contentHtml);
    }

    private String esc(String raw) {
        if (raw == null) return "";
        return raw.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private String formatVnd(BigDecimal amount) {
        if (amount == null) return "0 đ";
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.US);
        nf.setMaximumFractionDigits(0);
        return nf.format(amount.setScale(0, RoundingMode.HALF_UP)) + " đ";
    }
}

