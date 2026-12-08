import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/core/widgets/adaptive_navigation_shell.dart';
import 'package:split_debt/features/notifications/notification_badge_store.dart';

void main() {
  test('NotificationBadgeCounts categorizes unread items per navbar tab', () {
    final counts = NotificationBadgeCounts.fromNotifications([
      {'id': 1, 'type': 'GROUP_BOARD_POST', 'isRead': false},
      {'id': 2, 'type': 'GROUP_MESSAGE', 'isRead': false},
      {'id': 3, 'type': 'SETTLEMENT_NUDGE', 'isRead': false},
      {'id': 4, 'type': 'SYSTEM_ALERT', 'isRead': false},
      {'id': 5, 'type': 'GROUP_BOARD_POST', 'isRead': true},
    ]);

    expect(counts.total, 4);
    expect(counts.groups, 2);
    expect(counts.history, 1);
    expect(counts.home, 1);
    expect(counts.profile, 0);
    expect(counts.toNavList(), [1, 2, 1, 0]);
  });

  testWidgets('AdaptiveNavigationShell renders badge counts on tabs',
      (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: const MediaQueryData(size: Size(390, 844)),
          child: AdaptiveNavigationShell(
            selectedIndex: 0,
            labels: const ['Trang chủ', 'Nhóm', 'Lịch sử', 'Cá nhân'],
            badges: const [0, 3, 2, 0],
            addLabel: 'Thêm khoản chi',
            onSelect: (_) {},
            onQuickAdd: () {},
            child: const SizedBox.shrink(),
          ),
        ),
      ),
    );

    expect(find.text('3'), findsOneWidget);
    expect(find.text('2'), findsOneWidget);
  });
}

