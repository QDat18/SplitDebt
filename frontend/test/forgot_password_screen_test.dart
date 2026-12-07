import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/features/auth/forgot_password_screen.dart';

void main() {
  testWidgets('ForgotPasswordScreen renders email field and validates empty email',
      (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: ForgotPasswordScreen(initialEmail: ''),
      ),
    );

    expect(find.text('Đặt lại mật khẩu qua Email'), findsOneWidget);
    expect(find.text('Gửi mã OTP'), findsOneWidget);

    await tester.tap(find.text('Gửi mã OTP'));
    await tester.pump();

    expect(find.text('Vui lòng nhập email hợp lệ'), findsOneWidget);
  });
}

