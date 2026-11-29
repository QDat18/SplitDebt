import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:image_picker/image_picker.dart';
import 'package:split_debt/features/expenses/receipt/receipt_applier.dart';
import 'package:split_debt/features/expenses/receipt/receipt_flow.dart';
import 'package:split_debt/features/expenses/receipt/receipt_image_review_screen.dart';
import 'package:split_debt/features/expenses/receipt/receipt_scanner.dart';

class _FakeScanner implements ReceiptScanner {
  final List<String>? result;
  String? lastScannedPath;
  _FakeScanner(this.result);

  @override
  Future<String?> pickImage(ImageSource source) async =>
      result == null ? null : '/tmp/fake_picked.png';

  @override
  Future<List<String>> scanFile(String path) async {
    lastScannedPath = path;
    return result ?? const [];
  }

  @override
  Future<List<String>?> scan(ImageSource source) async => result;
}

void main() {
  testWidgets('cancelling image pick exits silently without SnackBar',
      (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Builder(
          builder: (context) => Scaffold(
            body: ElevatedButton(
              onPressed: () {
                ReceiptFlow.run(
                  context,
                  hasExistingItems: false,
                  onScanningChanged: (_) {},
                  scanner: _FakeScanner(null),
                );
              },
              child: const Text('Scan'),
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Scan'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Chọn từ thư viện'));
    await tester.pumpAndSettle();

    expect(find.byType(SnackBar), findsNothing);
  });

  testWidgets('empty OCR rows still shows error SnackBar', (tester) async {
    await tester.pumpWidget(
      MaterialApp(
        home: Builder(
          builder: (context) => Scaffold(
            body: ElevatedButton(
              onPressed: () {
                ReceiptFlow.run(
                  context,
                  hasExistingItems: false,
                  onScanningChanged: (_) {},
                  scanner: _FakeScanner(const []),
                  reviewImage: (_, path) async =>
                      ReceiptImageReviewResult(ReceiptReviewAction.scan, path),
                );
              },
              child: const Text('Scan'),
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Scan'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Chọn từ thư viện'));
    await tester.pumpAndSettle();

    expect(
      find.text('Không đọc được chữ trên ảnh. Hãy chụp rõ hơn.'),
      findsOneWidget,
    );
  });

  testWidgets('total-only action returns totalOnly AppliedReceipt without items',
      (tester) async {
    AppliedReceipt? applied;
    await tester.pumpWidget(
      MaterialApp(
        home: Builder(
          builder: (context) => Scaffold(
            body: ElevatedButton(
              onPressed: () async {
                applied = await ReceiptFlow.run(
                  context,
                  hasExistingItems: false,
                  onScanningChanged: (_) {},
                  scanner: _FakeScanner(const [
                    'SIÊU THỊ A',
                    'Sữa tươi  32.000',
                    'Tổng cộng  32.000',
                  ]),
                  reviewImage: (_, path) async =>
                      ReceiptImageReviewResult(ReceiptReviewAction.scan, path),
                );
              },
              child: const Text('Scan'),
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Scan'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Chọn từ thư viện'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Chỉ dùng tổng tiền'));
    await tester.pumpAndSettle();

    expect(applied, isNotNull);
    expect(applied!.totalOnly, isTrue);
    expect(applied!.items, isEmpty);
    expect(applied!.totalAmount, 32000);
    expect(applied!.title, 'SIÊU THỊ A');
  });

  testWidgets('reviews image then applies edited table items', (tester) async {
    AppliedReceipt? applied;
    final scanner = _FakeScanner(const [
      'QUÁN BÚN BÒ',
      'Bún bò đặc biệt  45.000',
      'Tổng cộng  45.000',
    ]);
    var reviewCalled = false;

    await tester.pumpWidget(
      MaterialApp(
        home: Builder(
          builder: (context) => Scaffold(
            body: ElevatedButton(
              onPressed: () async {
                applied = await ReceiptFlow.run(
                  context,
                  hasExistingItems: false,
                  onScanningChanged: (_) {},
                  scanner: scanner,
                  reviewImage: (_, path) async {
                    reviewCalled = true;
                    return ReceiptImageReviewResult(
                      ReceiptReviewAction.scan,
                      '$path.cropped.png',
                    );
                  },
                );
              },
              child: const Text('Scan'),
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Scan'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Chọn từ thư viện'));
    await tester.pumpAndSettle();

    expect(reviewCalled, isTrue);
    expect(scanner.lastScannedPath, equals('/tmp/fake_picked.png.cropped.png'));

    // Edit price from 45000 to 55000 in preview table
    await tester.enterText(find.widgetWithText(TextFormField, '45000'), '55000');
    await tester.pump();
    await tester.tap(find.text('Dùng kết quả'));
    await tester.pumpAndSettle();

    expect(applied, isNotNull);
    expect(applied!.totalOnly, isFalse);
    expect(applied!.items.length, equals(1));
    expect(applied!.items.first.price, equals(55000));
    expect(applied!.totalAmount, equals(55000));
  });
}
