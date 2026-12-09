// Kiểm thử giao diện "Trợ lý cảnh báo tự động" (mã AL-UI trong docs/testing/BAO_CAO_KIEM_THU.md).

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/features/alerts/alert_card.dart';
import 'package:split_debt/features/alerts/alert_history_screen.dart';
import 'package:split_debt/features/alerts/alert_links.dart';
import 'package:split_debt/features/alerts/alert_models.dart';
import 'package:split_debt/features/alerts/alert_repository.dart';
import 'package:split_debt/features/alerts/alert_settings_screen.dart';
import 'package:split_debt/features/chat/chat_models.dart';

class FakeAlertRepository implements AlertRepository {
  GroupAlertSettings settings;
  List<GroupAlertItem> items;
  int saveCount = 0;

  FakeAlertRepository(this.settings, {this.items = const []});

  @override
  Future<GroupAlertSettings> fetchSettings(int groupId) async => settings;

  @override
  Future<GroupAlertSettings> saveSettings(int groupId, GroupAlertSettings s) async {
    saveCount++;
    settings = s;
    return s;
  }

  @override
  Future<List<GroupAlertItem>> history(int groupId, {int days = 30}) async => items;
}

const _warnCard = BotCardData(
  kind: 'ALERT_WARN',
  title: 'Nhóm đã dùng 83% ngân sách tháng 12',
  lines: ['• Đã chi 2,500,000 đ / ngân sách 3,000,000 đ (83%)'],
  options: [BotCardOption(label: 'Xem nhóm', command: 'app://group?groupId=7')],
);

/// Màn cấu hình dài: dùng màn hình test cao để mọi dòng đều được dựng.
void _tallScreen(WidgetTester tester) {
  tester.view.physicalSize = const Size(1080, 3200);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);
}

Widget _wrap(Widget child, FakeAlertRepository repo) => ProviderScope(
      overrides: [alertRepositoryProvider.overrideWithValue(repo)],
      child: MaterialApp(home: child),
    );

void main() {
  testWidgets('[AL-UI-01] Thẻ ALERT_WARN hiện tiêu đề, nội dung, màu theo mức và nút mở màn hình',
      (tester) async {
    String? opened;
    await tester.pumpWidget(MaterialApp(
      home: Scaffold(
        body: AlertCardView(card: _warnCard, onOpen: (c) => opened = c),
      ),
    ));

    expect(find.text('Cảnh báo'), findsOneWidget);
    expect(find.text('Nhóm đã dùng 83% ngân sách tháng 12'), findsOneWidget);
    expect(find.textContaining('2,500,000'), findsOneWidget);
    expect(find.byIcon(Icons.warning_amber_rounded), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('alert-option-Xem nhóm')));
    expect(opened, 'app://group?groupId=7');

    final info = alertKindMeta('ALERT_INFO')!;
    final warn = alertKindMeta('ALERT_WARN')!;
    final danger = alertKindMeta('ALERT_DANGER')!;
    expect({info.accent, warn.accent, danger.accent}.length, 3,
        reason: 'Ba mức cảnh báo có ba màu khác nhau');
    expect(alertKindMeta('RESULT'), isNull);
    expect(isAlertKind('ALERT_DANGER'), isTrue);
  });

  testWidgets('[AL-UI-02] MEMBER (canEdit=false) chỉ xem được cấu hình, không sửa được',
      (tester) async {
    _tallScreen(tester);
    final repo = FakeAlertRepository(const GroupAlertSettings(canEdit: false));
    await tester.pumpWidget(_wrap(
        const GroupAlertSettingsScreen(groupId: 7, groupName: 'Đà Lạt'), repo));
    await tester.pumpAndSettle();

    expect(find.text('Cảnh báo tự động'), findsOneWidget);
    expect(find.textContaining('Chỉ trưởng nhóm hoặc quản trị viên'), findsOneWidget);
    final master = tester.widget<Switch>(find.descendant(
      of: find.byKey(const ValueKey('alert-switch-master')),
      matching: find.byType(Switch),
    ));
    expect(master.onChanged, isNull);

    await tester.tap(find.byKey(const ValueKey('alert-switch-budget')));
    await tester.tap(find.byKey(const ValueKey('alert-number-overdueDays')));
    await tester.pumpAndSettle();
    expect(repo.saveCount, 0);
    expect(find.byType(AlertDialog), findsNothing);
  });

  testWidgets('[AL-UI-02b] OWNER/ADMIN (canEdit=true) tắt được một loại cảnh báo',
      (tester) async {
    _tallScreen(tester);
    final repo = FakeAlertRepository(const GroupAlertSettings(canEdit: true));
    await tester.pumpWidget(_wrap(
        const GroupAlertSettingsScreen(groupId: 7, groupName: 'Đà Lạt'), repo));
    await tester.pumpAndSettle();

    await tester.tap(find.descendant(
      of: find.byKey(const ValueKey('alert-switch-weekly')),
      matching: find.byType(Switch),
    ));
    await tester.pumpAndSettle();
    expect(repo.saveCount, 1);
    expect(repo.settings.weeklySummaryEnabled, isFalse);
    expect(repo.settings.budgetEnabled, isTrue);
  });

  testWidgets('[AL-UI-04] Lịch sử cảnh báo vẽ lại thẻ và mở liên kết khi bấm nút',
      (tester) async {
    final repo = FakeAlertRepository(const GroupAlertSettings(), items: [
      GroupAlertItem(
        id: 1,
        type: 'BUDGET',
        title: _warnCard.title,
        card: _warnCard,
        createdAt: DateTime(2026, 12, 9, 20, 0),
      ),
    ]);
    String? opened;
    await tester.pumpWidget(_wrap(
      GroupAlertHistoryScreen(
        groupId: 7,
        groupName: 'Đà Lạt',
        linkOpener: (nav, command) async {
          opened = command;
          return true;
        },
      ),
      repo,
    ));
    await tester.pumpAndSettle();

    expect(find.byKey(const ValueKey('alert-card-ALERT_WARN')), findsOneWidget);
    expect(find.text('20:00 09/12'), findsOneWidget);
    await tester.tap(find.byKey(const ValueKey('alert-option-Xem nhóm')));
    expect(opened, 'app://group?groupId=7');
  });

  test('[AL-UI-05] Push GROUP_ALERT_* chuyển thành đúng liên kết màn hình', () {
    expect(alertLinkFromPush({'type': 'GROUP_ALERT_OVERDUE_DEBT', 'groupId': '3'}),
        'app://settlements?groupId=3');
    expect(
        alertLinkFromPush(
            {'type': 'GROUP_ALERT_ANOMALOUS_EXPENSE', 'groupId': '3', 'expenseId': '9'}),
        'app://expense?groupId=3&expenseId=9');
    expect(alertLinkFromPush({'type': 'GROUP_ALERT_FUND_LOW', 'groupId': '3'}),
        'app://fund?groupId=3');
    expect(alertLinkFromPush({'type': 'GROUP_ALERT_BUDGET', 'groupId': '3'}),
        'app://group?groupId=3');
    expect(alertLinkFromPush({'type': 'SETTLEMENT_PAID', 'groupId': '3'}), isNull);
  });

  test('[AL-UI-06] GroupAlertSettings đọc đúng JSON từ API', () {
    final s = GroupAlertSettings.fromJson({
      'alertsEnabled': true,
      'budgetEnabled': false,
      'overdueDays': 5,
      'anomalyMultiplier': 2.5,
      'fundLowThreshold': 50000,
      'monthlyBudgetLimit': 3000000,
      'canEdit': true,
    });
    expect(s.budgetEnabled, isFalse);
    expect(s.overdueDays, 5);
    expect(s.anomalyMultiplier, 2.5);
    expect(s.monthlyBudgetLimit, 3000000);
    expect(s.canEdit, isTrue);
    expect(s.toJson().containsKey('canEdit'), isFalse);
  });
}
