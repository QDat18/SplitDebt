import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/features/expenses/receipt/receipt_image_review_screen.dart';

void main() {
  testWidgets('renders controls, rotates, and returns scanned path', (tester) async {
    ReceiptImageReviewResult? result;
    int? capturedTurns;

    await tester.pumpWidget(
      MaterialApp(
        home: Builder(
          builder: (context) => Scaffold(
            body: ElevatedButton(
              onPressed: () async {
                result = await Navigator.of(context).push<ReceiptImageReviewResult>(
                  MaterialPageRoute(
                    builder: (_) => ReceiptImageReviewScreen(
                      imagePath: '/tmp/fake.png',
                      previewBuilder: (_) => const SizedBox(width: 200, height: 100),
                      imageProcessor: ({
                        required sourcePath,
                        required quarterTurns,
                        required normalizedCropRect,
                      }) async {
                        capturedTurns = quarterTurns;
                        return '$sourcePath.processed.png';
                      },
                    ),
                  ),
                );
              },
              child: const Text('Open'),
            ),
          ),
        ),
      ),
    );

    await tester.tap(find.text('Open'));
    await tester.pumpAndSettle();

    expect(find.text('Xoay'), findsOneWidget);
    expect(find.text('Đặt lại'), findsOneWidget);
    expect(find.text('Chọn lại'), findsOneWidget);
    expect(find.text('Quét hoá đơn'), findsOneWidget);

    await tester.tap(find.text('Xoay'));
    await tester.pump();
    final rotatedBox = tester.widget<RotatedBox>(find.byType(RotatedBox));
    expect(rotatedBox.quarterTurns, equals(1));

    await tester.tap(find.text('Quét hoá đơn'));
    await tester.pumpAndSettle();

    expect(result, isNotNull);
    expect(result!.action, equals(ReceiptReviewAction.scan));
    expect(result!.imagePath, equals('/tmp/fake.png.processed.png'));
    expect(capturedTurns, equals(1));
  });
}
