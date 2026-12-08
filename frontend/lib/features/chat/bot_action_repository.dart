// Trách nhiệm file: Gọi API cho các nút trên thẻ bot (Xác nhận / Hủy / Hoàn tác).

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/dio_client.dart';
import 'chat_models.dart';

enum BotActionVerb { confirm, cancel, undo }

class BotActionRepository {
  final Dio _dio;

  BotActionRepository([Dio? dio]) : _dio = dio ?? dioClient;

  Future<BotAction> run(int groupId, int actionId, BotActionVerb verb) async {
    final response = await _dio.post(
      '/groups/$groupId/bot/actions/$actionId/${verb.name}',
    );
    return BotAction.fromJson(response.data['data'] as Map<String, dynamic>);
  }
}

final botActionRepositoryProvider =
    Provider<BotActionRepository>((ref) => BotActionRepository());

/// Lấy thông báo lỗi tiếng Việt từ backend để hiện cho người dùng.
String botActionErrorMessage(Object error) {
  if (error is DioException) {
    final data = error.response?.data;
    if (data is Map && data['message'] is String) {
      return data['message'] as String;
    }
    if (error.response?.statusCode == 403) {
      return 'Chỉ người gõ lệnh mới bấm được nút này.';
    }
  }
  return 'Không thực hiện được, bạn thử lại nhé.';
}
