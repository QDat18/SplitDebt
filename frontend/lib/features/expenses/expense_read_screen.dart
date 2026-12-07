// Trách nhiệm file: Màn hình chi tiết khoản chi, hiển thị trạng thái đồng thuận, bình luận và mở chỉnh sửa đầy đủ.

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../../core/constants/app_constants.dart';
import '../../core/network/dio_client.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/pdf_components.dart';
import '../../data/repositories/auth_repository.dart';
import 'create_expense_screen.dart';

class ExpenseReadScreen extends StatefulWidget {
  final Map<String, dynamic> expense;
  const ExpenseReadScreen({super.key, required this.expense});

  @override
  State<ExpenseReadScreen> createState() => _ExpenseReadScreenState();
}

class _ExpenseReadScreenState extends State<ExpenseReadScreen> {
  late Map<String, dynamic> expense = Map.of(widget.expense);
  int? _currentUserId;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    _loadCurrentUser();
  }

  Future<void> _loadCurrentUser() async {
    final id = await AuthRepository().getCurrentUserId();
    if (mounted) setState(() => _currentUserId = id);
  }

  Future<void> _reloadExpense() async {
    try {
      final response = await dioClient.get('/v1/expenses/${expense['id']}');
      final data = response.data is Map ? response.data['data'] : null;
      if (data is Map && mounted) {
        setState(() => expense = Map<String, dynamic>.from(data));
      }
    } catch (_) {}
  }

  void _sharePublicBill() {
    final token = expense['shareToken']?.toString().trim() ?? '';
    if (token.isEmpty) return;
    final origin =
        AppConstants.apiBaseUrl.replaceFirst(RegExp(r'/api/?$'), '');
    final url = '$origin/public/bills/$token';
    Clipboard.setData(ClipboardData(text: url));
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(
        content: Text(
          'Đã sao chép link hóa đơn công khai (kèm VietQR) — gửi vào Zalo cho khách!',
        ),
      ),
    );
  }

  Future<void> _openFullEdit() async {
    final updated = await Navigator.push<Map<String, dynamic>>(
      context,
      MaterialPageRoute(
        builder: (_) => CreateExpenseScreen(
          groupId: (expense['groupId'] as num?)?.toInt(),
          editingExpense: expense,
        ),
      ),
    );
    if (updated != null && mounted) {
      setState(() => expense = updated);
    } else if (mounted) {
      await _reloadExpense();
    }
  }

  Future<void> _confirm({required bool approved}) async {
    final commentController = TextEditingController();
    final submittedComment = await showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text(approved ? 'Đồng ý khoản chi' : 'Không đồng ý / Góp ý'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              approved
                  ? 'Xác nhận số tiền chia của bạn là chính xác. Bạn có thể thêm ghi chú (không bắt buộc).'
                  : 'Vui lòng nhập lý do để người tạo khoản chi chỉnh sửa lại:',
              style: const TextStyle(fontSize: 13, color: AppColors.n600),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: commentController,
              maxLines: 3,
              decoration: InputDecoration(
                hintText: approved
                    ? 'Ví dụ: Đã kiểm tra, đúng rồi nhé'
                    : 'Ví dụ: Mình không gọi trà sữa hôm đó...',
                border: const OutlineInputBorder(),
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('Hủy'),
          ),
          FilledButton(
            style: FilledButton.styleFrom(
              backgroundColor: approved ? AppColors.success : AppColors.error,
            ),
            onPressed: () {
              final text = commentController.text.trim();
              if (!approved && text.isEmpty) {
                ScaffoldMessenger.of(ctx).showSnackBar(
                  const SnackBar(content: Text('Vui lòng nhập lý do không đồng ý')),
                );
                return;
              }
              Navigator.pop(ctx, text);
            },
            child: Text(approved ? 'Xác nhận đồng ý' : 'Gửi phản hồi'),
          ),
        ],
      ),
    );
    await Future<void>.delayed(const Duration(milliseconds: 250));
    commentController.dispose();

    if (submittedComment == null || !mounted) return;
    setState(() => _busy = true);
    try {
      final response = await dioClient.post(
        '/v1/expenses/${expense['id']}/confirm',
        data: {
          'status': approved ? 'APPROVED' : 'REJECTED',
          'comment': submittedComment,
        },
      );
      final data = response.data is Map ? response.data['data'] : null;
      if (mounted && data is Map) {
        setState(() => expense = Map<String, dynamic>.from(data));
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              approved
                  ? 'Đã xác nhận đồng ý khoản chi.'
                  : 'Đã gửi phản hồi để người tạo xem lại.',
            ),
          ),
        );
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không gửi được phản hồi: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _delete() async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Xóa khoản chi?'),
        content: Text('Xóa “${expense['title']}” và cập nhật công nợ của nhóm.'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Hủy'),
          ),
          FilledButton(
            style: FilledButton.styleFrom(backgroundColor: AppColors.error),
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('Xóa'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;
    setState(() => _busy = true);
    try {
      await dioClient.delete('/v1/expenses/${expense['id']}');
      if (mounted) Navigator.pop(context, true);
    } catch (_) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text(
              'Không thể xóa khoản chi. Kiểm tra quyền và trạng thái quyết toán.',
            ),
          ),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  (String, Color, Color) _overallStatusStyle(List parts) {
    final status = expense['confirmationStatus']?.toString().toUpperCase();
    final approvedCount = parts
        .where((p) =>
            (p as Map)['approvalStatus']?.toString().toUpperCase() ==
            'APPROVED')
        .length;
    if (status == 'DISPUTED') {
      return ('Cần xem lại', AppColors.errorTint, AppColors.error);
    }
    if (status == 'CONFIRMED') {
      return ('Đã đồng thuận ($approvedCount/${parts.length})', AppColors.successTint, AppColors.success);
    }
    return ('Chờ xác nhận ($approvedCount/${parts.length})', AppColors.warningTint, AppColors.warning);
  }

  (String, Color, Color) _participantStatusStyle(String? status) {
    return switch (status?.toUpperCase()) {
      'APPROVED' => ('Đã đồng ý', AppColors.successTint, AppColors.success),
      'REJECTED' => ('Không đồng ý', AppColors.errorTint, AppColors.error),
      _ => ('Chờ duyệt', AppColors.n100, AppColors.n600),
    };
  }

  @override
  Widget build(BuildContext context) {
    final parts = (expense['participants'] as List? ?? [])
        .map((e) => Map<String, dynamic>.from(e as Map))
        .toList();
    final items = (expense['items'] as List? ?? [])
        .map((e) => Map<String, dynamic>.from(e as Map))
        .toList();

    final isParticipant = _currentUserId != null &&
        parts.any((p) => (p['userId'] as num?)?.toInt() == _currentUserId);
    final myParticipant = isParticipant
        ? parts.firstWhere((p) => (p['userId'] as num?)?.toInt() == _currentUserId)
        : null;
    final myStatus = myParticipant?['approvalStatus']?.toString().toUpperCase();
    final (overallLabel, overallBg, overallFg) = _overallStatusStyle(parts);

    return Scaffold(
      backgroundColor: AppColors.n50,
      appBar: AppBar(
        backgroundColor: AppColors.navy900,
        foregroundColor: AppColors.n0,
        title: const Text('Chi tiết khoản chi'),
        actions: [
          if ((expense['shareToken']?.toString().trim() ?? '').isNotEmpty)
            IconButton(
              tooltip: 'Chia sẻ Bill công khai (Web + VietQR)',
              onPressed: _busy ? null : _sharePublicBill,
              icon: const Icon(Icons.share_outlined),
            ),
          IconButton(
            tooltip: 'Chỉnh sửa khoản chi',
            onPressed: _busy ? null : _openFullEdit,
            icon: const Icon(Icons.edit_outlined),
          ),
          IconButton(
            tooltip: 'Xóa khoản chi',
            onPressed: _busy ? null : _delete,
            icon: const Icon(Icons.delete_outline),
          ),
        ],
      ),
      bottomNavigationBar: isParticipant
          ? SafeArea(
              child: Container(
                padding: const EdgeInsets.fromLTRB(16, 12, 16, 16),
                decoration: const BoxDecoration(
                  color: AppColors.n0,
                  border: Border(top: BorderSide(color: AppColors.n200)),
                ),
                child: myStatus == 'APPROVED'
                    ? Row(
                        children: [
                          const Icon(Icons.check_circle_rounded,
                              color: AppColors.success, size: 22),
                          const SizedBox(width: 8),
                          const Expanded(
                            child: Text(
                              'Bạn đã đồng ý khoản chi này',
                              style: TextStyle(
                                color: AppColors.success,
                                fontWeight: FontWeight.w700,
                                fontSize: 14,
                              ),
                            ),
                          ),
                          TextButton(
                            onPressed:
                                _busy ? null : () => _confirm(approved: false),
                            child: const Text(
                              'Góp ý lại',
                              style: TextStyle(color: AppColors.error),
                            ),
                          ),
                        ],
                      )
                    : myStatus == 'REJECTED'
                        ? Row(
                            children: [
                              const Icon(Icons.error_outline_rounded,
                                  color: AppColors.error, size: 22),
                              const SizedBox(width: 8),
                              const Expanded(
                                child: Text(
                                  'Đã gửi góp ý, chờ người tạo sửa',
                                  style: TextStyle(
                                    color: AppColors.error,
                                    fontWeight: FontWeight.w700,
                                    fontSize: 13,
                                  ),
                                ),
                              ),
                              FilledButton(
                                style: FilledButton.styleFrom(
                                  backgroundColor: AppColors.p500,
                                ),
                                onPressed:
                                    _busy ? null : () => _confirm(approved: true),
                                child: const Text('Đồng ý lại'),
                              ),
                            ],
                          )
                        : Row(
                            children: [
                              Expanded(
                                child: OutlinedButton.icon(
                                  style: OutlinedButton.styleFrom(
                                    foregroundColor: AppColors.error,
                                    side: const BorderSide(color: AppColors.error),
                                    padding:
                                        const EdgeInsets.symmetric(vertical: 14),
                                  ),
                                  onPressed: _busy
                                      ? null
                                      : () => _confirm(approved: false),
                                  icon: const Icon(Icons.close_rounded, size: 18),
                                  label: const Text('Không đồng ý'),
                                ),
                              ),
                              const SizedBox(width: 12),
                              Expanded(
                                child: FilledButton.icon(
                                  style: FilledButton.styleFrom(
                                    backgroundColor: AppColors.p500,
                                    padding:
                                        const EdgeInsets.symmetric(vertical: 14),
                                  ),
                                  onPressed: _busy
                                      ? null
                                      : () => _confirm(approved: true),
                                  icon: const Icon(Icons.check_rounded, size: 18),
                                  label: const Text('Đồng ý'),
                                ),
                              ),
                            ],
                          ),
              ),
            )
          : null,
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          Container(
            padding: const EdgeInsets.all(20),
            decoration: BoxDecoration(
              gradient: const LinearGradient(
                colors: [AppColors.navy900, AppColors.navy800],
                begin: Alignment.topLeft,
                end: Alignment.bottomRight,
              ),
              borderRadius: BorderRadius.circular(20),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    Container(
                      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 5),
                      decoration: BoxDecoration(
                        color: overallBg,
                        borderRadius: BorderRadius.circular(999),
                      ),
                      child: Text(
                        overallLabel,
                        style: TextStyle(
                          color: overallFg,
                          fontSize: 12,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                    const Spacer(),
                    Text(
                      expense['expenseDate']?.toString() ?? '',
                      style: const TextStyle(color: AppColors.n300, fontSize: 12),
                    ),
                  ],
                ),
                const SizedBox(height: 14),
                Text(
                  expense['title']?.toString() ?? '',
                  style: const TextStyle(
                    color: AppColors.n0,
                    fontSize: 22,
                    fontWeight: FontWeight.w800,
                  ),
                ),
                const SizedBox(height: 6),
                Text(
                  money(expense['totalAmount'] ?? 0),
                  style: const TextStyle(
                    color: const Color(0xFF4ADE80),
                    fontSize: 28,
                    fontWeight: FontWeight.w800,
                  ),
                ),
                const SizedBox(height: 12),
                Row(
                  children: [
                    const Icon(Icons.account_balance_wallet_outlined,
                        color: AppColors.n300, size: 16),
                    const SizedBox(width: 6),
                    Expanded(
                      child: Text(
                        '${expense['payerName'] ?? 'Thành viên'} đã thanh toán trước',
                        style: const TextStyle(color: AppColors.n200, fontSize: 13),
                      ),
                    ),
                  ],
                ),
                if (expense['editedAt'] != null) ...[
                  const SizedBox(height: 8),
                  const Text(
                    'Khoản chi này đã được chỉnh sửa — các thành viên cần xác nhận lại.',
                    style: TextStyle(color: AppColors.warning, fontSize: 12),
                  ),
                ],
              ],
            ),
          ),
          if ((expense['description'] ?? '').toString().trim().isNotEmpty) ...[
            const SizedBox(height: 14),
            Container(
              padding: const EdgeInsets.all(14),
              decoration: BoxDecoration(
                color: AppColors.n0,
                borderRadius: BorderRadius.circular(14),
                border: Border.all(color: AppColors.n200),
              ),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  const Icon(Icons.notes_rounded, size: 18, color: AppColors.n500),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Text(
                      expense['description'].toString(),
                      style: const TextStyle(color: AppColors.n700, fontSize: 13),
                    ),
                  ),
                ],
              ),
            ),
          ],
          if (items.isNotEmpty) ...[
            const SizedBox(height: 20),
            Text(
              'CHI TIẾT MÓN (${items.length})',
              style: const TextStyle(
                color: AppColors.n500,
                fontSize: 12,
                fontWeight: FontWeight.w700,
                letterSpacing: 0.6,
              ),
            ),
            const SizedBox(height: 8),
            Container(
              decoration: BoxDecoration(
                color: AppColors.n0,
                borderRadius: BorderRadius.circular(16),
                border: Border.all(color: AppColors.n200),
              ),
              child: Column(
                children: [
                  for (var i = 0; i < items.length; i++) ...[
                    if (i > 0) const Divider(height: 1, color: AppColors.n100),
                    ListTile(
                      dense: true,
                      title: Text(
                        items[i]['itemName']?.toString() ?? '',
                        style: const TextStyle(fontWeight: FontWeight.w600),
                      ),
                      subtitle: Builder(builder: (_) {
                        final itemParts = (items[i]['participants'] as List? ?? [])
                            .map((ip) => (ip as Map)['userName']?.toString() ?? '')
                            .where((name) => name.isNotEmpty)
                            .toList();
                        final qtyPrice =
                            '${items[i]['quantity'] ?? 1} × ${money(items[i]['unitPrice'] ?? 0)}';
                        return Text(
                          itemParts.isEmpty
                              ? qtyPrice
                              : '$qtyPrice • Chia: ${itemParts.join(', ')}',
                          style: const TextStyle(fontSize: 12, color: AppColors.n500),
                        );
                      }),
                      trailing: Text(
                        money(items[i]['totalPrice'] ?? 0),
                        style: const TextStyle(fontWeight: FontWeight.w700),
                      ),
                    ),
                  ],
                ],
              ),
            ),
          ],
          const SizedBox(height: 20),
          Text(
            'CHIA CHO ${parts.length} THÀNH VIÊN & PHẢN HỒI',
            style: const TextStyle(
              color: AppColors.n500,
              fontSize: 12,
              fontWeight: FontWeight.w700,
              letterSpacing: 0.6,
            ),
          ),
          const SizedBox(height: 8),
          for (final p in parts) ...[
            Builder(builder: (context) {
              final (label, bg, fg) =
                  _participantStatusStyle(p['approvalStatus']?.toString());
              final comment = p['approvalComment']?.toString().trim() ?? '';
              return Container(
                margin: const EdgeInsets.only(bottom: 10),
                padding: const EdgeInsets.all(14),
                decoration: BoxDecoration(
                  color: AppColors.n0,
                  borderRadius: BorderRadius.circular(16),
                  border: Border.all(
                    color: p['approvalStatus'] == 'REJECTED'
                        ? AppColors.error.withValues(alpha: 0.4)
                        : AppColors.n200,
                  ),
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        PersonBadge(p['userName']?.toString() ?? ''),
                        const SizedBox(width: 10),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                p['userName']?.toString() ?? '',
                                style: const TextStyle(
                                  fontWeight: FontWeight.w700,
                                  fontSize: 14,
                                ),
                              ),
                              const SizedBox(height: 3),
                              Container(
                                padding: const EdgeInsets.symmetric(
                                    horizontal: 8, vertical: 2),
                                decoration: BoxDecoration(
                                  color: bg,
                                  borderRadius: BorderRadius.circular(999),
                                ),
                                child: Text(
                                  label,
                                  style: TextStyle(
                                    color: fg,
                                    fontSize: 11,
                                    fontWeight: FontWeight.w600,
                                  ),
                                ),
                              ),
                            ],
                          ),
                        ),
                        Text(
                          money(p['amount'] ?? 0),
                          style: const TextStyle(
                            fontSize: 15,
                            fontWeight: FontWeight.w800,
                            color: AppColors.navy900,
                          ),
                        ),
                      ],
                    ),
                    if (comment.isNotEmpty) ...[
                      const SizedBox(height: 10),
                      Container(
                        width: double.infinity,
                        padding: const EdgeInsets.all(10),
                        decoration: BoxDecoration(
                          color: p['approvalStatus'] == 'REJECTED'
                              ? AppColors.errorTint
                              : AppColors.n50,
                          borderRadius: BorderRadius.circular(10),
                        ),
                        child: Row(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Icon(
                              Icons.chat_bubble_outline_rounded,
                              size: 15,
                              color: p['approvalStatus'] == 'REJECTED'
                                  ? AppColors.error
                                  : AppColors.n500,
                            ),
                            const SizedBox(width: 8),
                            Expanded(
                              child: Text(
                                comment,
                                style: TextStyle(
                                  fontSize: 12.5,
                                  color: p['approvalStatus'] == 'REJECTED'
                                      ? AppColors.error
                                      : AppColors.n700,
                                ),
                              ),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ],
                ),
              );
            }),
          ],
          const SizedBox(height: 24),
        ],
      ),
    );
  }
}
