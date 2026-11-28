// Trách nhiệm file: Xoay 90° và cắt vùng hoá đơn từ ảnh gốc ra file PNG tạm bằng dart:ui.

import 'dart:io';
import 'dart:math' as math;
import 'dart:ui' as ui;

Future<String> cropAndRotateReceiptImage({
  required String sourcePath,
  required int quarterTurns,
  required ui.Rect normalizedCropRect,
}) async {
  final turns = ((quarterTurns % 4) + 4) % 4;
  final left = normalizedCropRect.left.clamp(0.0, 1.0);
  final top = normalizedCropRect.top.clamp(0.0, 1.0);
  final right = normalizedCropRect.right.clamp(0.0, 1.0);
  final bottom = normalizedCropRect.bottom.clamp(0.0, 1.0);
  final crop = ui.Rect.fromLTRB(
    math.min(left, right),
    math.min(top, bottom),
    math.max(left, right),
    math.max(top, bottom),
  );

  final isFullCrop = crop.left <= 0.001 &&
      crop.top <= 0.001 &&
      crop.right >= 0.999 &&
      crop.bottom >= 0.999;
  if (turns == 0 && isFullCrop) {
    return sourcePath;
  }

  final bytes = await File(sourcePath).readAsBytes();
  final codec = await ui.instantiateImageCodec(bytes);
  final frame = await codec.getNextFrame();
  final image = frame.image;

  try {
    final srcW = image.width.toDouble();
    final srcH = image.height.toDouble();
    final rotW = (turns % 2 == 1) ? srcH : srcW;
    final rotH = (turns % 2 == 1) ? srcW : srcH;

    final cropX = crop.left * rotW;
    final cropY = crop.top * rotH;
    final outW = math.max(1, (crop.width * rotW).round());
    final outH = math.max(1, (crop.height * rotH).round());

    final recorder = ui.PictureRecorder();
    final canvas = ui.Canvas(recorder);
    canvas.translate(-cropX, -cropY);

    switch (turns) {
      case 1:
        canvas.translate(srcH, 0);
        canvas.rotate(math.pi / 2);
      case 2:
        canvas.translate(srcW, srcH);
        canvas.rotate(math.pi);
      case 3:
        canvas.translate(0, srcW);
        canvas.rotate(-math.pi / 2);
      default:
        break;
    }

    canvas.drawImage(image, ui.Offset.zero, ui.Paint());
    final picture = recorder.endRecording();
    final outImage = await picture.toImage(outW, outH);
    try {
      final pngBytes = await outImage.toByteData(format: ui.ImageByteFormat.png);
      if (pngBytes == null) return sourcePath;

      final outFile = File(
        '${Directory.systemTemp.path}/receipt_cropped_${DateTime.now().microsecondsSinceEpoch}.png',
      );
      await outFile.writeAsBytes(pngBytes.buffer.asUint8List());
      return outFile.path;
    } finally {
      outImage.dispose();
    }
  } finally {
    image.dispose();
    codec.dispose();
  }
}
