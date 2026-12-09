// Trách nhiệm file: Vẽ một thẻ cảnh báo (dùng ở màn Lịch sử cảnh báo; thẻ trong chat dùng chung bảng màu alertKindMeta).

import 'package:flutter/material.dart';

import '../../core/theme/app_colors.dart';
import '../chat/chat_models.dart';
import 'alert_models.dart';

class AlertCardView extends StatelessWidget {
  final BotCardData card;
  final String? timeLabel;

  /// Gọi khi bấm nút trên thẻ, nhận liên kết app://...
  final void Function(String command)? onOpen;

  const AlertCardView({
    super.key,
    required this.card,
    this.timeLabel,
    this.onOpen,
  });

  @override
  Widget build(BuildContext context) {
    final meta = alertKindMeta(card.kind) ?? alertKindMeta('ALERT_INFO')!;
    return Container(
      key: ValueKey('alert-card-${card.kind}'),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: meta.accent.withValues(alpha: 0.25)),
      ),
      clipBehavior: Clip.antiAlias,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(
            width: double.infinity,
            color: meta.headerBg,
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
            child: Row(
              children: [
                Icon(meta.icon, size: 16, color: meta.accent),
                const SizedBox(width: 6),
                Expanded(
                  child: Text(
                    meta.title,
                    style: TextStyle(
                      fontSize: 12.5,
                      fontWeight: FontWeight.w700,
                      color: meta.accent,
                    ),
                  ),
                ),
                if (card.viaAi)
                  Text('✨ AI',
                      style: TextStyle(fontSize: 11, color: meta.accent)),
                if (timeLabel != null) ...[
                  const SizedBox(width: 8),
                  Text(timeLabel!,
                      style:
                          const TextStyle(fontSize: 11, color: AppColors.n500)),
                ],
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(12, 10, 12, 10),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  card.title,
                  style: const TextStyle(
                    fontSize: 14,
                    fontWeight: FontWeight.w700,
                    color: AppColors.n900,
                  ),
                ),
                const SizedBox(height: 4),
                for (final line in card.lines)
                  Padding(
                    padding: const EdgeInsets.only(top: 2),
                    child: Text(
                      line,
                      style: const TextStyle(
                          fontSize: 13, height: 1.35, color: AppColors.n800),
                    ),
                  ),
                if (card.options.isNotEmpty) ...[
                  const SizedBox(height: 8),
                  AlertCardButtons(
                    card: card,
                    accent: meta.accent,
                    onOpen: onOpen,
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }
}

/// Hàng nút của thẻ cảnh báo (cũng dùng trong chat nhóm).
class AlertCardButtons extends StatelessWidget {
  final BotCardData card;
  final Color accent;
  final void Function(String command)? onOpen;

  const AlertCardButtons({
    super.key,
    required this.card,
    required this.accent,
    this.onOpen,
  });

  @override
  Widget build(BuildContext context) {
    return Wrap(
      spacing: 6,
      runSpacing: 6,
      children: [
        for (final o in card.options)
          OutlinedButton.icon(
            key: ValueKey('alert-option-${o.label}'),
            style: OutlinedButton.styleFrom(
              foregroundColor: accent,
              side: BorderSide(color: accent.withValues(alpha: 0.5)),
              visualDensity: VisualDensity.compact,
            ),
            onPressed: onOpen == null ? null : () => onOpen!(o.command),
            icon: const Icon(Icons.open_in_new_rounded, size: 15),
            label: Text(o.label),
          ),
      ],
    );
  }
}
