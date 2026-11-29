import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/features/expenses/receipt/receipt_image_processor.dart';

Future<String> _createTempPng(int width, int height) async {
  final recorder = ui.PictureRecorder();
  final canvas = ui.Canvas(recorder);
  canvas.drawRect(
    ui.Rect.fromLTWH(0, 0, width.toDouble(), height.toDouble()),
    ui.Paint()..color = const ui.Color(0xFFFFFFFF),
  );
  final picture = recorder.endRecording();
  final image = await picture.toImage(width, height);
  final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
  image.dispose();

  final file = File(
    '${Directory.systemTemp.path}/receipt_test_${DateTime.now().microsecondsSinceEpoch}.png',
  );
  await file.writeAsBytes(bytes!.buffer.asUint8List());
  return file.path;
}

Future<({int width, int height})> _readPngDimensions(String path) async {
  final bytes = await File(path).readAsBytes();
  final codec = await ui.instantiateImageCodec(bytes);
  final frame = await codec.getNextFrame();
  final w = frame.image.width;
  final h = frame.image.height;
  frame.image.dispose();
  codec.dispose();
  return (width: w, height: h);
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('returns sourcePath unchanged when quarterTurns is 0 and crop is full', () async {
    final src = await _createTempPng(40, 20);
    addTearDown(() => File(src).deleteSync());

    final out = await cropAndRotateReceiptImage(
      sourcePath: src,
      quarterTurns: 0,
      normalizedCropRect: const ui.Rect.fromLTWH(0, 0, 1, 1),
    );

    expect(out, equals(src));
  });

  test('rotates 90 degrees (quarterTurns=1) swapping width and height', () async {
    final src = await _createTempPng(40, 20);
    addTearDown(() => File(src).deleteSync());

    final out = await cropAndRotateReceiptImage(
      sourcePath: src,
      quarterTurns: 1,
      normalizedCropRect: const ui.Rect.fromLTWH(0, 0, 1, 1),
    );
    addTearDown(() {
      if (out != src && File(out).existsSync()) File(out).deleteSync();
    });

    expect(out, isNot(equals(src)));
    final dims = await _readPngDimensions(out);
    expect(dims.width, equals(20));
    expect(dims.height, equals(40));
  });

  test('crops normalized 50% region of 40x20 image to 20x10', () async {
    final src = await _createTempPng(40, 20);
    addTearDown(() => File(src).deleteSync());

    final out = await cropAndRotateReceiptImage(
      sourcePath: src,
      quarterTurns: 0,
      normalizedCropRect: const ui.Rect.fromLTWH(0.25, 0.25, 0.5, 0.5),
    );
    addTearDown(() {
      if (out != src && File(out).existsSync()) File(out).deleteSync();
    });

    final dims = await _readPngDimensions(out);
    expect(dims.width, equals(20));
    expect(dims.height, equals(10));
  });
}

