// Trách nhiệm file: Màn hình Sổ nợ nhanh 1-1 (Quick IOU) cho vay / đi vay ngoài nhóm.

import 'package:flutter/material.dart';
import '../../core/api/api_client.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/pdf_components.dart';

class QuickIouScreen extends StatefulWidget {
  const QuickIouScreen({super.key});

  @override
  State<QuickIouScreen> createState() => _QuickIouScreenState();
}

class _QuickIouScreenState extends State<QuickIouScreen> {
  double _totalToReceive = 0;
  double _totalToPay = 0;
  List<Map<String, dynamic>> _items = [];
  int _tab = 0;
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
      final data = await ApiClient.get('/v1/ious');
      if (!mounted) return;
      if (data is Map) {
        setState(() {
          _totalToReceive = (data['totalToReceive'] as num? ?? 0).toDouble();
          _totalToPay = (data['totalToPay'] as num? ?? 0).toDouble();
          _items = (data['items'] as List? ?? [])
              .map((e) => Map<String, dynamic>.from(e as Map))
              .toList();
          _loading = false;
        });
      }
    } catch (_) {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _create() async {
    var direction = _tab == 0 ? 'LEND' : 'BORROW';
    final nameCtrl = TextEditingController();
    final amountCtrl = TextEditingController();
    final noteCtrl = TextEditingController();

    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setD) => AlertDialog(
          title: const Text('Ghi nợ nhanh 1–1'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                DropdownButtonFormField<String>(
                  value: direction,
                  decoration: const InputDecoration(labelText: 'Loại giao dịch'),
                  items: const [
                    DropdownMenuItem(value: 'LEND', child: Text('Tôi cho vay')),
                    DropdownMenuItem(value: 'BORROW', child: Text('Tôi đi vay')),
                  ],
                  onChanged: (v) {
                    if (v != null) setD(() => direction = v);
                  },
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: nameCtrl,
                  decoration: const InputDecoration(labelText: 'Tên người bạn'),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: amountCtrl,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(labelText: 'Số tiền (VNĐ)'),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: noteCtrl,
                  decoration: const InputDecoration(labelText: 'Ghi chú (tuỳ chọn)'),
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
                if (nameCtrl.text.trim().isNotEmpty && amt > 0) {
                  Navigator.pop(ctx, true);
                }
              },
              child: const Text('Lưu'),
            ),
          ],
        ),
      ),
    );

    final name = nameCtrl.text.trim();
    final amt = double.tryParse(amountCtrl.text.trim()) ?? 0;
    final note = noteCtrl.text.trim();
    await Future<void>.delayed(const Duration(milliseconds: 250));
    nameCtrl.dispose();
    amountCtrl.dispose();
    noteCtrl.dispose();

    if (ok != true || !mounted) return;
    setState(() => _busy = true);
    try {
      await ApiClient.post('/v1/ious', {
        'counterpartyName': name,
        'direction': direction,
        'amount': amt,
        'note': note,
      });
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không lưu được khoản nợ: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _settle(int id) async {
    setState(() => _busy = true);
    try {
      await ApiClient.post('/v1/ious/$id/settle', {});
      await _load();
    } catch (_) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Không cập nhật được trạng thái.')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final targetDir = _tab == 0 ? 'LEND' : 'BORROW';
    final filtered = _items.where((i) => i['direction'] == targetDir).toList();

    return Scaffold(
      backgroundColor: AppColors.n50,
      appBar: AppBar(
        backgroundColor: AppColors.navy900,
        foregroundColor: AppColors.n0,
        title: const Text('Sổ nợ nhanh 1–1'),
      ),
      floatingActionButton: FloatingActionButton.extended(
        backgroundColor: AppColors.p500,
        foregroundColor: AppColors.n0,
        onPressed: _busy ? null : _create,
        icon: const Icon(Icons.add_rounded),
        label: const Text('Ghi nợ nhanh'),
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : RefreshIndicator(
              onRefresh: _load,
              child: ListView(
                padding: const EdgeInsets.fromLTRB(16, 16, 16, 90),
                children: [
                  Container(
                    padding: const EdgeInsets.all(18),
                    decoration: BoxDecoration(
                      gradient: const LinearGradient(
                        colors: [AppColors.navy900, AppColors.navy800],
                      ),
                      borderRadius: BorderRadius.circular(20),
                    ),
                    child: Row(
                      children: [
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              const Text('ĐANG CHO VAY',
                                  style: TextStyle(color: AppColors.n300, fontSize: 11)),
                              const SizedBox(height: 6),
                              Text('+${money(_totalToReceive)}',
                                  style: const TextStyle(
                                      color: Color(0xFF4ADE80),
                                      fontSize: 18,
                                      fontWeight: FontWeight.w800)),
                            ],
                          ),
                        ),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.end,
                            children: [
                              const Text('ĐANG ĐI VAY',
                                  style: TextStyle(color: AppColors.n300, fontSize: 11)),
                              const SizedBox(height: 6),
                              Text('-${money(_totalToPay)}',
                                  style: const TextStyle(
                                      color: Color(0xFFFF8A80),
                                      fontSize: 18,
                                      fontWeight: FontWeight.w800)),
                            ],
                          ),
                        ),
                      ],
                    ),
                  ),
                  const SizedBox(height: 14),
                  Container(
                    padding: const EdgeInsets.all(4),
                    decoration: BoxDecoration(
                      color: AppColors.n200,
                      borderRadius: BorderRadius.circular(14),
                    ),
                    child: Row(
                      children: [
                        Expanded(child: _tabBtn(0, 'Cho vay')),
                        Expanded(child: _tabBtn(1, 'Đi vay')),
                      ],
                    ),
                  ),
                  const SizedBox(height: 16),
                  if (filtered.isEmpty)
                    const Padding(
                      padding: EdgeInsets.all(24),
                      child: Text(
                        'Chưa có khoản ghi nợ nào ở mục này.',
                        textAlign: TextAlign.center,
                        style: TextStyle(color: AppColors.n500),
                      ),
                    ),
                  for (final i in filtered)
                    Container(
                      margin: const EdgeInsets.only(bottom: 10),
                      padding: const EdgeInsets.all(14),
                      decoration: BoxDecoration(
                        color: AppColors.n0,
                        borderRadius: BorderRadius.circular(16),
                        border: Border.all(color: AppColors.n200),
                      ),
                      child: Row(
                        children: [
                          PersonBadge(i['counterpartyName']?.toString() ?? ''),
                          const SizedBox(width: 12),
                          Expanded(
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  i['counterpartyName']?.toString() ?? '',
                                  style: const TextStyle(
                                      fontWeight: FontWeight.w700, fontSize: 14),
                                ),
                                if ((i['note'] ?? '').toString().isNotEmpty)
                                  Text(
                                    i['note'].toString(),
                                    style: const TextStyle(
                                        fontSize: 12, color: AppColors.n500),
                                  ),
                                const SizedBox(height: 4),
                                Text(
                                  money(i['amount']),
                                  style: TextStyle(
                                    fontWeight: FontWeight.w800,
                                    color: i['settled'] == true
                                        ? AppColors.n400
                                        : AppColors.navy900,
                                  ),
                                ),
                              ],
                            ),
                          ),
                          if (i['settled'] == true)
                            Container(
                              padding: const EdgeInsets.symmetric(
                                  horizontal: 10, vertical: 5),
                              decoration: BoxDecoration(
                                color: AppColors.successTint,
                                borderRadius: BorderRadius.circular(999),
                              ),
                              child: const Text(
                                'Đã trả xong',
                                style: TextStyle(
                                  fontSize: 11,
                                  fontWeight: FontWeight.w700,
                                  color: AppColors.success,
                                ),
                              ),
                            )
                          else
                            FilledButton(
                              style: FilledButton.styleFrom(
                                  backgroundColor: AppColors.p500),
                              onPressed: _busy
                                  ? null
                                  : () => _settle((i['id'] as num).toInt()),
                              child: const Text('Đã trả'),
                            ),
                        ],
                      ),
                    ),
                ],
              ),
            ),
    );
  }

  Widget _tabBtn(int idx, String label) {
    final active = _tab == idx;
    return GestureDetector(
      onTap: () => setState(() => _tab = idx),
      child: Container(
        padding: const EdgeInsets.symmetric(vertical: 10),
        decoration: BoxDecoration(
          color: active ? AppColors.n0 : Colors.transparent,
          borderRadius: BorderRadius.circular(10),
        ),
        child: Text(
          label,
          textAlign: TextAlign.center,
          style: TextStyle(
            fontWeight: FontWeight.w700,
            color: active ? AppColors.navy900 : AppColors.n600,
          ),
        ),
      ),
    );
  }
}

