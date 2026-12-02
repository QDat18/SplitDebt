// Trách nhiệm file: Fallback cho nền tảng Web khi không dùng camera native của mobile_scanner.

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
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
  final _codeCtrl = TextEditingController();
  bool _busy = false;

  @override
  void dispose() {
    _codeCtrl.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    final raw = _codeCtrl.text.trim();
    if (raw.isEmpty || _busy) return;
    final uri = Uri.tryParse(raw);
    final code = (uri != null ? extractInviteCodeFromUri(uri) : null) ?? raw;

    setState(() => _busy = true);
    try {
      final joined = await ref.read(userGroupsProvider.notifier).joinGroup(code);
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Đã tham gia nhóm "${joined.name}"!')),
      );
      await Navigator.of(context).pushReplacement(
        MaterialPageRoute(builder: (_) => GroupDetailScreen(group: joined)),
      );
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không tham gia được nhóm: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppColors.n50,
      appBar: AppBar(
        backgroundColor: AppColors.navy900,
        foregroundColor: AppColors.n0,
        title: const Text('Quét / Nhập mã QR'),
      ),
      body: Padding(
        padding: const EdgeInsets.all(20),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            const Icon(Icons.qr_code_2_rounded, size: 64, color: AppColors.p500),
            const SizedBox(height: 12),
            const Text(
              'Trên trình duyệt Web, bạn hãy dán link mời hoặc nhập mã nhóm SplitDebt để tham gia nhanh (Camera QR hoạt động trực tiếp trên Android / iOS).',
              textAlign: TextAlign.center,
              style: TextStyle(color: AppColors.n600, fontSize: 13),
            ),
            const SizedBox(height: 18),
            TextField(
              controller: _codeCtrl,
              decoration: const InputDecoration(
                labelText: 'Mã mời hoặc link splitdebt://join/...',
                border: OutlineInputBorder(),
              ),
            ),
            const SizedBox(height: 14),
            FilledButton(
              style: FilledButton.styleFrom(backgroundColor: AppColors.p500),
              onPressed: _busy ? null : _submit,
              child: Text(_busy ? 'Đang tham gia...' : 'Tham gia nhóm'),
            ),
          ],
        ),
      ),
    );
  }
}

