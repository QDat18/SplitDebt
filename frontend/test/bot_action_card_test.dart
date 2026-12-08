import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/features/chat/bot_action_repository.dart';
import 'package:split_debt/features/chat/chat_models.dart';
import 'package:split_debt/features/chat/chat_notifier.dart';
import 'package:split_debt/features/chat/chat_repository.dart';
import 'package:split_debt/features/chat/group_chat_screen.dart';
import 'package:split_debt/features/groups/models/group_model.dart';

class _FakeChatRepository implements ChatRepository {
  List<ChatMessage> initial = [];
  String? lastSent;

  @override
  Future<MessagePage> latest(int groupId, {int limit = 30}) async =>
      MessagePage(messages: initial, hasMore: false);

  @override
  Future<List<ChatMessage>> after(int groupId, int afterId) async => [];

  @override
  Future<MessagePage> before(int groupId, int beforeId,
          {int limit = 30}) async =>
      const MessagePage(messages: [], hasMore: false);

  @override
  Future<ChatMessage> send(
      int groupId, String content, String clientMessageId) async {
    lastSent = content;
    return ChatMessage(
      id: 500,
      groupId: groupId,
      senderId: 1,
      senderName: 'Tôi',
      content: content,
      clientMessageId: clientMessageId,
      createdAt: DateTime.now(),
    );
  }

  @override
  Future<void> markRead(int groupId, int lastMessageId) async {}
}

class _FakeBotActionRepository extends BotActionRepository {
  _FakeBotActionRepository() : super(Dio());

  final calls = <String>[];

  @override
  Future<BotAction> run(int groupId, int actionId, BotActionVerb verb) async {
    calls.add('${verb.name}:$actionId');
    final now = DateTime.now();
    return BotAction(
      id: actionId,
      actionType: 'CREATE_EXPENSE',
      status: verb == BotActionVerb.confirm
          ? 'CONFIRMED'
          : verb == BotActionVerb.cancel
              ? 'CANCELLED'
              : 'UNDONE',
      requesterId: 1,
      undoableUntil: verb == BotActionVerb.confirm
          ? now.add(const Duration(minutes: 10))
          : null,
    );
  }
}

ChatMessage _card(
  Map<String, dynamic> payload, {
  Map<String, dynamic>? action,
  int id = 7,
}) {
  return ChatMessage.fromJson({
    'id': id,
    'groupId': 10,
    'senderId': 99,
    'senderName': 'SplitDebt Bot',
    'content': '🤖 [SplitDebt Bot] ${payload['title']}',
    'createdAt': DateTime.now().toIso8601String(),
    'clientMessageId': 'bot-$id',
    'type': 'BOT_CARD',
    'payload': payload,
    'action': action,
  });
}

Map<String, dynamic> _pendingAction(int requesterId) => {
      'id': 42,
      'actionType': 'CREATE_EXPENSE',
      'status': 'PENDING',
      'requesterId': requesterId,
      'expiresAt':
          DateTime.now().add(const Duration(minutes: 9)).toIso8601String(),
    };

const _confirmPayload = {
  'kind': 'CONFIRM',
  'title': 'Tạo khoản chi "Lẩu thái"?',
  'lines': ['• Tổng tiền: 300,000 đ (Khiêm trả)'],
  'actionId': 42,
  'options': [],
};

void main() {
  final group = GroupModel(
    id: '10',
    name: 'Nhóm Đà Lạt',
    currentUserRole: 'OWNER',
    memberCount: 3,
  );

  Future<(_FakeChatRepository, _FakeBotActionRepository)> pump(
    WidgetTester tester,
    List<ChatMessage> messages,
  ) async {
    final chatRepo = _FakeChatRepository()..initial = messages;
    final botRepo = _FakeBotActionRepository();
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          chatRepositoryProvider.overrideWithValue(chatRepo),
          chatCurrentUserIdProvider.overrideWith((ref) => Future.value(1)),
          botActionRepositoryProvider.overrideWithValue(botRepo),
        ],
        child: MaterialApp(home: GroupChatScreen(group: group)),
      ),
    );
    await tester.pumpAndSettle();
    return (chatRepo, botRepo);
  }

  test('parses card payload and action from JSON', () {
    final m = _card(_confirmPayload, action: _pendingAction(1));
    expect(m.type, 'BOT_CARD');
    expect(m.botCard?.kind, 'CONFIRM');
    expect(m.botCard?.actionId, 42);
    expect(m.botAction?.status, 'PENDING');
    expect(m.botAction?.isPendingFor(1, DateTime.now()), isTrue);
    expect(m.botAction?.isPendingFor(2, DateTime.now()), isFalse);
  });

  test('old text messages still parse without payload', () {
    final m = ChatMessage.fromJson({
      'id': 1,
      'groupId': 10,
      'senderId': 2,
      'senderName': 'An',
      'content': 'hello',
      'clientMessageId': 'c1',
    });
    expect(m.type, 'TEXT');
    expect(m.botCard, isNull);
    expect(m.botAction, isNull);
  });

  testWidgets('requester confirms, then can undo', (tester) async {
    final (_, botRepo) =
        await pump(tester, [_card(_confirmPayload, action: _pendingAction(1))]);

    expect(find.text('Xác nhận'), findsOneWidget);
    expect(find.text('Hủy'), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('bot-confirm')));
    await tester.pumpAndSettle();

    expect(botRepo.calls, ['confirm:42']);
    expect(find.text('Xác nhận'), findsNothing);
    expect(find.text('Cần xác nhận'), findsNothing);
    expect(find.text('Đã xác nhận'), findsWidgets);
    expect(find.byKey(const ValueKey('bot-undo')), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('bot-undo')));
    await tester.pumpAndSettle();
    expect(botRepo.calls, ['confirm:42', 'undo:42']);
    expect(find.text('Đã hoàn tác'), findsOneWidget);
  });

  testWidgets('other members see waiting status, no buttons', (tester) async {
    await pump(tester, [_card(_confirmPayload, action: _pendingAction(2))]);
    expect(find.byKey(const ValueKey('bot-confirm')), findsNothing);
    expect(find.text('Đang chờ người gõ lệnh xác nhận'), findsOneWidget);
  });

  testWidgets('cancel marks card as cancelled', (tester) async {
    final (_, botRepo) =
        await pump(tester, [_card(_confirmPayload, action: _pendingAction(1))]);
    await tester.tap(find.byKey(const ValueKey('bot-cancel')));
    await tester.pumpAndSettle();
    expect(botRepo.calls, ['cancel:42']);
    expect(find.text('Đã hủy'), findsOneWidget);
  });

  testWidgets('choice card sends the chosen command', (tester) async {
    final (chatRepo, _) = await pump(tester, [
      _card({
        'kind': 'CHOICE',
        'title': '"@hung" là ai?',
        'lines': ['Có 2 người trong nhóm khớp với tên này.'],
        'actionId': null,
        'options': [
          {'label': 'Nguyễn Văn Hùng', 'command': '/chi 100k Cafe @NguyễnVănHùng'},
          {'label': 'Trần Hưng', 'command': '/chi 100k Cafe @TrầnHưng'},
        ],
      }),
    ]);
    await tester.tap(find.text('Trần Hưng'));
    await tester.pumpAndSettle();
    // _sendBotCommand hẹn 350ms để lấy câu trả lời của bot
    await tester.pump(const Duration(seconds: 1));
    expect(chatRepo.lastSent, '/chi 100k Cafe @TrầnHưng');
    await tester.pumpWidget(const SizedBox());
  });
}
