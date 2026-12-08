package com.splitdebt.api.service.bot;

import java.util.List;

/**
 * Một lệnh của bot. Mỗi lệnh là một Spring bean riêng trong package service.bot.command,
 * được BotCommandRegistry tự tìm thấy. Thêm lệnh mới = thêm một class, không phải sửa chuỗi if/else.
 */
public interface BotCommand {

    /** Tên lệnh, gồm dấu "/". Ví dụ "/chi". */
    String name();

    /** Tên gọi khác của lệnh, cũng gồm dấu "/". */
    default List<String> aliases() {
        return List.of();
    }

    /** Ví dụ cách dùng, hiện trong /help. */
    String usage();

    /** Mô tả ngắn, hiện trong /help. */
    String description();

    /**
     * Lệnh có làm thay đổi dữ liệu không. Lệnh thay đổi tiền (khoản chi, quỹ) phải đi qua
     * BotActionService.propose(...) để người dùng xác nhận trước khi ghi.
     */
    boolean mutating();

    /** Thứ tự hiện trong /help và thứ tự xét khi người dùng gõ câu tự nhiên "@bot ...". */
    int order();

    /**
     * Câu tự nhiên (đã bỏ dấu, chữ thường) có phải ý định của lệnh này không.
     * Mặc định: lệnh không nhận câu tự nhiên.
     */
    default boolean matchesNatural(String normalizedText, BotContext ctx) {
        return false;
    }

    /**
     * Xử lý lệnh. Được gọi bên trong một transaction riêng; nếu ném exception thì
     * mọi thay đổi của lệnh bị rollback và bot trả lời thẻ lỗi.
     *
     * @param args phần chữ sau tên lệnh (với câu tự nhiên là toàn bộ câu sau "@bot")
     */
    BotReply handle(BotContext ctx, String args);
}
