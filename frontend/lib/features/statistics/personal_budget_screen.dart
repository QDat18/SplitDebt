// Trách nhiệm file: Màn hình Ngân sách cá nhân hàng tháng, tổng hợp thực chi nhóm + chi cá nhân ngoài nhóm (hỗ trợ OCR).

import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import '../../core/api/api_client.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/pdf_components.dart';
import '../expenses/receipt/receipt_flow.dart';

class PersonalBudgetScreen extends StatefulWidget {
  const PersonalBudgetScreen({super.key});

  @override
  State<PersonalBudgetScreen> createState() => _PersonalBudgetScreenState();
}

class _PersonalBudgetScreenState extends State<PersonalBudgetScreen> {
  final String _month = DateFormat('yyyy-MM').format(DateTime.now());
  Map<String, dynamic>? _budget;
  List<Map<String, dynamic>> _personalExpenses = [];
  bool _loading = true;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() => _loading = true);
    try {
      final results = await Future.wait([
        ApiClient.get('/v1/budgets?month=$_month'),
        ApiClient.get('/v1/personal-expenses?month=$_month'),
      ]);
      if (!mounted) return;
      setState(() {
        _budget =
            results[0] is Map ? Map<String, dynamic>.from(results[0] as Map) : null;
        _personalExpenses = (results[1] as List? ?? [])
            .map((e) => Map<String, dynamic>.from(e as Map))
            .toList();
        _loading = false;
      });
    } catch (_) {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _setLimit() async {
    final current = (_budget?['limitAmount'] as num?)?.toInt() ?? 0;
    final ctrl = TextEditingController(
      text: current > 0 ? current.toString() : '',
    );
    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text('Đặt ngân sách tháng $_month'),
        content: TextField(
          controller: ctrl,
          keyboardType: TextInputType.number,
          decoration: const InputDecoration(
            labelText: 'Hạn mức chi tiêu (VNĐ)',
            hintText: 'Ví dụ: 3000000',
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Hủy'),
          ),
          FilledButton(
            onPressed: () {
              final v = double.tryParse(ctrl.text.trim()) ?? 0;
              if (v > 0) Navigator.pop(ctx, true);
            },
            child: const Text('Lưu hạn mức'),
          ),
        ],
      ),
    );
    final val = double.tryParse(ctrl.text.trim()) ?? 0;
    await Future<void>.delayed(const Duration(milliseconds: 250));
    ctrl.dispose();

    if (ok != true || val <= 0 || !mounted) return;
    try {
      await ApiClient.put('/v1/budgets', {
        'month': _month,
        'limitAmount': val,
      });
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không lưu được ngân sách: $e')),
        );
      }
    }
  }

  /// Trả về true nếu đã lưu thành công.
  Future<bool> _addPersonalExpense({String? presetTitle, double? presetAmount}) async {
    final titleCtrl = TextEditingController(text: presetTitle ?? '');
    final amountCtrl = TextEditingController(
      text: presetAmount != null && presetAmount > 0
          ? presetAmount.round().toString()
          : '',
    );
    var category = 'Ăn uống';

    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setD) => AlertDialog(
          title: const Text('Thêm khoản chi cá nhân'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                TextField(
                  controller: titleCtrl,
                  decoration: const InputDecoration(
                    labelText: 'Tên khoản chi (VD: Cà phê / Đổ xăng)',
                  ),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: amountCtrl,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(labelText: 'Số tiền (VNĐ)'),
                ),
                const SizedBox(height: 10),
                DropdownButtonFormField<String>(
                  value: category,
                  decoration: const InputDecoration(labelText: 'Danh mục'),
                  items: const [
                    DropdownMenuItem(value: 'Ăn uống', child: Text('Ăn uống')),
                    DropdownMenuItem(value: 'Di chuyển', child: Text('Di chuyển')),
                    DropdownMenuItem(value: 'Mua sắm', child: Text('Mua sắm')),
                    DropdownMenuItem(value: 'Cá nhân', child: Text('Cá nhân')),
                  ],
                  onChanged: (v) {
                    if (v != null) setD(() => category = v);
                  },
                ),
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(ctx, false),
              child: const Text('Hủy'),
            ),
            FilledButton(
              onPressed: () {
                final amt = double.tryParse(amountCtrl.text.trim()) ?? 0;
                if (titleCtrl.text.trim().isNotEmpty && amt > 0) {
                  Navigator.pop(ctx, true);
                }
              },
              child: const Text('Lưu'),
            ),
          ],
        ),
      ),
    );

    final title = titleCtrl.text.trim();
    final amt = double.tryParse(amountCtrl.text.trim()) ?? 0;
    await Future<void>.delayed(const Duration(milliseconds: 250));
    titleCtrl.dispose();
    amountCtrl.dispose();

    if (ok != true || !mounted) return false;
    setState(() => _busy = true);
    var saved = false;
    try {
      await ApiClient.post('/v1/personal-expenses', {
        'title': title,
        'categoryName': category,
        'amount': amt,
      });
      saved = true;
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không lưu được khoản chi cá nhân: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
    return saved;
  }

  Future<void> _scanPersonalReceipt() async {
    final applied = await ReceiptFlow.run(
      context,
      hasExistingItems: false,
      onScanningChanged: (busy) {
        if (mounted) setState(() => _busy = busy);
      },
    );
    if (applied == null || !mounted) return;
    final saved = await _addPersonalExpense(
      presetTitle: applied.title,
      presetAmount: applied.totalAmount?.toDouble(),
    );
    if (!saved || !mounted) return;
    // Quét ở đây là chi tiêu CÁ NHÂN, không hiện ở tab "Chi tiêu" của nhóm.
    ScaffoldMessenger.of(context).showSnackBar(const SnackBar(
      content: Text('Hoá đơn này ghi vào chi tiêu cá nhân, không chia cho nhóm. '
          'Muốn chia cho nhóm, vào nhóm → Thêm chi tiêu → Quét hoá đơn.'),
      duration: Duration(seconds: 5),
    ));
  }

  Future<void> _deletePersonalExpense(int id) async {
    setState(() => _busy = true);
    try {
      await ApiClient.delete('/v1/personal-expenses/$id');
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không xóa được: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final limit = (_budget?['limitAmount'] as num?)?.toDouble() ?? 0;
    final spent = (_budget?['actualSpent'] as num?)?.toDouble() ?? 0;
    final groupSpent = (_budget?['groupSpent'] as num?)?.toDouble() ?? 0;
    final personalSpent = (_budget?['personalSpent'] as num?)?.toDouble() ?? 0;
    final remaining = (_budget?['remainingAmount'] as num?)?.toDouble() ?? 0;
    final percent = (_budget?['usagePercent'] as num?)?.toDouble() ?? 0;
    final alert = _budget?['alertLevel']?.toString() ?? 'OK';

    final Color barColor = alert == 'EXCEEDED_100'
        ? AppColors.error
        : alert == 'WARNING_80'
            ? AppColors.warning
            : AppColors.p500;

    return Scaffold(
      backgroundColor: AppColors.n50,
      appBar: AppBar(
        backgroundColor: AppColors.navy900,
        foregroundColor: AppColors.n0,
        title: const Text('Ngân sách cá nhân'),
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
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
                        Text(
                          'TỔNG THỰC CHI THÁNG $_month',
                          style: const TextStyle(
                            color: AppColors.n300,
                            fontSize: 11,
                            fontWeight: FontWeight.w700,
                            letterSpacing: 0.6,
                          ),
                        ),
                        const SizedBox(height: 8),
                        Text(
                          money(spent),
                          style: const TextStyle(
                            color: AppColors.n0,
                            fontSize: 28,
                            fontWeight: FontWeight.w800,
                          ),
                        ),
                        const SizedBox(height: 12),
                        Row(
                          children: [
                            Expanded(
                              child: Text(
                                'Từ các nhóm: ${money(groupSpent)}',
                                style: const TextStyle(color: AppColors.n300, fontSize: 12),
                              ),
                            ),
                            Expanded(
                              child: Text(
                                'Chi cá nhân: ${money(personalSpent)}',
                                textAlign: TextAlign.end,
                                style: const TextStyle(color: AppColors.n300, fontSize: 12),
                              ),
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 14),
                  Row(
                    children: [
                      Expanded(
                        child: FilledButton.icon(
                          style: FilledButton.styleFrom(backgroundColor: AppColors.p500),
                          onPressed: _busy ? null : () => _addPersonalExpense(),
                          icon: const Icon(Icons.add_rounded, size: 18),
                          label: const Text('Chi cá nhân'),
                        ),
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: OutlinedButton.icon(
                          onPressed: _busy ? null : _scanPersonalReceipt,
                          icon: const Icon(Icons.document_scanner_outlined, size: 18),
                          label: const Text('Quét bill OCR'),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 16),
                  Container(
                    padding: const EdgeInsets.all(18),
                    decoration: BoxDecoration(
                      color: AppColors.n0,
                      borderRadius: BorderRadius.circular(18),
                      border: Border.all(color: AppColors.n200),
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          children: [
                            const Expanded(
                              child: Text(
                                'Hạn mức tháng',
                                style: TextStyle(
                                  fontWeight: FontWeight.w700,
                                  fontSize: 15,
                                ),
                              ),
                            ),
                            TextButton.icon(
                              onPressed: _setLimit,
                              icon: const Icon(Icons.edit_outlined, size: 16),
                              label: Text(limit > 0 ? 'Sửa' : 'Đặt hạn mức'),
                            ),
                          ],
                        ),
                        if (limit <= 0)
                          const Text(
                            'Bạn chưa đặt hạn mức cho tháng này. Bấm "Đặt hạn mức" để nhận cảnh báo khi chạm 80% / 100%.',
                            style: TextStyle(color: AppColors.n500, fontSize: 13),
                          )
                        else ...[
                          const SizedBox(height: 6),
                          Row(
                            mainAxisAlignment: MainAxisAlignment.spaceBetween,
                            children: [
                              Text('Đã dùng ${percent.toStringAsFixed(1)}%',
                                  style: TextStyle(
                                      color: barColor,
                                      fontWeight: FontWeight.w700)),
                              Text('Hạn mức: ${money(limit)}',
                                  style: const TextStyle(
                                      color: AppColors.n600, fontSize: 13)),
                            ],
                          ),
                          const SizedBox(height: 10),
                          ClipRRect(
                            borderRadius: BorderRadius.circular(999),
                            child: LinearProgressIndicator(
                              value: (percent / 100).clamp(0.0, 1.0),
                              minHeight: 10,
                              backgroundColor: AppColors.n100,
                              color: barColor,
                            ),
                          ),
                          const SizedBox(height: 12),
                          Text(
                            remaining >= 0
                                ? 'Còn lại: ${money(remaining)}'
                                : 'Vượt hạn mức: ${money(remaining.abs())}',
                            style: TextStyle(
                              fontWeight: FontWeight.w700,
                              color: remaining >= 0
                                  ? AppColors.success
                                  : AppColors.error,
                            ),
                          ),
                          if (alert != 'OK') ...[
                            const SizedBox(height: 12),
                            Container(
                              padding: const EdgeInsets.all(12),
                              decoration: BoxDecoration(
                                color: alert == 'EXCEEDED_100'
                                    ? AppColors.errorTint
                                    : AppColors.warningTint,
                                borderRadius: BorderRadius.circular(12),
                              ),
                              child: Row(
                                children: [
                                  Icon(
                                    Icons.warning_amber_rounded,
                                    color: alert == 'EXCEEDED_100'
                                        ? AppColors.error
                                        : AppColors.warning,
                                  ),
                                  const SizedBox(width: 8),
                                  Expanded(
                                    child: Text(
                                      alert == 'EXCEEDED_100'
                                          ? 'Bạn đã chi vượt 100% ngân sách tháng này!'
                                          : 'Cảnh báo: Bạn đã dùng trên 80% ngân sách tháng.',
                                      style: TextStyle(
                                        fontSize: 12.5,
                                        fontWeight: FontWeight.w600,
                                        color: alert == 'EXCEEDED_100'
                                            ? AppColors.error
                                            : AppColors.warning,
                                      ),
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ],
                        ],
                      ],
                    ),
                  ),
                  const SizedBox(height: 20),
                  Text(
                    'CHI TIÊU CÁ NHÂN NGOÀI NHÓM (${_personalExpenses.length})',
                    style: const TextStyle(
                      color: AppColors.n500,
                      fontSize: 12,
                      fontWeight: FontWeight.w700,
                      letterSpacing: 0.6,
                    ),
                  ),
                  const SizedBox(height: 8),
                  if (_personalExpenses.isEmpty)
                    const Padding(
                      padding: EdgeInsets.symmetric(vertical: 12),
                      child: Text(
                        'Chưa có khoản chi cá nhân nào trong tháng này.',
                        style: TextStyle(color: AppColors.n500, fontSize: 13),
                      ),
                    ),
                  for (final item in _personalExpenses)
                    Container(
                      margin: const EdgeInsets.only(bottom: 8),
                      decoration: BoxDecoration(
                        color: AppColors.n0,
                        borderRadius: BorderRadius.circular(14),
                        border: Border.all(color: AppColors.n200),
                      ),
                      child: ListTile(
                        title: Text(
                          item['title']?.toString() ?? '',
                          style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 14),
                        ),
                        subtitle: Text(
                          '${item['categoryName'] ?? 'Cá nhân'} • ${item['expenseDate'] ?? ''}',
                          style: const TextStyle(fontSize: 12, color: AppColors.n500),
                        ),
                        trailing: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Text(
                              money(item['amount']),
                              style: const TextStyle(
                                fontWeight: FontWeight.w800,
                                color: AppColors.navy900,
                              ),
                            ),
                            IconButton(
                              visualDensity: VisualDensity.compact,
                              icon: const Icon(Icons.delete_outline,
                                  size: 18, color: AppColors.error),
                              onPressed: _busy
                                  ? null
                                  : () => _deletePersonalExpense(
                                      (item['id'] as num).toInt()),
                            ),
                          ],
                        ),
                      ),
                    ),
                ],
              ),
            ),
    );
  }
}
