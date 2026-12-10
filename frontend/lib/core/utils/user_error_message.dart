// Trách nhiệm file: Đổi lỗi gọi API (DioException...) thành câu tiếng Việt dễ hiểu cho người dùng.
// Không bao giờ hiện câu SQL / stacktrace; chi tiết kỹ thuật chỉ in ra debugPrint.

import 'package:dio/dio.dart';
import 'package:flutter/foundation.dart';

String userErrorMessage(Object error) {
  debugPrint('API error: $error');
  if (error is DioException) {
    switch (error.type) {
      case DioExceptionType.connectionTimeout:
      case DioExceptionType.sendTimeout:
      case DioExceptionType.receiveTimeout:
      case DioExceptionType.connectionError:
        return 'Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại.';
      default:
        break;
    }
    final status = error.response?.statusCode ?? 0;
    final data = error.response?.data;
    final message = data is Map && data['message'] is String ? (data['message'] as String).trim() : '';
    if (status >= 500 || status == 0) {
      return 'Máy chủ đang gặp sự cố. Bạn thử lại sau ít phút.';
    }
    if (status == 401) return 'Phiên đăng nhập đã hết hạn. Bạn đăng nhập lại nhé.';
    if (status == 403) return message.isNotEmpty ? message : 'Bạn không có quyền làm việc này.';
    if (message.isNotEmpty && !_looksTechnical(message)) return message;
    return 'Yêu cầu chưa hợp lệ. Bạn kiểm tra lại rồi thử lại.';
  }
  return 'Đã có lỗi xảy ra. Bạn thử lại nhé.';
}

bool _looksTechnical(String m) {
  final l = m.toLowerCase();
  return l.contains('sql') ||
      l.contains('could not execute') ||
      l.contains('exception') ||
      l.contains('relation "') ||
      l.startsWith('loi he thong');
}
