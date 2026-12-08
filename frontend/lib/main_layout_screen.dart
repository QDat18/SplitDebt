// Trách nhiệm file: Điều phối bố cục chính và thanh điều hướng giữa các khu vực sau đăng nhập.

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'core/localization/app_strings.dart';
import 'core/navigation/deep_link_invite_handler.dart';
import 'core/widgets/adaptive_navigation_shell.dart';
import 'core/widgets/motion_kit.dart';
import 'features/home/dashboard_screen.dart';
import 'features/groups/screens/groups_screen.dart';
import 'features/history/history_screen.dart';
import 'features/profile/profile_screen.dart';
import 'features/expenses/create_expense_screen.dart';
import 'features/notifications/notification_badge_store.dart';
import 'features/notifications/push_notification_service.dart';
import 'features/settlements/live_settlement_screen.dart';

class MainLayoutScreen extends ConsumerStatefulWidget {
  const MainLayoutScreen({super.key});

  @override
  ConsumerState<MainLayoutScreen> createState() => _MainLayoutScreenState();
}

class _MainLayoutScreenState extends ConsumerState<MainLayoutScreen> {
  int _index = 0;
  final Set<int> _visited = {0};

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        DeepLinkInviteHandler.instance.attach(ref);
        PushNotificationService.instance.handleInitialMessage();
        NotificationBadgeStore.instance.startListening();
      }
    });
  }

  @override
  void dispose() {
    DeepLinkInviteHandler.instance.detach();
    super.dispose();
  }

  void _openCreateExpense() {
    Navigator.of(context).push(fintechRoute(const CreateExpenseScreen()));
  }

  void _openSettlement() {
    Navigator.of(context).push(fintechRoute(const GroupSettlementScreen()));
  }

  void _selectTab(int value) {
    if (_index == value) return;
    HapticFeedback.selectionClick();
    setState(() {
      _index = value;
      _visited.add(value);
    });
    NotificationBadgeStore.instance.refresh();
  }

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<NotificationBadgeCounts>(
      valueListenable: NotificationBadgeStore.instance.counts,
      builder: (context, badgeCounts, _) => AdaptiveNavigationShell(
        selectedIndex: _index,
        labels: [
          context.tr('Trang chủ', 'Home'),
          context.tr('Nhóm', 'Groups'),
          context.tr('Lịch sử', 'History'),
          context.tr('Cá nhân', 'Profile'),
        ],
        badges: badgeCounts.toNavList(),
        addLabel: context.tr('Thêm khoản chi', 'Add expense'),
        onSelect: _selectTab,
        onQuickAdd: _openCreateExpense,
        child: IndexedStack(
          index: _index,
          children: [
            DashboardScreen(
              onNavigateToCreateExpense: _openCreateExpense,
              onNavigateToSettlement: _openSettlement,
              onNavigateToGroups: () => _selectTab(1),
            ),
            if (_visited.contains(1))
              const GroupsScreen()
            else
              const SizedBox.shrink(),
            if (_visited.contains(2))
              const HistoryScreen(key: ValueKey('history'), history: true)
            else
              const SizedBox.shrink(),
            if (_visited.contains(3))
              const ProfileScreen()
            else
              const SizedBox.shrink(),
          ],
        ),
      ),
    );
  }
}
