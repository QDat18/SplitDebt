// Trách nhiệm file: Mở đúng màn hình từ nút trên thẻ cảnh báo ("app://...") và từ thông báo đẩy GROUP_ALERT_*.
//
// Các liên kết backend gửi (AlertCards.java):
//   app://settlements?groupId=1         → màn hình thanh toán của nhóm
//   app://expense?groupId=1&expenseId=9 → chi tiết khoản chi
//   app://fund?groupId=1                → quỹ nhóm
//   app://group?groupId=1               → trang nhóm

import 'package:flutter/material.dart';

import '../../core/network/dio_client.dart';
import '../expenses/expense_read_screen.dart';
import '../groups/models/group_model.dart';
import '../groups/screens/group_detail_screen.dart';
import '../groups/screens/group_fund_screen.dart';
import '../settlements/live_settlement_screen.dart';

bool isAppLink(String command) => command.startsWith('app://');

/// Loại thông báo đẩy của trợ lý cảnh báo.
bool isAlertNotificationType(String? type) =>
    type != null && type.startsWith('GROUP_ALERT_');

/// Chuyển dữ liệu push GROUP_ALERT_* thành liên kết app://.
String? alertLinkFromPush(Map<String, dynamic> data) {
  final type = data['type']?.toString();
  final groupId = data['groupId']?.toString();
  if (!isAlertNotificationType(type) || groupId == null) return null;
  switch (type) {
    case 'GROUP_ALERT_OVERDUE_DEBT':
    case 'GROUP_ALERT_PENDING_CONFIRMATION':
    case 'GROUP_ALERT_WEEKLY_SUMMARY':
      return 'app://settlements?groupId=$groupId';
    case 'GROUP_ALERT_ANOMALOUS_EXPENSE':
      final expenseId = data['expenseId']?.toString();
      return expenseId != null
          ? 'app://expense?groupId=$groupId&expenseId=$expenseId'
          : 'app://group?groupId=$groupId';
    case 'GROUP_ALERT_FUND_LOW':
      return 'app://fund?groupId=$groupId';
    default:
      return 'app://group?groupId=$groupId';
  }
}

Map<String, dynamic>? _unwrap(dynamic raw) {
  final data = raw is Map && raw['data'] is Map ? raw['data'] : raw;
  return data is Map ? Map<String, dynamic>.from(data) : null;
}

Future<GroupModel?> _fetchGroup(int groupId) async {
  try {
    final res = await dioClient.get('/groups/$groupId');
    final data = _unwrap(res.data);
    return data != null ? GroupModel.fromJson(data) : null;
  } catch (_) {
    return null;
  }
}

/// Mở màn hình theo liên kết app://. Trả về false nếu liên kết không hợp lệ.
Future<bool> openAppLink(NavigatorState nav, String command) async {
  final uri = Uri.tryParse(command);
  if (uri == null || uri.scheme != 'app') return false;
  final groupId = int.tryParse(uri.queryParameters['groupId'] ?? '');
  if (groupId == null) return false;
  try {
    switch (uri.host) {
      case 'settlements':
        nav.push(MaterialPageRoute(
          builder: (_) => GroupSettlementScreen(groupId: groupId),
        ));
        return true;
      case 'fund':
        final group = await _fetchGroup(groupId);
        nav.push(MaterialPageRoute(
          builder: (_) => GroupFundScreen(
            groupId: groupId,
            groupName: group?.name ?? 'Quỹ nhóm',
          ),
        ));
        return true;
      case 'expense':
        final expenseId = int.tryParse(uri.queryParameters['expenseId'] ?? '');
        if (expenseId == null) return false;
        final res = await dioClient.get('/v1/expenses/$expenseId');
        final expense = _unwrap(res.data);
        if (expense == null) return false;
        nav.push(MaterialPageRoute(
          builder: (_) => ExpenseReadScreen(expense: expense),
        ));
        return true;
      case 'group':
        final group = await _fetchGroup(groupId);
        if (group == null) return false;
        nav.push(MaterialPageRoute(
          builder: (_) => GroupDetailScreen(group: group),
        ));
        return true;
    }
  } catch (e) {
    debugPrint('Alert link warning: $e');
  }
  return false;
}
