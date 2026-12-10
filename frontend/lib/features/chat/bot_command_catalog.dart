// Trách nhiệm file: Danh mục lệnh bot dùng chung cho giao diện chat:
// gợi ý khi gõ "/", bảng lệnh (nút ⚡) và hiển thị gọn tin nhắn gọi lệnh.
// Tên lệnh khớp với backend (service/bot/command/*Command.java).

import 'package:flutter/material.dart';

/// Form nhập có sẵn trong bot_command_sheets.dart.
enum BotSheet { expense, order, fund, vote, ai }

enum BotCommandGroup { spending, debt, fundAndGroup }

extension BotCommandGroupLabel on BotCommandGroup {
  String get label => switch (this) {
        BotCommandGroup.spending => 'Chi tiêu',
        BotCommandGroup.debt => 'Công nợ',
        BotCommandGroup.fundAndGroup => 'Quỹ và nhóm',
      };
}

class BotCommandSpec {
  /// Tên lệnh gửi lên server, ví dụ "/chi" hoặc "@bot".
  final String name;
  final List<String> aliases;

  /// Tên tiếng Việt hiển thị trên nút và bong bóng.
  final String label;
  final IconData icon;

  /// Cú pháp mẫu, hiện dưới tên lệnh trong ô gợi ý.
  final String example;
  final BotCommandGroup group;

  /// Mở form nhập có sẵn thay vì bắt gõ tay.
  final BotSheet? sheet;

  /// Lệnh không cần thêm nội dung: bấm là gửi luôn.
  final bool sendDirectly;

  const BotCommandSpec({
    required this.name,
    required this.label,
    required this.icon,
    required this.example,
    required this.group,
    this.aliases = const [],
    this.sheet,
    this.sendDirectly = false,
  });

  bool matchesName(String token) {
    final t = token.toLowerCase();
    return name == t || aliases.contains(t);
  }
}

const botAiCommand = BotCommandSpec(
  name: '@bot',
  label: 'Hỏi AI',
  icon: Icons.auto_awesome,
  example: '@bot chia 300k tiền lẩu cho cả nhóm',
  group: BotCommandGroup.spending,
  sheet: BotSheet.ai,
);

const botCommands = <BotCommandSpec>[
  BotCommandSpec(
    name: '/chi',
    label: 'Chia tiền',
    icon: Icons.receipt_long_rounded,
    example: '/chi 240k Lẩu thái @Hùng @Lan',
    group: BotCommandGroup.spending,
    sheet: BotSheet.expense,
  ),
  BotCommandSpec(
    name: '/dat',
    label: 'Đặt món',
    icon: Icons.fastfood_outlined,
    example: '/dat 45k Trà sữa Ô long',
    group: BotCommandGroup.spending,
    sheet: BotSheet.order,
  ),
  BotCommandSpec(
    name: '/modon',
    label: 'Mở đơn nhóm',
    icon: Icons.shopping_bag_outlined,
    example: '/modon Phúc Long 30p',
    group: BotCommandGroup.spending,
    sheet: BotSheet.order,
  ),
  BotCommandSpec(
    name: '/huy',
    aliases: ['/hoantac', '/undo'],
    label: 'Hoàn tác',
    icon: Icons.undo_rounded,
    example: '/huy',
    group: BotCommandGroup.spending,
    sendDirectly: true,
  ),
  BotCommandSpec(
    name: '/sodu',
    label: 'Xem số dư',
    icon: Icons.pie_chart_outline_rounded,
    example: '/sodu',
    group: BotCommandGroup.debt,
    sendDirectly: true,
  ),
  BotCommandSpec(
    name: '/chot',
    label: 'Xén nợ',
    icon: Icons.auto_fix_high_rounded,
    example: '/chot',
    group: BotCommandGroup.debt,
    sendDirectly: true,
  ),
  BotCommandSpec(
    name: '/nhacno',
    label: 'Nhắc nợ',
    icon: Icons.notifications_none_rounded,
    example: '/nhacno',
    group: BotCommandGroup.debt,
    sendDirectly: true,
  ),
  BotCommandSpec(
    name: '/quy',
    label: 'Xem quỹ',
    icon: Icons.savings_outlined,
    example: '/quy',
    group: BotCommandGroup.fundAndGroup,
    sendDirectly: true,
  ),
  BotCommandSpec(
    name: '/gopquy',
    label: 'Góp quỹ',
    icon: Icons.add_circle_outline_rounded,
    example: '/gopquy 500k Đợt 1',
    group: BotCommandGroup.fundAndGroup,
    sheet: BotSheet.fund,
  ),
  BotCommandSpec(
    name: '/chiquy',
    label: 'Chi từ quỹ',
    icon: Icons.remove_circle_outline_rounded,
    example: '/chiquy 200k Đổ xăng',
    group: BotCommandGroup.fundAndGroup,
    sheet: BotSheet.fund,
  ),
  BotCommandSpec(
    name: '/vote',
    label: 'Tạo vote',
    icon: Icons.poll_outlined,
    example: '/vote Ăn gì? | Lẩu | Nướng',
    group: BotCommandGroup.fundAndGroup,
    sheet: BotSheet.vote,
  ),
  BotCommandSpec(
    name: '/thongbao',
    label: 'Thông báo',
    icon: Icons.campaign_outlined,
    example: '/thongbao Họp 8h tối nay',
    group: BotCommandGroup.fundAndGroup,
  ),
  BotCommandSpec(
    name: '/help',
    label: 'Trợ giúp',
    icon: Icons.help_outline_rounded,
    example: '/help',
    group: BotCommandGroup.fundAndGroup,
    sendDirectly: true,
  ),
];

String _fold(String s) {
  const from = 'àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ';
  const to = 'aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd';
  final b = StringBuffer();
  for (final ch in s.toLowerCase().split('')) {
    final i = from.indexOf(ch);
    b.write(i >= 0 ? to[i] : ch);
  }
  return b.toString();
}

/// Gợi ý lệnh khi người dùng đang gõ "/..." (chưa có dấu cách).
/// Trả về rỗng nếu không phải đang gõ tên lệnh.
List<BotCommandSpec> suggestBotCommands(String input) {
  if (!input.startsWith('/') || input.contains(' ') || input.contains('\n')) {
    return const [];
  }
  final q = _fold(input.substring(1));
  if (q.isEmpty) return botCommands;
  final byName = botCommands.where((c) =>
      c.name.substring(1).startsWith(q) ||
      c.aliases.any((a) => a.substring(1).startsWith(q)));
  final byLabel = botCommands.where((c) => _fold(c.label).contains(q));
  return {...byName, ...byLabel}.toList();
}

/// Lệnh đang được gõ (đã có dấu cách), để hiện dòng gợi ý cú pháp.
BotCommandSpec? typingBotCommand(String input) {
  if (!input.startsWith('/')) return null;
  final space = input.indexOf(' ');
  if (space <= 0) return null;
  final token = input.substring(0, space);
  for (final c in botCommands) {
    if (c.matchesName(token)) return c;
  }
  return null;
}

/// Tóm tắt một tin nhắn gọi lệnh để hiển thị gọn thay cho chữ "/chi ...".
class BotCommandSummary {
  final BotCommandSpec spec;

  /// Phần nội dung sau tên lệnh, có thể rỗng.
  final String detail;

  const BotCommandSummary(this.spec, this.detail);
}

BotCommandSummary? summarizeBotCommand(String content) {
  final text = content.trim();
  if (text.isEmpty) return null;
  if (text.toLowerCase().startsWith('@bot')) {
    return BotCommandSummary(botAiCommand, text.substring(4).trim());
  }
  if (!text.startsWith('/')) return null;
  final firstLineEnd = text.indexOf(RegExp(r'\s'));
  final token = firstLineEnd < 0 ? text : text.substring(0, firstLineEnd);
  for (final c in botCommands) {
    if (c.matchesName(token)) {
      final detail = firstLineEnd < 0 ? '' : text.substring(firstLineEnd).trim();
      return BotCommandSummary(c, detail);
    }
  }
  return null;
}
