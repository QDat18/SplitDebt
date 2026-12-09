import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/core/widgets/grouped_list.dart';
import 'package:split_debt/features/profile/notification_settings_screen.dart';
import 'package:split_debt/features/profile/user_preferences.dart';

class FakeRepo implements UserPreferencesRepository {
  UserPreferences prefs;
  FakeRepo(this.prefs);

  @override
  Future<UserPreferences> fetch() async => prefs;

  @override
  Future<UserPreferences> save(UserPreferences p) async {
    prefs = p;
    return p;
  }
}

void main() {
  testWidgets('renders all three notification switch tiles and toggles group message',
      (tester) async {
    final fake = FakeRepo(
      const UserPreferences(
        notifyOnDebtReminder: true,
        notifyOnSettlement: true,
        notifyOnGroupMessage: true,
      ),
    );

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          userPreferencesRepositoryProvider.overrideWithValue(fake),
        ],
        child: const MaterialApp(
          home: NotificationSettingsScreen(),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Nhắc thanh toán nợ'), findsOneWidget);
    expect(find.text('Cập nhật quyết toán'), findsOneWidget);
    expect(find.text('Tin nhắn nhóm'), findsOneWidget);

    final switchTiles = find.byType(GroupedSwitchTile);
    // 3 công tắc cũ + "Cảnh báo của nhóm" (Trợ lý cảnh báo tự động)
    expect(switchTiles, findsNWidgets(4));

    // Toggle group message switch (3rd switch)
    final groupSwitch = find.descendant(
      of: switchTiles.at(2),
      matching: find.byType(Switch),
    );
    expect(groupSwitch, findsOneWidget);
    await tester.tap(groupSwitch);
    await tester.pumpAndSettle();

    expect(fake.prefs.notifyOnGroupMessage, isFalse);
  });

  testWidgets('[AL-UI-03] toggles "Cảnh báo của nhóm" and saves notifyOnGroupAlerts',
      (tester) async {
    final fake = FakeRepo(const UserPreferences());

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          userPreferencesRepositoryProvider.overrideWithValue(fake),
        ],
        child: const MaterialApp(
          home: NotificationSettingsScreen(),
        ),
      ),
    );
    await tester.pumpAndSettle();

    expect(find.text('Cảnh báo của nhóm'), findsOneWidget);
    final alertSwitch = find.descendant(
      of: find.byKey(const ValueKey('pref-group-alerts')),
      matching: find.byType(Switch),
    );
    await tester.tap(alertSwitch);
    await tester.pumpAndSettle();

    expect(fake.prefs.notifyOnGroupAlerts, isFalse);
    expect(fake.prefs.notifyOnGroupMessage, isTrue);
  });
}
