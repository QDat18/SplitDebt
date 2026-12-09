// Trách nhiệm file: Màn hình "Lịch sử cảnh báo" của nhóm (30 ngày gần nhất).
// Nhắc nợ riêng chỉ hiện với người nhận; cảnh báo chung ai trong nhóm cũng thấy (backend đã lọc).

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../core/localization/app_strings.dart';
import '../../core/theme/app_colors.dart';
import '../chat/chat_models.dart';
import 'alert_card.dart';
import 'alert_links.dart';
import 'alert_models.dart';
import 'alert_repository.dart';

class GroupAlertHistoryScreen extends ConsumerStatefulWidget {
  final int groupId;
  final String groupName;

  /// Cho phép test thay hành vi mở liên kết.
  final Future<bool> Function(NavigatorState nav, String command)? linkOpener;

  const GroupAlertHistoryScreen({
    super.key,
    required this.groupId,
    required this.groupName,
    this.linkOpener,
  });

  @override
  ConsumerState<GroupAlertHistoryScreen> createState() =>
      _GroupAlertHistoryScreenState();
}

class _GroupAlertHistoryScreenState
    extends ConsumerState<GroupAlertHistoryScreen> {
  final _time = DateFormat('HH:mm dd/MM');
  List<GroupAlertItem>? _items;
  Object? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() => _error = null);
    try {
      final items = await ref.read(alertRepositoryProvider).history(widget.groupId);
      if (mounted) setState(() => _items = items);
    } catch (e) {
      if (mounted) setState(() => _error = e);
    }
  }

  void _open(String command) {
    final opener = widget.linkOpener ?? openAppLink;
    opener(Navigator.of(context), command);
  }

  @override
  Widget build(BuildContext context) {
    final items = _items;
    return Scaffold(
      backgroundColor: AppColors.n100,
      appBar: AppBar(
        title: Text(context.tr('Lịch sử cảnh báo', 'Alert history')),
        backgroundColor: AppColors.n100,
        elevation: 0,
        scrolledUnderElevation: 0,
      ),
      body: items == null
          ? Center(
              child: _error == null
                  ? const CircularProgressIndicator.adaptive()
                  : TextButton(
                      onPressed: _load,
                      child: Text(context.tr('Không tải được. Thử lại', 'Failed to load. Retry')),
                    ),
            )
          : RefreshIndicator(
              onRefresh: _load,
              child: items.isEmpty
                  ? ListView(
                      children: [
                        const SizedBox(height: 120),
                        const Icon(Icons.notifications_none_rounded,
                            size: 48, color: AppColors.n400),
                        const SizedBox(height: 12),
                        Center(
                          child: Text(
                            context.tr('Chưa có cảnh báo nào trong 30 ngày qua',
                                'No alerts in the last 30 days'),
                            style: const TextStyle(color: AppColors.n600),
                          ),
                        ),
                      ],
                    )
                  : ListView.separated(
                      padding: const EdgeInsets.all(16),
                      itemCount: items.length,
                      separatorBuilder: (_, __) => const SizedBox(height: 12),
                      itemBuilder: (_, i) {
                        final item = items[i];
                        final card = item.card ??
                            BotCardData(kind: 'ALERT_INFO', title: item.title);
                        return AlertCardView(
                          card: card,
                          timeLabel: item.createdAt != null
                              ? _time.format(item.createdAt!.toLocal())
                              : null,
                          onOpen: _open,
                        );
                      },
                    ),
            ),
    );
  }
}
