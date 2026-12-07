// Trách nhiệm file: Màn hình Quỹ nhóm (Thủ quỹ ảo) — Góp quỹ đầu kỳ, chi chung và tổng kết hoàn tiền cuối chuyến.

import 'package:flutter/material.dart';
import '../../../core/network/dio_client.dart';
import '../../../core/theme/app_colors.dart';
import '../../../core/theme/app_dimensions.dart';
import '../../../core/theme/pdf_components.dart';

class GroupFundScreen extends StatefulWidget {
  final int groupId;
  final String groupName;

  const GroupFundScreen({
    super.key,
    required this.groupId,
    required this.groupName,
  });

  @override
  State<GroupFundScreen> createState() => _GroupFundScreenState();
}

class _GroupFundScreenState extends State<GroupFundScreen> {
  Map<String, dynamic> _summary = {};
  List<Map<String, dynamic>> _members = [];
  bool _loading = true;
  bool _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final results = await Future.wait([
        dioClient.get('/v1/groups/${widget.groupId}/fund'),
        dioClient.get('/groups/${widget.groupId}/members'),
      ]);
      if (!mounted) return;
      final summaryData = results[0].data['data'];
      final memberList = results[1].data['data'];
      setState(() {
        _summary = summaryData is Map
            ? Map<String, dynamic>.from(summaryData)
            : {};
        _members = memberList is List
            ? memberList.map((e) => Map<String, dynamic>.from(e as Map)).toList()
            : [];
        _loading = false;
        _error = null;
      });
    } catch (_) {
      if (mounted) {
        setState(() {
          _error = 'Không tải được dữ liệu Quỹ nhóm.';
          _loading = false;
        });
      }
    }
  }

  Future<void> _showContributeDialog() async {
    if (_members.isEmpty) return;
    int selectedUserId = (_members.first['userId'] as num).toInt();
    final amountCtrl = TextEditingController();
    final noteCtrl = TextEditingController(text: 'Góp quỹ đầu chuyến');

    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setDlg) => AlertDialog(
          title: const Text('Ghi nhận Góp quỹ'),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              DropdownButtonFormField<int>(
                initialValue: selectedUserId,
                decoration: const InputDecoration(
                  labelText: 'Thành viên đóng quỹ',
                  border: OutlineInputBorder(),
                ),
                items: _members
                    .map(
                      (m) => DropdownMenuItem<int>(
                        value: (m['userId'] as num).toInt(),
                        child: Text(
                          m['fullName']?.toString() ?? 'Thành viên',
                          overflow: TextOverflow.ellipsis,
                        ),
                      ),
                    )
                    .toList(),
                onChanged: (v) {
                  if (v != null) setDlg(() => selectedUserId = v);
                },
              ),
              const SizedBox(height: 12),
              TextField(
                controller: amountCtrl,
                keyboardType: TextInputType.number,
                decoration: const InputDecoration(
                  labelText: 'Số tiền (đ)',
                  hintText: 'Ví dụ: 1000000',
                  border: OutlineInputBorder(),
                ),
              ),
              const SizedBox(height: 12),
              TextField(
                controller: noteCtrl,
                decoration: const InputDecoration(
                  labelText: 'Ghi chú',
                  border: OutlineInputBorder(),
                ),
              ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(ctx, false),
              child: const Text('Huỷ'),
            ),
            FilledButton(
              onPressed: () {
                final amt = num.tryParse(amountCtrl.text.trim()) ?? 0;
                if (amt <= 0) return;
                Navigator.pop(ctx, true);
              },
              child: const Text('Xác nhận góp'),
            ),
          ],
        ),
      ),
    );

    final amount = num.tryParse(amountCtrl.text.trim());
    final note = noteCtrl.text.trim();
    await Future<void>.delayed(const Duration(milliseconds: 200));
    amountCtrl.dispose();
    noteCtrl.dispose();

    if (confirmed != true || amount == null || amount <= 0 || !mounted) return;
    setState(() => _busy = true);
    try {
      final res = await dioClient.post(
        '/v1/groups/${widget.groupId}/fund/contribute',
        data: {
          'userId': selectedUserId,
          'amount': amount,
          'note': note.isEmpty ? 'Góp quỹ nhóm' : note,
        },
      );
      final data = res.data['data'];
      if (mounted && data is Map) {
        setState(() => _summary = Map<String, dynamic>.from(data));
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Đã ghi nhận góp quỹ nhóm!')),
        );
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Lỗi: $e'), backgroundColor: AppColors.error),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _showSpendDialog() async {
    final amountCtrl = TextEditingController();
    final noteCtrl = TextEditingController();

    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Chi chung từ Quỹ nhóm'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            TextField(
              controller: amountCtrl,
              keyboardType: TextInputType.number,
              autofocus: true,
              decoration: const InputDecoration(
                labelText: 'Số tiền đã chi (đ)',
                hintText: 'Ví dụ: 450000',
                border: OutlineInputBorder(),
              ),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: noteCtrl,
              decoration: const InputDecoration(
                labelText: 'Nội dung chi chung',
                hintText: 'Ví dụ: Đổ xăng + vé tham quan',
                border: OutlineInputBorder(),
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Huỷ'),
          ),
          FilledButton(
            onPressed: () {
              final amt = num.tryParse(amountCtrl.text.trim()) ?? 0;
              if (amt <= 0 || noteCtrl.text.trim().isEmpty) return;
              Navigator.pop(ctx, true);
            },
            child: const Text('Ghi nhận chi'),
          ),
        ],
      ),
    );

    final amount = num.tryParse(amountCtrl.text.trim());
    final note = noteCtrl.text.trim();
    await Future<void>.delayed(const Duration(milliseconds: 200));
    amountCtrl.dispose();
    noteCtrl.dispose();

    if (confirmed != true || amount == null || amount <= 0 || note.isEmpty || !mounted) {
      return;
    }
    setState(() => _busy = true);
    try {
      final res = await dioClient.post(
        '/v1/groups/${widget.groupId}/fund/spend',
        data: {'amount': amount, 'note': note},
      );
      final data = res.data['data'];
      if (mounted && data is Map) {
        setState(() => _summary = Map<String, dynamic>.from(data));
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Đã ghi nhận chi từ quỹ nhóm!')),
        );
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Lỗi: $e'), backgroundColor: AppColors.error),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _refundMember(Map<String, dynamic> memberBalance) async {
    final userId = (memberBalance['userId'] as num).toInt();
    final fullName = memberBalance['fullName']?.toString() ?? 'Thành viên';
    final net = (memberBalance['netRefundOrTopUp'] as num?) ?? 0;
    if (net <= 0) return;

    final confirmed = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Hoàn tiền quỹ cuối chuyến?'),
        content: Text(
          'Xác nhận thủ quỹ đã hoàn trả ${money(net)} cho $fullName.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Huỷ'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text('Xác nhận hoàn tiền'),
          ),
        ],
      ),
    );
    if (confirmed != true || !mounted) return;

    setState(() => _busy = true);
    try {
      final res = await dioClient.post(
        '/v1/groups/${widget.groupId}/fund/refund',
        data: {
          'userId': userId,
          'amount': net,
          'note': 'Hoàn tiền thừa cuối chuyến cho $fullName',
        },
      );
      final data = res.data['data'];
      if (mounted && data is Map) {
        setState(() => _summary = Map<String, dynamic>.from(data));
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Đã hoàn tiền ${money(net)} cho $fullName!')),
        );
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Lỗi: $e'), backgroundColor: AppColors.error),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final balance = (_summary['currentBalance'] as num?) ?? 0;
    final contributed = (_summary['totalContributed'] as num?) ?? 0;
    final spent = (_summary['totalSpent'] as num?) ?? 0;
    final refunded = (_summary['totalRefunded'] as num?) ?? 0;
    final memberBalances = (_summary['memberBalances'] as List? ?? [])
        .map((e) => Map<String, dynamic>.from(e as Map))
        .toList();
    final txs = (_summary['transactions'] as List? ?? [])
        .map((e) => Map<String, dynamic>.from(e as Map))
        .toList();

    return Scaffold(
      backgroundColor: AppColors.n50,
      appBar: AppBar(
        backgroundColor: AppColors.navy900,
        foregroundColor: Colors.white,
        title: Text('Quỹ nhóm • ${widget.groupName}'),
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator.adaptive())
          : _error != null
              ? Center(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(_error!, style: const TextStyle(color: AppColors.error)),
                      const SizedBox(height: 8),
                      TextButton.icon(
                        onPressed: _load,
                        icon: const Icon(Icons.refresh_rounded),
                        label: const Text('Thử lại'),
                      ),
                    ],
                  ),
                )
              : RefreshIndicator(
                  onRefresh: _load,
                  child: ListView(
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
                            const Text(
                              'THỦ QUỸ ẢO • SỐ DƯ QUỸ NHÓM',
                              style: TextStyle(
                                fontSize: 11,
                                color: AppColors.n300,
                                fontWeight: FontWeight.w700,
                                letterSpacing: 0.7,
                              ),
                            ),
                            const SizedBox(height: 6),
                            Text(
                              money(balance),
                              style: TextStyle(
                                color: balance >= 0
                                    ? const Color(0xFF4ADE80)
                                    : const Color(0xFFFF8A80),
                                fontSize: 30,
                                fontWeight: FontWeight.w800,
                              ),
                            ),
                            const SizedBox(height: 14),
                            Divider(
                              height: 1,
                              color: Colors.white.withValues(alpha: 0.14),
                            ),
                            const SizedBox(height: 12),
                            Row(
                              children: [
                                _heroStat('Tổng góp', money(contributed)),
                                _heroStat('Đã chi', money(spent)),
                                _heroStat('Đã hoàn', money(refunded)),
                              ],
                            ),
                            const SizedBox(height: 16),
                            Row(
                              children: [
                                Expanded(
                                  child: FilledButton.icon(
                                    onPressed: _busy ? null : _showContributeDialog,
                                    icon: const Icon(Icons.add_rounded, size: 18),
                                    label: const Text('Góp quỹ'),
                                    style: FilledButton.styleFrom(
                                      backgroundColor: AppColors.p500,
                                      padding: const EdgeInsets.symmetric(vertical: 12),
                                      shape: RoundedRectangleBorder(
                                        borderRadius: BorderRadius.circular(12),
                                      ),
                                    ),
                                  ),
                                ),
                                const SizedBox(width: 10),
                                Expanded(
                                  child: FilledButton.icon(
                                    onPressed: _busy ? null : _showSpendDialog,
                                    icon: const Icon(Icons.remove_circle_outline, size: 18),
                                    label: const Text('Chi từ quỹ'),
                                    style: FilledButton.styleFrom(
                                      backgroundColor:
                                          Colors.white.withValues(alpha: 0.14),
                                      foregroundColor: Colors.white,
                                      padding: const EdgeInsets.symmetric(vertical: 12),
                                      shape: RoundedRectangleBorder(
                                        borderRadius: BorderRadius.circular(12),
                                      ),
                                    ),
                                  ),
                                ),
                              ],
                            ),
                          ],
                        ),
                      ),
                      const SizedBox(height: 18),
                      const Text(
                        'Tổng kết hoàn / thu thêm cuối chuyến',
                        style: TextStyle(
                          fontSize: 15,
                          fontWeight: FontWeight.w700,
                          color: AppColors.navy900,
                        ),
                      ),
                      const SizedBox(height: 8),
                      Container(
                        decoration: BoxDecoration(
                          color: AppColors.n0,
                          borderRadius: BorderRadius.circular(14),
                          boxShadow: AppDimensions.shadowSm,
                        ),
                        child: Column(
                          children: [
                            for (int i = 0; i < memberBalances.length; i++) ...[
                              Builder(builder: (_) {
                                final m = memberBalances[i];
                                final net = (m['netRefundOrTopUp'] as num?) ?? 0;
                                final isRefund = net > 0;
                                final isTopUp = net < 0;
                                return ListTile(
                                  title: Text(
                                    m['fullName']?.toString() ?? 'Thành viên',
                                    style: const TextStyle(
                                      fontWeight: FontWeight.w600,
                                      fontSize: 14,
                                    ),
                                  ),
                                  subtitle: Text(
                                    'Đã góp: ${money(m['contributed'])} • Chia đều: ${money(m['equalShare'])}',
                                    style: const TextStyle(
                                      fontSize: 12,
                                      color: AppColors.n500,
                                    ),
                                  ),
                                  trailing: Row(
                                    mainAxisSize: MainAxisSize.min,
                                    children: [
                                      Container(
                                        padding: const EdgeInsets.symmetric(
                                            horizontal: 8, vertical: 4),
                                        decoration: BoxDecoration(
                                          color: isRefund
                                              ? AppColors.successTint
                                              : isTopUp
                                                  ? AppColors.errorTint
                                                  : AppColors.n100,
                                          borderRadius:
                                              BorderRadius.circular(999),
                                        ),
                                        child: Text(
                                          isRefund
                                              ? 'Hoàn +${money(net)}'
                                              : isTopUp
                                                  ? 'Thu thêm ${money(net.abs())}'
                                                  : 'Cân bằng',
                                          style: TextStyle(
                                            fontSize: 11,
                                            fontWeight: FontWeight.w700,
                                            color: isRefund
                                                ? AppColors.success
                                                : isTopUp
                                                    ? AppColors.error
                                                    : AppColors.n600,
                                          ),
                                        ),
                                      ),
                                      if (isRefund) ...[
                                        const SizedBox(width: 6),
                                        TextButton(
                                          onPressed: _busy
                                              ? null
                                              : () => _refundMember(m),
                                          style: TextButton.styleFrom(
                                            padding: const EdgeInsets.symmetric(
                                                horizontal: 8),
                                            minimumSize: const Size(0, 32),
                                          ),
                                          child: const Text('Hoàn tiền'),
                                        ),
                                      ],
                                    ],
                                  ),
                                );
                              }),
                              if (i < memberBalances.length - 1)
                                const Divider(height: 1, color: AppColors.n200),
                            ],
                          ],
                        ),
                      ),
                      const SizedBox(height: 18),
                      const Text(
                        'Lịch sử thu chi quỹ',
                        style: TextStyle(
                          fontSize: 15,
                          fontWeight: FontWeight.w700,
                          color: AppColors.navy900,
                        ),
                      ),
                      const SizedBox(height: 8),
                      if (txs.isEmpty)
                        Container(
                          padding: const EdgeInsets.all(24),
                          decoration: BoxDecoration(
                            color: AppColors.n0,
                            borderRadius: BorderRadius.circular(14),
                            boxShadow: AppDimensions.shadowSm,
                          ),
                          child: const Center(
                            child: Text(
                              'Chưa có giao dịch quỹ nào. Nhấn "Góp quỹ" để bắt đầu!',
                              style: TextStyle(color: AppColors.n500),
                            ),
                          ),
                        )
                      else
                        Container(
                          decoration: BoxDecoration(
                            color: AppColors.n0,
                            borderRadius: BorderRadius.circular(14),
                            boxShadow: AppDimensions.shadowSm,
                          ),
                          child: Column(
                            children: [
                              for (int i = 0; i < txs.length; i++) ...[
                                Builder(builder: (_) {
                                  final tx = txs[i];
                                  final type = tx['type']?.toString() ?? '';
                                  final (icon, color, prefix, tag) = switch (type) {
                                    'CONTRIBUTION' => (
                                        Icons.south_west_rounded,
                                        AppColors.success,
                                        '+',
                                        'Góp quỹ',
                                      ),
                                    'EXPENSE_PAYOUT' => (
                                        Icons.shopping_bag_outlined,
                                        AppColors.error,
                                        '-',
                                        'Chi quỹ',
                                      ),
                                    _ => (
                                        Icons.north_east_rounded,
                                        AppColors.p500,
                                        '-',
                                        'Hoàn tiền',
                                      ),
                                  };
                                  final who = tx['userName']?.toString() ??
                                      tx['createdByName']?.toString() ??
                                      'Nhóm';
                                  return ListTile(
                                    leading: CircleAvatar(
                                      backgroundColor: color.withValues(alpha: 0.12),
                                      child: Icon(icon, color: color, size: 18),
                                    ),
                                    title: Text(
                                      tx['note']?.toString() ?? tag,
                                      style: const TextStyle(
                                        fontSize: 14,
                                        fontWeight: FontWeight.w600,
                                      ),
                                    ),
                                    subtitle: Text(
                                      '$tag • $who',
                                      style: const TextStyle(
                                        fontSize: 12,
                                        color: AppColors.n500,
                                      ),
                                    ),
                                    trailing: Text(
                                      '$prefix${money(tx['amount'])}',
                                      style: TextStyle(
                                        color: color,
                                        fontWeight: FontWeight.w700,
                                        fontSize: 14,
                                      ),
                                    ),
                                  );
                                }),
                                if (i < txs.length - 1)
                                  const Divider(height: 1, color: AppColors.n200),
                              ],
                            ],
                          ),
                        ),
                    ],
                  ),
                ),
    );
  }

  Widget _heroStat(String label, String value) {
    return Expanded(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            label,
            style: const TextStyle(fontSize: 11, color: AppColors.n300),
          ),
          const SizedBox(height: 2),
          Text(
            value,
            style: const TextStyle(
              fontSize: 14,
              fontWeight: FontWeight.w700,
              color: Colors.white,
            ),
          ),
        ],
      ),
    );
  }
}

