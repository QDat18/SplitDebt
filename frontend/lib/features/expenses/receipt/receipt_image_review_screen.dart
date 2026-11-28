// Trách nhiệm file: Màn hình xem lại, xoay 90° và cắt vùng hoá đơn trước khi chạy OCR.

import 'dart:io';
import 'dart:math' as math;

import 'package:flutter/material.dart';

import '../../../core/theme/app_colors.dart';
import '../../../core/theme/app_dimensions.dart';
import 'receipt_image_processor.dart';

enum ReceiptReviewAction { rescan, scan }

class ReceiptImageReviewResult {
  final ReceiptReviewAction action;
  final String? imagePath;

  const ReceiptImageReviewResult(this.action, [this.imagePath]);
}

typedef ReceiptImageProcessor = Future<String> Function({
  required String sourcePath,
  required int quarterTurns,
  required Rect normalizedCropRect,
});

class ReceiptImageReviewScreen extends StatefulWidget {
  final String imagePath;
  final ReceiptImageProcessor? imageProcessor;
  final WidgetBuilder? previewBuilder;

  const ReceiptImageReviewScreen({
    super.key,
    required this.imagePath,
    this.imageProcessor,
    this.previewBuilder,
  });

  @override
  State<ReceiptImageReviewScreen> createState() =>
      _ReceiptImageReviewScreenState();
}

class _ReceiptImageReviewScreenState extends State<ReceiptImageReviewScreen> {
  int _quarterTurns = 0;
  Rect _cropRect = const Rect.fromLTWH(0, 0, 1, 1);
  bool _processing = false;

  void _rotate() {
    if (_processing) return;
    setState(() {
      _quarterTurns = (_quarterTurns + 1) % 4;
      _cropRect = const Rect.fromLTWH(0, 0, 1, 1);
    });
  }

  void _reset() {
    if (_processing) return;
    setState(() {
      _quarterTurns = 0;
      _cropRect = const Rect.fromLTWH(0, 0, 1, 1);
    });
  }

  Future<void> _confirmScan() async {
    if (_processing) return;
    setState(() => _processing = true);
    try {
      final processor = widget.imageProcessor ?? cropAndRotateReceiptImage;
      final processedPath = await processor(
        sourcePath: widget.imagePath,
        quarterTurns: _quarterTurns,
        normalizedCropRect: _cropRect,
      );
      if (!mounted) return;
      Navigator.of(context).pop(
        ReceiptImageReviewResult(ReceiptReviewAction.scan, processedPath),
      );
    } catch (_) {
      if (!mounted) return;
      setState(() => _processing = false);
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Không xử lý được ảnh. Vui lòng thử lại.')),
      );
    }
  }

  void _updateCorner(
    Size boxSize,
    Offset delta, {
    required bool isLeft,
    required bool isTop,
  }) {
    if (boxSize.width <= 0 || boxSize.height <= 0) return;
    const minExtent = 0.15;
    final dx = delta.dx / boxSize.width;
    final dy = delta.dy / boxSize.height;

    var left = _cropRect.left;
    var top = _cropRect.top;
    var right = _cropRect.right;
    var bottom = _cropRect.bottom;

    if (isLeft) {
      left = (left + dx).clamp(0.0, right - minExtent);
    } else {
      right = (right + dx).clamp(left + minExtent, 1.0);
    }
    if (isTop) {
      top = (top + dy).clamp(0.0, bottom - minExtent);
    } else {
      bottom = (bottom + dy).clamp(top + minExtent, 1.0);
    }

    setState(() {
      _cropRect = Rect.fromLTRB(left, top, right, bottom);
    });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: const Color(0xFF111113),
      appBar: AppBar(
        backgroundColor: const Color(0xFF111113),
        foregroundColor: Colors.white,
        elevation: 0,
        title: const Text(
          'Xem lại ảnh hoá đơn',
          style: TextStyle(fontSize: 16, fontWeight: FontWeight.w600),
        ),
      ),
      body: SafeArea(
        child: Column(
          children: [
            const Padding(
              padding: EdgeInsets.symmetric(
                horizontal: AppDimensions.s16,
                vertical: AppDimensions.s8,
              ),
              child: Text(
                'Kéo 4 góc để cắt gọn hoá đơn hoặc xoay cho thẳng chữ trước khi quét.',
                textAlign: TextAlign.center,
                style: TextStyle(color: Colors.white70, fontSize: 12),
              ),
            ),
            Expanded(
              child: Padding(
                padding: const EdgeInsets.all(AppDimensions.s16),
                child: LayoutBuilder(
                  builder: (context, constraints) {
                    final boxSize = Size(
                      math.max(1, constraints.maxWidth),
                      math.max(1, constraints.maxHeight),
                    );
                    final cropPx = Rect.fromLTRB(
                      _cropRect.left * boxSize.width,
                      _cropRect.top * boxSize.height,
                      _cropRect.right * boxSize.width,
                      _cropRect.bottom * boxSize.height,
                    );

                    return Stack(
                      fit: StackFit.expand,
                      children: [
                        Center(
                          child: RotatedBox(
                            quarterTurns: _quarterTurns,
                            child: widget.previewBuilder != null
                                ? widget.previewBuilder!(context)
                                : Image.file(
                                    File(widget.imagePath),
                                    fit: BoxFit.contain,
                                  ),
                          ),
                        ),
                        IgnorePointer(
                          child: CustomPaint(
                            painter: _CropOverlayPainter(cropPx),
                          ),
                        ),
                        _buildHandle(
                          left: cropPx.left - 14,
                          top: cropPx.top - 14,
                          onPan: (d) =>
                              _updateCorner(boxSize, d, isLeft: true, isTop: true),
                        ),
                        _buildHandle(
                          left: cropPx.right - 14,
                          top: cropPx.top - 14,
                          onPan: (d) =>
                              _updateCorner(boxSize, d, isLeft: false, isTop: true),
                        ),
                        _buildHandle(
                          left: cropPx.left - 14,
                          top: cropPx.bottom - 14,
                          onPan: (d) =>
                              _updateCorner(boxSize, d, isLeft: true, isTop: false),
                        ),
                        _buildHandle(
                          left: cropPx.right - 14,
                          top: cropPx.bottom - 14,
                          onPan: (d) =>
                              _updateCorner(boxSize, d, isLeft: false, isTop: false),
                        ),
                      ],
                    );
                  },
                ),
              ),
            ),
            Container(
              padding: const EdgeInsets.fromLTRB(
                AppDimensions.s16,
                AppDimensions.s12,
                AppDimensions.s16,
                AppDimensions.s16,
              ),
              decoration: const BoxDecoration(
                color: Color(0xFF1C1C1E),
                border: Border(top: BorderSide(color: Colors.white12, width: 0.5)),
              ),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                    children: [
                      TextButton.icon(
                        onPressed: _processing ? null : _rotate,
                        icon: const Icon(Icons.rotate_right_rounded, color: Colors.white),
                        label: const Text('Xoay', style: TextStyle(color: Colors.white)),
                      ),
                      TextButton.icon(
                        onPressed: _processing ? null : _reset,
                        icon: const Icon(Icons.restart_alt_rounded, color: Colors.white70),
                        label: const Text('Đặt lại', style: TextStyle(color: Colors.white70)),
                      ),
                    ],
                  ),
                  const SizedBox(height: AppDimensions.s8),
                  Row(
                    children: [
                      Expanded(
                        child: OutlinedButton(
                          onPressed: _processing
                              ? null
                              : () => Navigator.of(context).pop(
                                    const ReceiptImageReviewResult(
                                      ReceiptReviewAction.rescan,
                                    ),
                                  ),
                          style: OutlinedButton.styleFrom(
                            foregroundColor: Colors.white,
                            side: const BorderSide(color: Colors.white30),
                            padding: const EdgeInsets.symmetric(vertical: 12),
                            shape: RoundedRectangleBorder(
                              borderRadius: AppDimensions.radius12,
                            ),
                          ),
                          child: const Text('Chọn lại'),
                        ),
                      ),
                      const SizedBox(width: AppDimensions.s12),
                      Expanded(
                        flex: 2,
                        child: FilledButton(
                          onPressed: _processing ? null : _confirmScan,
                          style: FilledButton.styleFrom(
                            backgroundColor: AppColors.p500,
                            padding: const EdgeInsets.symmetric(vertical: 12),
                            shape: RoundedRectangleBorder(
                              borderRadius: AppDimensions.radius12,
                            ),
                          ),
                          child: _processing
                              ? const SizedBox(
                                  width: 18,
                                  height: 18,
                                  child: CircularProgressIndicator(
                                    strokeWidth: 2,
                                    color: Colors.white,
                                  ),
                                )
                              : const Text(
                                  'Quét hoá đơn',
                                  style: TextStyle(fontWeight: FontWeight.w600),
                                ),
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildHandle({
    required double left,
    required double top,
    required ValueChanged<Offset> onPan,
  }) {
    return Positioned(
      left: left,
      top: top,
      child: GestureDetector(
        onPanUpdate: (details) => onPan(details.delta),
        child: Container(
          width: 28,
          height: 28,
          alignment: Alignment.center,
          color: Colors.transparent,
          child: Container(
            width: 14,
            height: 14,
            decoration: BoxDecoration(
              color: Colors.white,
              shape: BoxShape.circle,
              border: Border.all(color: AppColors.p500, width: 2.5),
            ),
          ),
        ),
      ),
    );
  }
}

class _CropOverlayPainter extends CustomPainter {
  final Rect cropRect;

  _CropOverlayPainter(this.cropRect);

  @override
  void paint(Canvas canvas, Size size) {
    final full = Offset.zero & size;
    final path = Path()
      ..addRect(full)
      ..addRect(cropRect)
      ..fillType = PathFillType.evenOdd;
    canvas.drawPath(
      path,
      Paint()..color = Colors.black.withValues(alpha: 0.45),
    );
    canvas.drawRect(
      cropRect,
      Paint()
        ..color = Colors.white
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5,
    );
  }

  @override
  bool shouldRepaint(covariant _CropOverlayPainter oldDelegate) =>
      oldDelegate.cropRect != cropRect;
}

