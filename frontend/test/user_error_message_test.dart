// [FIX-04] Lỗi API hiện thành câu tiếng Việt, không lộ câu SQL (lỗi "Không tạo được phiên đặt đơn").

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/core/utils/user_error_message.dart';

DioException _bad(int status, Object? data) {
  final req = RequestOptions(path: '/v1/group-orders');
  return DioException(
    requestOptions: req,
    type: DioExceptionType.badResponse,
    response: Response(requestOptions: req, statusCode: status, data: data),
  );
}

void main() {
  test('[FIX-04] Lỗi 500 có câu SQL → thông báo chung, không lộ SQL', () {
    final msg = userErrorMessage(_bad(500, {
      'message': 'Loi he thong: could not execute statement [ERROR: column "discount_split_mode" '
          'of relation "group_order_sessions" does not exist]'
    }));
    expect(msg, 'Máy chủ đang gặp sự cố. Bạn thử lại sau ít phút.');
    expect(msg.contains('SQL') || msg.contains('discount_split_mode'), isFalse);
  });

  test('[FIX-05] Lỗi 400 có message tiếng Việt → hiện đúng message', () {
    expect(userErrorMessage(_bad(400, {'message': 'Nhóm đang có phiên đặt đơn mở'})),
        'Nhóm đang có phiên đặt đơn mở');
  });

  test('[FIX-06] Mất mạng / 401 / lỗi lạ', () {
    final req = RequestOptions(path: '/x');
    expect(userErrorMessage(DioException(requestOptions: req, type: DioExceptionType.connectionError)),
        contains('Không kết nối được máy chủ'));
    expect(userErrorMessage(_bad(401, null)), contains('đăng nhập lại'));
    expect(userErrorMessage(Exception('boom')), 'Đã có lỗi xảy ra. Bạn thử lại nhé.');
  });
}
