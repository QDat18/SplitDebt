// Kiểm thử giao diện gọi lệnh bot: gợi ý khi gõ "/", bảng lệnh ⚡, bong bóng lệnh gọn.

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/features/chat/bot_command_catalog.dart';
import 'package:split_debt/features/chat/chat_models.dart';
import 'package:split_debt/features/chat/chat_notifier.dart';
import 'package:split_debt/features/chat/chat_repository.dart';
import 'package:split_debt/features/chat/group_chat_screen.dart';
import 'package:split_debt/features/groups/models/group_model.dart';

class _Repo implements ChatRepository {
  List<ChatMessage> initial = [];
  String? lastSent;

  @override
  Future<MessagePage> latest(int groupId, {int limit = 30}) async =>
      MessagePage(messages: initial, hasMore: false);

  @override
  Future<List<ChatMessage>> after(int groupId, int afterId) async => [];

  @override
  Future<MessagePage> before(int groupId, int beforeId, {int limit = 30}) async =>
      MessagePage(messages: [], hasMore: false);

  @override
  Future<ChatMessage> send(int groupId, String content, String clientMessageId) async {
    lastSent = content;
    return ChatMessage(
      id: 99,
      groupId: groupId,
      senderId: 1,
      senderName: 'Tôi',
      content: content,
      clientMessageId: clientMessageId,
      createdAt: DateTime.now(),
      status: ChatStatus.sent,
    );
  }

  @override
  Future<void> markRead(int groupId, int lastMessageId) async {}
}

final _group = GroupModel(id: '10', name: 'Nhóm Test', currentUserRole: 'MEMBER', memberCount: 3);

Future<_Repo> _pumpChat(WidgetTester tester, {List<ChatMessage> messages = const []}) async {
  tester.view.physicalSize = const Size(1080, 2400);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);
  final repo = _Repo()..initial = messages;
  await tester.pumpWidget(ProviderScope(
    overrides: [
      chatRepositoryProvider.overrideWithValue(repo),
      chatCurrentUserIdProvider.overrideWith((ref) => Future.value(1)),
    ],
    child: MaterialApp(home: GroupChatScreen(group: _group)),
  ));
  await tester.pumpAndSettle();
  return repo;
}

void main() {
  group('Danh mục lệnh', () {
    test('Gõ "/" gợi ý đủ lệnh, gõ thêm thì lọc theo tên và tên tiếng Việt', () {
      expect(suggestBotCommands('/').length, botCommands.length);
      final ch = suggestBotCommands('/ch').map((c) => c.name).toList();
      expect(ch, containsAll(['/chi', '/chot', '/chiquy']));
      expect(suggestBotCommands('/so').first.name, '/sodu');
      expect(suggestBotCommands('/nhac').map((c) => c.name), contains('/nhacno'));
      expect(suggestBotCommands('/undo').map((c) => c.name), contains('/huy'));
      expect(suggestBotCommands('/chi 240k'), isEmpty, reason: 'Đã gõ xong tên lệnh');
      expect(suggestBotCommands('xin chào'), isEmpty);
    });

    test('Tóm tắt tin gọi lệnh để hiển thị gọn', () {
      final chi = summarizeBotCommand('/chi 240k Lẩu thái @An')!;
      expect(chi.spec.label, 'Chia tiền');
      expect(chi.detail, '240k Lẩu thái @An');
      expect(summarizeBotCommand('/sodu')!.spec.label, 'Xem số dư');
      expect(summarizeBotCommand('/sodu')!.detail, isEmpty);
      expect(summarizeBotCommand('/hoantac')!.spec.name, '/huy');
      expect(summarizeBotCommand('@bot chia 300k')!.spec.label, 'Hỏi AI');
      expect(summarizeBotCommand('/khonglenhnay'), isNull);
      expect(summarizeBotCommand('Chào cả nhóm'), isNull);
      expect(typingBotCommand('/vote Ăn gì')!.name, '/vote');
    });
  });

  testWidgets('Gõ "/so" hiện gợi ý, bấm "Xem số dư" gửi ngay /sodu', (tester) async {
    final repo = await _pumpChat(tester);
    expect(find.byKey(const ValueKey('bot-suggestions')), findsNothing);

    await tester.enterText(find.byType(TextField), '/so');
    await tester.pump();
    expect(find.byKey(const ValueKey('bot-suggestions')), findsOneWidget);
    expect(find.text('Tất cả lệnh'), findsNothing, reason: 'Dải nút ẩn khi đang gợi ý');

    await tester.tap(find.byKey(const ValueKey('bot-suggest-/sodu')));
    await tester.pumpAndSettle();
    expect(repo.lastSent, '/sodu');
    expect(find.byKey(const ValueKey('bot-suggestions')), findsNothing);
  });

  testWidgets('Chọn lệnh cần nhập thêm (/thongbao) thì điền sẵn và hiện dòng mẫu', (tester) async {
    final repo = await _pumpChat(tester);
    await tester.enterText(find.byType(TextField), '/thong');
    await tester.pump();
    await tester.tap(find.byKey(const ValueKey('bot-suggest-/thongbao')));
    await tester.pumpAndSettle();

    expect(repo.lastSent, isNull, reason: 'Chưa gửi, chờ người dùng gõ nội dung');
    final field = tester.widget<TextField>(find.byType(TextField));
    expect(field.controller!.text, '/thongbao ');
    expect(find.byKey(const ValueKey('bot-syntax-hint')), findsOneWidget);
  });

  testWidgets('Nút ⚡ mở bảng lệnh chia nhóm, chọn "Xén nợ" gửi /chot', (tester) async {
    final repo = await _pumpChat(tester);
    await tester.tap(find.byKey(const ValueKey('bot-palette-button')));
    await tester.pumpAndSettle();

    expect(find.text('Lệnh của bot'), findsOneWidget);
    expect(find.text('Chi tiêu'), findsOneWidget);
    expect(find.text('Công nợ'), findsOneWidget);
    expect(find.text('Quỹ và nhóm'), findsOneWidget);
    expect(find.byKey(const ValueKey('bot-palette-ai')), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('bot-palette-/chot')));
    await tester.pumpAndSettle();
    expect(repo.lastSent, '/chot');
  });

  testWidgets('Tin gọi lệnh hiện thành bong bóng gọn thay cho chữ "/chi ..."', (tester) async {
    await _pumpChat(tester, messages: [
      ChatMessage(
        id: 1,
        groupId: 10,
        senderId: 2,
        senderName: 'Bạn A',
        content: '/chi 240k Lẩu thái @An',
        clientMessageId: 'c1',
        createdAt: DateTime.now(),
        status: ChatStatus.sent,
      ),
      ChatMessage(
        id: 2,
        groupId: 10,
        senderId: 1,
        senderName: 'Tôi',
        content: '/sodu',
        clientMessageId: 'c2',
        createdAt: DateTime.now(),
        status: ChatStatus.sent,
      ),
    ]);

    expect(find.text('Chia tiền'), findsWidgets);
    expect(find.text('240k Lẩu thái @An'), findsOneWidget);
    expect(find.text('/chi 240k Lẩu thái @An'), findsNothing);
    expect(find.text('Xem số dư'), findsOneWidget);
    expect(find.text('/sodu'), findsNothing);
  });
}
