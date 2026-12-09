// Trách nhiệm file: Điều phối luồng chọn ảnh, quét ML Kit, phân tích quy tắc, xem trước và xác nhận ghi đè vào form Tạo khoản chi.

import 'package:flutter/material.dart';
import 'package:image_picker/image_picker.dart';

import '../../../core/theme/app_colors.dart';
import '../../../core/utils/permission_messages.dart';
import 'receipt_applier.dart';
import 'receipt_image_review_screen.dart';
import 'receipt_models.dart';
import 'receipt_preview_sheet.dart';
import 'receipt_scanner.dart';
import 'rule_based_receipt_parser.dart';

class ReceiptFlow {
  static Future<ImageSource?> _pickSourceSheet(BuildContext context) {
    return showModalBottomSheet<ImageSource>(
      context: context,
      backgroundColor: AppColors.n0,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (ctx) => SafeArea(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            ListTile(
              leading: const Icon(Icons.photo_camera_outlined, color: AppColors.p500),
              title: const Text('Chụp ảnh'),
              onTap: () => Navigator.pop(ctx, ImageSource.camera),
            ),
            ListTile(
              leading: const Icon(Icons.photo_library_outlined, color: AppColors.p500),
              title: const Text('Chọn từ thư viện'),
              onTap: () => Navigator.pop(ctx, ImageSource.gallery),
            ),
          ],
        ),
      ),
    );
  }

  static Future<bool> _confirmReplaceItems(BuildContext context) async {
    final result = await showAdaptiveDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog.adaptive(
        title: const Text('Thay danh sách món hiện tại bằng kết quả quét?'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Huỷ'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('Thay thế'),
          ),
        ],
      ),
    );
    return result == true;
  }

  static void _showError(BuildContext context, String msg) {
    if (!context.mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(msg)),
    );
  }

  static Future<ReceiptImageReviewResult?> _defaultReviewImage(
    BuildContext context,
    String imagePath,
  ) {
    return Navigator.of(context).push<ReceiptImageReviewResult>(
      MaterialPageRoute(
        builder: (_) => ReceiptImageReviewScreen(imagePath: imagePath),
      ),
    );
  }

  static Future<AppliedReceipt?> run(
    BuildContext context, {
    required bool hasExistingItems,
    required ValueChanged<bool> onScanningChanged,
    ReceiptScanner? scanner,
    ReceiptParser? parser,
    Future<ReceiptImageReviewResult?> Function(
      BuildContext context,
      String imagePath,
    )? reviewImage,
  }) async {
    final activeScanner = scanner ?? ReceiptScanner();
    final activeParser = parser ?? RuleBasedReceiptParser();
    final activeReviewer = reviewImage ?? _defaultReviewImage;

    while (context.mounted) {
      final source = await _pickSourceSheet(context);
      if (source == null || !context.mounted) return null;

      String? pickedPath;
      try {
        pickedPath = await activeScanner.pickImage(source);
      } catch (e) {
        if (context.mounted) {
          _showError(
            context,
            permissionDeniedMessage(e) ??
                'Không quét được hoá đơn. Vui lòng thử lại.',
          );
        }
        return null;
      }

      if (pickedPath == null || !context.mounted) return null;

      final reviewResult = await activeReviewer(context, pickedPath);
      if (!context.mounted || reviewResult == null) return null;
      if (reviewResult.action == ReceiptReviewAction.rescan) continue;
      final scanPath = reviewResult.imagePath ?? pickedPath;

      onScanningChanged(true);
      List<String> rows;
      try {
        rows = await activeScanner.scanFile(scanPath);
      } catch (e) {
        onScanningChanged(false);
        if (context.mounted) {
          _showError(
            context,
            permissionDeniedMessage(e) ??
                'Không quét được hoá đơn. Vui lòng thử lại.',
          );
        }
        return null;
      }

      if (!context.mounted) {
        onScanningChanged(false);
        return null;
      }

      if (rows.isEmpty) {
        onScanningChanged(false);
        _showError(context, 'Không đọc được chữ trên ảnh. Hãy chụp rõ hơn.');
        return null;
      }

      ParsedReceipt parsed;
      try {
        parsed = activeParser.parse(rows);
      } on ReceiptUnreadable catch (e) {
        parsed = ParsedReceipt(
          items: const [],
          totalAmount: 0,
          warnings: [
            '${e.message} Bạn có thể bấm "Tách lại bằng AI" bên dưới.',
          ],
        );
      } catch (_) {
        onScanningChanged(false);
        _showError(context, 'Không quét được hoá đơn. Vui lòng thử lại.');
        return null;
      }

      onScanningChanged(false);
      if (!context.mounted) return null;

      var editedReceipt = parsed;
      final action = await showModalBottomSheet<PreviewAction>(
        context: context,
        isScrollControlled: true,
        backgroundColor: Colors.transparent,
        builder: (_) => ReceiptPreviewSheet(
          receipt: parsed,
          imagePath: scanPath,
          rawOcrText: rows.join('\n'),
          onEdited: (updated) => editedReceipt = updated,
        ),
      );

      if (!context.mounted || action == null) return null;
      if (action == PreviewAction.rescan) continue;

      if (hasExistingItems) {
        final confirmed = await _confirmReplaceItems(context);
        if (!confirmed || !context.mounted) return null;
      }

      if (action == PreviewAction.totalOnly) {
        return ReceiptApplier.applyTotalOnly(editedReceipt, DateTime.now());
      }
      return ReceiptApplier.apply(editedReceipt, DateTime.now());
    }
    return null;
  }
}
