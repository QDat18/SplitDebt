// Trách nhiệm file: Màn hình Khoản chi định kỳ hàng tháng (tiền trọ, điện, nước, internet) cho nhóm ở ghép.

import 'package:flutter/material.dart';
import '../../core/api/api_client.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/pdf_components.dart';

class RecurringExpenseScreen extends StatefulWidget {
  final int groupId;
  final String groupName;
  const RecurringExpenseScreen({
    super.key,
    required this.groupId,
    required this.groupName,
  });

  @override
  State<RecurringExpenseScreen> createState() => _RecurringExpenseScreenState();
}

class _RecurringExpenseScreenState extends State<RecurringExpenseScreen> {
  List<Map<String, dynamic>> _items = [];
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
      final data = await ApiClient.get('/v1/groups/${widget.groupId}/recurring');
      if (!mounted) return;
      setState(() {
        _items = (data as List? ?? [])
            .map((e) => Map<String, dynamic>.from(e as Map))
            .toList();
        _loading = false;
      });
    } catch (_) {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _create() async {
    final titleCtrl = TextEditingController();
    final amountCtrl = TextEditingController();
    var day = 5;

    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setD) => AlertDialog(
          title: const Text('Thêm khoản chi định kỳ'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                TextField(
                  controller: titleCtrl,
                  decoration: const InputDecoration(
                    labelText: 'Tên khoản chi (VD: Tiền trọ / Internet)',
                  ),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: amountCtrl,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(labelText: 'Số tiền (VNĐ)'),
                ),
                const SizedBox(height: 10),
                DropdownButtonFormField<int>(
                  value: day,
                  decoration: const InputDecoration(labelText: 'Ngày chia hàng tháng'),
                  items: List.generate(28, (i) => i + 1)
                      .map((d) => DropdownMenuItem(value: d, child: Text('Ngày $d')))
                      .toList(),
                  onChanged: (v) {
                    if (v != null) setD(() => day = v);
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

    if (ok != true || !mounted) return;
    setState(() => _busy = true);
    try {
      await ApiClient.post('/v1/groups/${widget.groupId}/recurring', {
        'title': title,
        'amount': amt,
        'dayOfMonth': day,
      });
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không tạo được khoản chi định kỳ: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _triggerNow(int id, String title) async {
    setState(() => _busy = true);
    try {
      await ApiClient.post('/v1/recurring/$id/trigger', {});
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Đã tạo khoản chi "$title" cho kỳ này!')),
        );
      }
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Lỗi tạo khoản chi: $e')),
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
        title: Text('Chi định kỳ • ${widget.groupName}'),
      ),
      floatingActionButton: FloatingActionButton.extended(
        backgroundColor: AppColors.p500,
        foregroundColor: AppColors.n0,
        onPressed: _busy ? null : _create,
        icon: const Icon(Icons.repeat_rounded),
        label: const Text('Thêm định kỳ'),
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : _items.isEmpty
              ? const Center(
                  child: Padding(
                    padding: EdgeInsets.all(24),
                    child: Text(
                      'Chưa có khoản chi định kỳ nào (Tiền trọ, Điện, Nước, Internet).\nBấm "Thêm định kỳ" để tạo mẫu chia đều hàng tháng.',
                      textAlign: TextAlign.center,
                      style: TextStyle(color: AppColors.n500),
                    ),
                  ),
                )
              : ListView.builder(
                  padding: const EdgeInsets.fromLTRB(16, 16, 16, 90),
                  itemCount: _items.length,
                  itemBuilder: (_, i) {
                    final item = _items[i];
                    return Container(
                      margin: const EdgeInsets.only(bottom: 12),
                      padding: const EdgeInsets.all(16),
                      decoration: BoxDecoration(
                        color: AppColors.n0,
                        borderRadius: BorderRadius.circular(16),
                        border: Border.all(color: AppColors.n200),
                      ),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Row(
                            children: [
                              Expanded(
                                child: Text(
                                  item['title']?.toString() ?? '',
                                  style: const TextStyle(
                                    fontSize: 16,
                                    fontWeight: FontWeight.w700,
                                  ),
                                ),
                              ),
                              Text(
                                money(item['amount']),
                                style: const TextStyle(
                                  fontSize: 16,
                                  fontWeight: FontWeight.w800,
                                  color: AppColors.p500,
                                ),
                              ),
                            ],
                          ),
                          const SizedBox(height: 6),
                          Text(
                            'Ngày ${item['dayOfMonth']} hàng tháng • Kỳ tới: ${item['nextRunDate']} • Người trả: ${item['payerName']}',
                            style: const TextStyle(
                                fontSize: 12, color: AppColors.n500),
                          ),
                          const SizedBox(height: 12),
                          SizedBox(
                            width: double.infinity,
                            child: OutlinedButton.icon(
                              onPressed: _busy
                                  ? null
                                  : () => _triggerNow(
                                        (item['id'] as num).toInt(),
                                        item['title']?.toString() ?? '',
                                      ),
                              icon: const Icon(Icons.play_arrow_rounded, size: 18),
                              label: const Text('Chia ngay cho kỳ này'),
                            ),
                          ),
                        ],
                      ),
                    );
                  },
                ),
    );
  }
}

