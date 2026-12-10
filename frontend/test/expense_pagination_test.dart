// [PG-UI] Phân trang tab "Chi tiêu" trong màn nhóm: trang đầu 20 khoản, nút "Xem thêm", bộ lọc gọi lại server.

import 'dart:convert';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_dotenv/flutter_dotenv.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:split_debt/core/network/dio_client.dart';
import 'package:split_debt/features/groups/models/group_model.dart';
import 'package:split_debt/features/groups/providers/group_provider.dart';
import 'package:split_debt/features/groups/screens/group_detail_screen.dart';

class _Stub implements HttpClientAdapter {
  final List<RequestOptions> calls = [];

  Map<String, dynamic> _expense(int n) => {
        'id': n,
        'title': 'Khoản $n',
        'payerName': 'Khiêm',
        'expenseDate': '2026-12-10',
        'totalAmount': 10000,
        'confirmationStatus': 'PENDING_CONFIRMATION',
        'participants': [
          {'userId': 1, 'amount': 5000, 'approvalStatus': 'APPROVED'}
        ],
      };

  @override
  Future<ResponseBody> fetch(RequestOptions o, Stream<Uint8List>? _, Future<void>? __) async {
    calls.add(o);
    Object? body;
    if (o.path.endsWith('/users/me')) {
      body = {'status': 200, 'data': {'id': 1}};
    } else if (o.path.contains('/page')) {
      final page = int.parse('${o.queryParameters['page']}');
      final filter = '${o.queryParameters['filter']}';
      final total = filter == 'DISPUTED' ? 1 : 45;
      final start = page * 20;
      final ids = [for (var i = start; i < total && i < start + 20; i++) 45 - i];
      body = {
        'status': 200,
        'data': {
          'items': ids.map(_expense).toList(),
          'page': page,
          'size': 20,
          'totalElements': total,
          'hasMore': start + 20 < total,
          'groupTotalAmount': 450000,
          'groupExpenseCount': 45,
        }
      };
    } else if (o.path.contains('/debts')) {
      body = {'status': 200, 'data': {'totalToPay': 0, 'totalToReceive': 0}};
    } else {
      body = {'status': 200, 'data': []};
    }
    return ResponseBody.fromString(jsonEncode(body), 200, headers: {
      Headers.contentTypeHeader: [Headers.jsonContentType],
    });
  }

  @override
  void close({bool force = false}) {}
}

void main() {
  testWidgets('[PG-UI-01] Trang đầu 20 khoản, "Xem thêm" tải tiếp tới hết; lọc gọi server từ trang 0',
      (tester) async {
    SharedPreferences.setMockInitialValues({});
    dotenv.loadFromString(envString: 'API_BASE_URL=http://localhost:8081/api');
    tester.view.physicalSize = const Size(1080, 20000);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    final stub = _Stub();
    final oldAdapter = dioClient.httpClientAdapter;
    dioClient.httpClientAdapter = stub;
    addTearDown(() => dioClient.httpClientAdapter = oldAdapter);

    final group = GroupModel(id: '7', name: 'Ninh Bình', currentUserRole: 'OWNER', memberCount: 2);
    await tester.pumpWidget(ProviderScope(
      overrides: [groupMembersProvider('7').overrideWith((ref) async => [])],
      child: MaterialApp(home: GroupDetailScreen(group: group)),
    ));
    await tester.pumpAndSettle();

    expect(find.text('Khoản 45'), findsOneWidget, reason: 'Khoản mới nhất ở đầu');
    expect(find.text('Khoản 26'), findsOneWidget);
    expect(find.text('Khoản 25'), findsNothing, reason: 'Chưa tải trang 2');
    expect(find.text('Xem thêm (25 khoản)'), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('expenses-load-more')));
    await tester.pumpAndSettle();
    expect(find.text('Khoản 6'), findsOneWidget);
    expect(find.text('Xem thêm (5 khoản)'), findsOneWidget);

    await tester.tap(find.byKey(const ValueKey('expenses-load-more')));
    await tester.pumpAndSettle();
    expect(find.text('Khoản 1'), findsOneWidget);
    expect(find.byKey(const ValueKey('expenses-load-more')), findsNothing);
    expect(find.text('Đã hiện hết 45 khoản'), findsOneWidget);

    await tester.tap(find.text('Cần xem lại'));
    await tester.pumpAndSettle();
    final last = stub.calls.lastWhere((c) => c.path.contains('/page'));
    expect(last.queryParameters['filter'], 'DISPUTED');
    expect('${last.queryParameters['page']}', '0');
    expect(find.text('Khoản 45'), findsOneWidget);
    expect(find.text('Khoản 44'), findsNothing);
    expect(find.text('Đã hiện hết 1 khoản'), findsOneWidget);
  });
}
