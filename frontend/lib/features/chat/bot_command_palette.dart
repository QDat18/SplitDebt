// Trách nhiệm file: Giao diện chọn lệnh bot:
// - BotCommandPalette: bảng lệnh chia nhóm, mở bằng nút ⚡ cạnh ô nhập.
// - BotCommandSuggestions: danh sách gợi ý hiện ngay trên ô nhập khi gõ "/".
// - BotCommandSyntaxHint: dòng nhắc cú pháp khi đã gõ xong tên lệnh.
// - BotCommandBubbleContent: nội dung gọn cho tin nhắn gọi lệnh (thay cho chữ "/chi ...").

import 'package:flutter/material.dart';

import '../../core/theme/app_colors.dart';
import 'bot_command_catalog.dart';

/// Mở bảng lệnh. Trả về lệnh được chọn (hoặc null nếu đóng).
Future<BotCommandSpec?> showBotCommandPalette(BuildContext context) {
  return showModalBottomSheet<BotCommandSpec>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    builder: (ctx) => const BotCommandPalette(),
  );
}

class BotCommandPalette extends StatelessWidget {
  const BotCommandPalette({super.key});

  @override
  Widget build(BuildContext context) {
    final maxHeight = MediaQuery.of(context).size.height * 0.8;
    return Container(
      constraints: BoxConstraints(maxHeight: maxHeight),
      decoration: const BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      child: SafeArea(
        top: false,
        child: SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(16, 10, 16, 16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Center(
                child: Container(
                  width: 36,
                  height: 4,
                  decoration: BoxDecoration(
                    color: AppColors.n200,
                    borderRadius: BorderRadius.circular(2),
                  ),
                ),
              ),
              const SizedBox(height: 14),
              const Text(
                'Lệnh của bot',
                style: TextStyle(
                  fontSize: 17,
                  fontWeight: FontWeight.w700,
                  color: AppColors.n900,
                ),
              ),
              const SizedBox(height: 12),
              _AiTile(onTap: () => Navigator.pop(context, botAiCommand)),
              for (final group in BotCommandGroup.values) ...[
                const SizedBox(height: 16),
                Text(
                  group.label,
                  style: const TextStyle(
                    fontSize: 12.5,
                    fontWeight: FontWeight.w600,
                    color: AppColors.n500,
                  ),
                ),
                const SizedBox(height: 8),
                GridView.count(
                  crossAxisCount: 4,
                  shrinkWrap: true,
                  physics: const NeverScrollableScrollPhysics(),
                  mainAxisSpacing: 8,
                  crossAxisSpacing: 8,
                  childAspectRatio: 0.95,
                  children: [
                    for (final c in botCommands.where((c) => c.group == group))
                      _PaletteTile(
                        spec: c,
                        onTap: () => Navigator.pop(context, c),
                      ),
                  ],
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }
}

class _AiTile extends StatelessWidget {
  final VoidCallback onTap;
  const _AiTile({required this.onTap});

  @override
  Widget build(BuildContext context) {
    return Material(
      color: AppColors.primary.withValues(alpha: 0.08),
      borderRadius: BorderRadius.circular(14),
      child: InkWell(
        key: const ValueKey('bot-palette-ai'),
        borderRadius: BorderRadius.circular(14),
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.all(12),
          child: Row(
            children: [
              const Icon(Icons.auto_awesome, color: AppColors.primary, size: 22),
              const SizedBox(width: 10),
              const Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      'Hỏi trợ lý AI',
                      style: TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.w700,
                        color: AppColors.primary,
                      ),
                    ),
                    SizedBox(height: 2),
                    Text(
                      'Nói bằng lời thường, bot tự hiểu và tạo lệnh',
                      style: TextStyle(fontSize: 12, color: AppColors.n600),
                    ),
                  ],
                ),
              ),
              Icon(Icons.chevron_right_rounded,
                  color: AppColors.primary.withValues(alpha: 0.7)),
            ],
          ),
        ),
      ),
    );
  }
}

class _PaletteTile extends StatelessWidget {
  final BotCommandSpec spec;
  final VoidCallback onTap;
  const _PaletteTile({required this.spec, required this.onTap});

  @override
  Widget build(BuildContext context) {
    return Material(
      color: const Color(0xFFF6F7F9),
      borderRadius: BorderRadius.circular(14),
      child: InkWell(
        key: ValueKey('bot-palette-${spec.name}'),
        borderRadius: BorderRadius.circular(14),
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 8),
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Icon(spec.icon, size: 24, color: AppColors.n800),
              const SizedBox(height: 6),
              Text(
                spec.label,
                textAlign: TextAlign.center,
                maxLines: 2,
                overflow: TextOverflow.ellipsis,
                style: const TextStyle(
                  fontSize: 12,
                  fontWeight: FontWeight.w600,
                  color: AppColors.n800,
                  height: 1.2,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Danh sách gợi ý lệnh hiện ngay trên ô nhập khi người dùng gõ "/".
class BotCommandSuggestions extends StatelessWidget {
  final List<BotCommandSpec> commands;
  final ValueChanged<BotCommandSpec> onSelected;

  const BotCommandSuggestions({
    super.key,
    required this.commands,
    required this.onSelected,
  });

  @override
  Widget build(BuildContext context) {
    if (commands.isEmpty) return const SizedBox.shrink();
    return Container(
      key: const ValueKey('bot-suggestions'),
      constraints: const BoxConstraints(maxHeight: 232),
      margin: const EdgeInsets.fromLTRB(10, 6, 10, 0),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: Colors.black.withValues(alpha: 0.08)),
        boxShadow: [
          BoxShadow(
            color: Colors.black.withValues(alpha: 0.06),
            blurRadius: 12,
            offset: const Offset(0, 4),
          ),
        ],
      ),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(14),
        child: ListView.separated(
          padding: EdgeInsets.zero,
          shrinkWrap: true,
          itemCount: commands.length,
          separatorBuilder: (_, __) => Divider(
            height: 0.5,
            thickness: 0.5,
            color: Colors.black.withValues(alpha: 0.06),
          ),
          itemBuilder: (_, i) {
            final c = commands[i];
            return InkWell(
              key: ValueKey('bot-suggest-${c.name}'),
              onTap: () => onSelected(c),
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 9),
                child: Row(
                  children: [
                    Container(
                      width: 32,
                      height: 32,
                      decoration: BoxDecoration(
                        color: AppColors.primary.withValues(alpha: 0.08),
                        borderRadius: BorderRadius.circular(9),
                      ),
                      child: Icon(c.icon, size: 18, color: AppColors.primary),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text.rich(
                            TextSpan(children: [
                              TextSpan(
                                text: c.name,
                                style: const TextStyle(
                                  fontWeight: FontWeight.w700,
                                  color: AppColors.primary,
                                ),
                              ),
                              TextSpan(
                                text: '  ${c.label}',
                                style: const TextStyle(
                                  fontWeight: FontWeight.w600,
                                  color: AppColors.n900,
                                ),
                              ),
                            ]),
                            style: const TextStyle(fontSize: 13.5),
                          ),
                          const SizedBox(height: 2),
                          Text(
                            c.sendDirectly ? 'Gửi ngay, không cần nhập thêm' : c.example,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                              fontSize: 12,
                              color: AppColors.n500,
                            ),
                          ),
                        ],
                      ),
                    ),
                    Icon(
                      c.sendDirectly
                          ? Icons.send_rounded
                          : c.sheet != null
                              ? Icons.edit_note_rounded
                              : Icons.keyboard_return_rounded,
                      size: 18,
                      color: AppColors.n400,
                    ),
                  ],
                ),
              ),
            );
          },
        ),
      ),
    );
  }
}

/// Dòng nhắc cú pháp khi đã gõ xong tên lệnh, ví dụ "/chi " → "/chi 240k Lẩu thái @Hùng @Lan".
class BotCommandSyntaxHint extends StatelessWidget {
  final BotCommandSpec spec;
  const BotCommandSyntaxHint({super.key, required this.spec});

  @override
  Widget build(BuildContext context) {
    return Container(
      key: const ValueKey('bot-syntax-hint'),
      width: double.infinity,
      padding: const EdgeInsets.fromLTRB(14, 6, 14, 2),
      child: Row(
        children: [
          Icon(spec.icon, size: 14, color: AppColors.n500),
          const SizedBox(width: 6),
          Expanded(
            child: Text(
              'Mẫu: ${spec.example}',
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(fontSize: 12, color: AppColors.n500),
            ),
          ),
        ],
      ),
    );
  }
}

/// Nội dung bong bóng cho tin nhắn gọi lệnh: icon + tên tiếng Việt + phần nội dung.
class BotCommandBubbleContent extends StatelessWidget {
  final BotCommandSummary summary;
  final bool isMine;

  const BotCommandBubbleContent({
    super.key,
    required this.summary,
    required this.isMine,
  });

  @override
  Widget build(BuildContext context) {
    final fg = isMine ? Colors.white : AppColors.n900;
    final sub = isMine ? Colors.white.withValues(alpha: 0.85) : AppColors.n600;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Container(
              padding: const EdgeInsets.all(4),
              decoration: BoxDecoration(
                color: isMine
                    ? Colors.white.withValues(alpha: 0.18)
                    : AppColors.primary.withValues(alpha: 0.08),
                borderRadius: BorderRadius.circular(7),
              ),
              child: Icon(
                summary.spec.icon,
                size: 15,
                color: isMine ? Colors.white : AppColors.primary,
              ),
            ),
            const SizedBox(width: 7),
            Flexible(
              child: Text(
                summary.spec.label,
                style: TextStyle(
                  fontSize: 14.5,
                  fontWeight: FontWeight.w700,
                  color: fg,
                ),
              ),
            ),
          ],
        ),
        if (summary.detail.isNotEmpty) ...[
          const SizedBox(height: 4),
          Text(
            summary.detail,
            style: TextStyle(fontSize: 14, height: 1.35, color: sub),
          ),
        ],
      ],
    );
  }
}
