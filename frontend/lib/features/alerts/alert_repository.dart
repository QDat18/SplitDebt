// Trách nhiệm file: Gọi API cấu hình và lịch sử của "Trợ lý cảnh báo tự động".

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/dio_client.dart';
import 'alert_models.dart';

abstract class AlertRepository {
  Future<GroupAlertSettings> fetchSettings(int groupId);
  Future<GroupAlertSettings> saveSettings(int groupId, GroupAlertSettings s);
  Future<List<GroupAlertItem>> history(int groupId, {int days = 30});
}

class DioAlertRepository implements AlertRepository {
  final Dio dio;
  DioAlertRepository(this.dio);

  static dynamic _data(Response res) {
    final raw = res.data;
    return raw is Map && raw.containsKey('data') ? raw['data'] : raw;
  }

  @override
  Future<GroupAlertSettings> fetchSettings(int groupId) async {
    final res = await dio.get('/groups/$groupId/alert-settings');
    return GroupAlertSettings.fromJson(Map<String, dynamic>.from(_data(res) as Map));
  }

  @override
  Future<GroupAlertSettings> saveSettings(int groupId, GroupAlertSettings s) async {
    final res = await dio.put('/groups/$groupId/alert-settings', data: s.toJson());
    return GroupAlertSettings.fromJson(Map<String, dynamic>.from(_data(res) as Map));
  }

  @override
  Future<List<GroupAlertItem>> history(int groupId, {int days = 30}) async {
    final res = await dio.get('/groups/$groupId/alerts', queryParameters: {'days': days});
    final data = _data(res);
    if (data is! List) return const [];
    return data
        .whereType<Map>()
        .map((e) => GroupAlertItem.fromJson(Map<String, dynamic>.from(e)))
        .toList();
  }
}

final alertRepositoryProvider = Provider<AlertRepository>((ref) {
  return DioAlertRepository(dioClient);
});

/// Lấy thông báo lỗi dễ đọc từ phản hồi API.
String alertErrorMessage(Object e) {
  if (e is DioException) {
    final data = e.response?.data;
    if (data is Map && data['message'] is String) return data['message'] as String;
    if (e.response?.statusCode == 403) {
      return 'Chỉ trưởng nhóm hoặc quản trị viên mới sửa được.';
    }
  }
  return 'Không kết nối được máy chủ. Vui lòng thử lại.';
}
