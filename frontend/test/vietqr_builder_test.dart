import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/features/settlements/utils/vietqr_builder.dart';

void main() {
  test('VietQrBuilder builds valid EMVCo payload with CRC16', () {
    final payload = VietQrBuilder.build(
      bankBin: '970422',
      accountNumber: '0123456789',
      amountVnd: 147350,
      purpose: 'SPLITDEBT S42',
    );

    expect(payload.startsWith('000201010212'), isTrue);
    expect(payload, contains('A000000727'));
    expect(payload, contains('970422'));
    expect(payload, contains('0123456789'));
    expect(payload, contains('5406147350'));
    expect(payload, contains('SPLITDEBT S42'));
    expect(RegExp(r'6304[0-9A-F]{4}$').hasMatch(payload), isTrue);
  });

  test('VietQrBuilder.isQrActive enforces status and TTL', () {
    final now = DateTime(2026, 12, 2, 14, 0);
    expect(
      VietQrBuilder.isQrActive(
        status: 'PENDING',
        expiresAt: now.add(const Duration(minutes: 10)),
        now: now,
      ),
      isTrue,
    );
    expect(
      VietQrBuilder.isQrActive(
        status: 'PENDING',
        expiresAt: now.subtract(const Duration(seconds: 1)),
        now: now,
      ),
      isFalse,
    );
    expect(
      VietQrBuilder.isQrActive(
        status: 'PAID',
        expiresAt: now.add(const Duration(minutes: 10)),
        now: now,
      ),
      isFalse,
    );
  });
}

