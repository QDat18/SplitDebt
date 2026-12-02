// Trách nhiệm file: Màn hình quét mã QR trực tiếp bằng camera trên Android/iOS (mobile_scanner).

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:mobile_scanner/mobile_scanner.dart';
import '../../features/groups/providers/group_provider.dart';
import '../../features/groups/screens/group_detail_screen.dart';
import '../theme/app_colors.dart';
import 'deep_link_invite_handler.dart';

class QrScannerScreen extends ConsumerStatefulWidget {
  const QrScannerScreen({super.key});

  @override
  ConsumerState<QrScannerScreen> createState() => _QrScannerScreenState();
}

class _QrScannerScreenState extends ConsumerState<QrScannerScreen> {
  final MobileScannerController _controller = MobileScannerController();
  bool _handled = false;

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  Future<void> _onDetect(BarcodeCapture capture) async {
    if (_handled) return;
    final raw = capture.barcodes.firstOrNull?.rawValue?.trim();
    if (raw == null || raw.isEmpty) return;

    _handled = true;
    await _controller.stop();

    final uri = Uri.tryParse(raw);
    final inviteCode = uri != null ? extractInviteCodeFromUri(uri) : null;

    if (inviteCode != null || (!raw.startsWith('000201') && raw.length <= 24)) {
      final code = inviteCode ?? raw;
      try {
        final joined = await ref
            .read(userGroupsProvider.notifier)
            .joinGroup(code);
        if (!mounted) return;
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Đã tham gia nhóm "${joined.name}"!')),
        );
        await Navigator.of(context).pushReplacement(
          MaterialPageRoute(builder: (_) => GroupDetailScreen(group: joined)),
        );
        return;
      } catch (e) {
        if (mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(content: Text('Không tham gia được nhóm: $e')),
          );
          _handled = false;
          await _controller.start();
        }
        return;
      }
    }

    if (!mounted) return;
    await showDialog<void>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Đã quét mã QR'),
        content: SelectableText(
          raw.startsWith('000201')
              ? 'Đây là mã chuyển khoản VietQR chuẩn NAPAS 247.\n\nNội dung: $raw'
              : raw,
        ),
        actions: [
          FilledButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('Đóng'),
          ),
        ],
      ),
    );
    if (mounted) {
      _handled = false;
      await _controller.start();
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: Colors.black,
      appBar: AppBar(
        backgroundColor: AppColors.navy900,
        foregroundColor: AppColors.n0,
        title: const Text('Quét mã QR'),
        actions: [
          IconButton(
            tooltip: 'Bật/tắt đèn flash',
            icon: const Icon(Icons.flash_on_rounded),
            onPressed: _controller.toggleTorch,
          ),
        ],
      ),
      body: Stack(
        children: [
          MobileScanner(
            controller: _controller,
            onDetect: _onDetect,
            errorBuilder: (_, error, __) => Center(
              child: Padding(
                padding: const EdgeInsets.all(24),
                child: Text(
                  'Không mở được camera (${error.errorCode.name}).\nBạn có thể nhập mã mời ở màn Nhóm.',
                  textAlign: TextAlign.center,
                  style: const TextStyle(color: Colors.white),
                ),
              ),
            ),
          ),
          Center(
            child: Container(
              width: 240,
              height: 240,
              decoration: BoxDecoration(
                border: Border.all(color: AppColors.p500, width: 3),
                borderRadius: BorderRadius.circular(20),
              ),
            ),
          ),
          const Positioned(
            left: 24,
            right: 24,
            bottom: 36,
            child: Text(
              'Đưa camera vào mã QR mời nhóm SplitDebt hoặc mã VietQR',
              textAlign: TextAlign.center,
              style: TextStyle(
                color: Colors.white,
                fontSize: 13,
                fontWeight: FontWeight.w600,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

