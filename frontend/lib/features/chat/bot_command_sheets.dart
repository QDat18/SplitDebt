// Trách nhiệm file: Các bottom sheet giao diện form trực quan cho lệnh Bot (/vote, /chi, /dat, /modon, /quy, @bot AI).

import 'package:flutter/material.dart';

import '../../core/theme/app_colors.dart';

/// Mở form tạo bình chọn (/vote Tiêu đề | Lựa chọn 1 | Lựa chọn 2...).
Future<String?> showBotVoteSheet(BuildContext context) {
  return showModalBottomSheet<String>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    builder: (ctx) => const _BotVoteSheet(),
  );
}

/// Mở form chia tiền nhanh (/chi <tiền> <nội dung>).
Future<String?> showBotExpenseSheet(BuildContext context) {
  return showModalBottomSheet<String>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    builder: (ctx) => const _BotExpenseSheet(),
  );
}

/// Mở form đặt món (/dat) hoặc mở phiên đặt đơn (/modon).
Future<String?> showBotOrderSheet(BuildContext context) {
  return showModalBottomSheet<String>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    builder: (ctx) => const _BotOrderSheet(),
  );
}

/// Mở form thao tác quỹ nhóm (/quy, /gopquy, /chiquy).
Future<String?> showBotFundSheet(BuildContext context) {
  return showModalBottomSheet<String>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    builder: (ctx) => const _BotFundSheet(),
  );
}

/// Mở trợ lý AI tự nhiên (@bot ...) kèm gợi ý mẫu bấm 1 chạm.
Future<String?> showBotAiAssistantSheet(BuildContext context) {
  return showModalBottomSheet<String>(
    context: context,
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    builder: (ctx) => const _BotAiSheet(),
  );
}

Widget _sheetContainer(BuildContext context, {required String title, required IconData icon, required Widget child}) {
  final bottomInset = MediaQuery.of(context).viewInsets.bottom;
  return Container(
    padding: EdgeInsets.fromLTRB(20, 14, 20, bottomInset + 20),
    decoration: const BoxDecoration(
      color: Colors.white,
      borderRadius: BorderRadius.vertical(top: Radius.circular(22)),
    ),
    child: SafeArea(
      top: false,
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Center(
              child: Container(
                width: 40,
                height: 4,
                margin: const EdgeInsets.only(bottom: 14),
                decoration: BoxDecoration(
                  color: AppColors.n300,
                  borderRadius: BorderRadius.circular(99),
                ),
              ),
            ),
            Row(
              children: [
                Container(
                  padding: const EdgeInsets.all(8),
                  decoration: BoxDecoration(
                    color: AppColors.primary.withValues(alpha: 0.1),
                    borderRadius: BorderRadius.circular(10),
                  ),
                  child: Icon(icon, size: 18, color: AppColors.primary),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Text(
                    title,
                    style: const TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w700,
                      color: AppColors.n900,
                    ),
                  ),
                ),
                IconButton(
                  icon: const Icon(Icons.close, size: 20, color: AppColors.n500),
                  onPressed: () => Navigator.of(context).pop(),
                ),
              ],
            ),
            const SizedBox(height: 12),
            child,
          ],
        ),
      ),
    ),
  );
}

InputDecoration _fieldDecor(String label, {String? hint}) {
  return InputDecoration(
    labelText: label,
    hintText: hint,
    filled: true,
    fillColor: const Color(0xFFF6F7F9),
    border: OutlineInputBorder(
      borderRadius: BorderRadius.circular(12),
      borderSide: BorderSide.none,
    ),
    contentPadding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
  );
}

// ------------------------------------------------------------------ 1. Vote Sheet

class _BotVoteSheet extends StatefulWidget {
  const _BotVoteSheet();

  @override
  State<_BotVoteSheet> createState() => _BotVoteSheetState();
}

class _BotVoteSheetState extends State<_BotVoteSheet> {
  final _titleController = TextEditingController();
  final List<TextEditingController> _optionControllers = [
    TextEditingController(),
    TextEditingController(),
  ];

  @override
  void dispose() {
    _titleController.dispose();
    for (final c in _optionControllers) {
      c.dispose();
    }
    super.dispose();
  }

  void _addOption() {
    if (_optionControllers.length >= 8) return;
    setState(() => _optionControllers.add(TextEditingController()));
  }

  void _removeOption(int idx) {
    if (_optionControllers.length <= 2) return;
    setState(() {
      final removed = _optionControllers.removeAt(idx);
      removed.dispose();
    });
  }

  void _submit() {
    final title = _titleController.text.trim().replaceAll('|', ' ');
    final options = _optionControllers
        .map((c) => c.text.trim().replaceAll('|', ' '))
        .where((s) => s.isNotEmpty)
        .toList();
    if (title.isEmpty || options.length < 2) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Vui lòng nhập tiêu đề và ít nhất 2 lựa chọn.')),
      );
      return;
    }
    Navigator.of(context).pop('/vote $title | ${options.join(' | ')}');
  }

  @override
  Widget build(BuildContext context) {
    return _sheetContainer(
      context,
      title: 'Tạo bình chọn nhóm',
      icon: Icons.poll_outlined,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          TextField(
            controller: _titleController,
            textCapitalization: TextCapitalization.sentences,
            decoration: _fieldDecor('Câu hỏi / Tiêu đề', hint: 'Vd: Tối nay ăn gì?'),
          ),
          const SizedBox(height: 12),
          const Text(
            'Các lựa chọn',
            style: TextStyle(fontSize: 13, fontWeight: FontWeight.w600, color: AppColors.n700),
          ),
          const SizedBox(height: 8),
          for (var i = 0; i < _optionControllers.length; i++)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Row(
                children: [
                  Expanded(
                    child: TextField(
                      controller: _optionControllers[i],
                      textCapitalization: TextCapitalization.sentences,
                      decoration: _fieldDecor('Lựa chọn ${i + 1}', hint: i == 0 ? 'Vd: Lẩu Thái' : 'Vd: Nướng BBQ'),
                    ),
                  ),
                  if (_optionControllers.length > 2) ...[
                    const SizedBox(width: 6),
                    IconButton(
                      onPressed: () => _removeOption(i),
                      icon: const Icon(Icons.remove_circle_outline, color: AppColors.error, size: 20),
                    ),
                  ],
                ],
              ),
            ),
          if (_optionControllers.length < 8)
            Align(
              alignment: Alignment.centerLeft,
              child: TextButton.icon(
                onPressed: _addOption,
                icon: const Icon(Icons.add, size: 18),
                label: const Text('Thêm lựa chọn'),
              ),
            ),
          const SizedBox(height: 10),
          ElevatedButton(
            onPressed: _submit,
            style: ElevatedButton.styleFrom(
              backgroundColor: AppColors.primary,
              foregroundColor: Colors.white,
              padding: const EdgeInsets.symmetric(vertical: 14),
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
            ),
            child: const Text('Tạo bình chọn', style: TextStyle(fontWeight: FontWeight.w600)),
          ),
        ],
      ),
    );
  }
}

// ------------------------------------------------------------------ 2. Expense Sheet

class _BotExpenseSheet extends StatefulWidget {
  const _BotExpenseSheet();

  @override
  State<_BotExpenseSheet> createState() => _BotExpenseSheetState();
}

class _BotExpenseSheetState extends State<_BotExpenseSheet> {
  final _amountController = TextEditingController();
  final _titleController = TextEditingController();

  @override
  void dispose() {
    _amountController.dispose();
    _titleController.dispose();
    super.dispose();
  }

  void _submit() {
    final amt = _amountController.text.trim();
    final title = _titleController.text.trim();
    if (amt.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Vui lòng nhập số tiền (vd: 150k, 1tr2).')),
      );
      return;
    }
    final cmd = title.isEmpty ? '/chi $amt Chi tiêu nhóm' : '/chi $amt $title';
    Navigator.of(context).pop(cmd);
  }

  @override
  Widget build(BuildContext context) {
    const presets = ['50k', '100k', '200k', '500k', '1tr'];
    return _sheetContainer(
      context,
      title: 'Chia tiền nhanh (bạn trả)',
      icon: Icons.add_card_rounded,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          TextField(
            controller: _amountController,
            decoration: _fieldDecor('Số tiền', hint: 'Vd: 240k, 1tr2, 150000'),
          ),
          const SizedBox(height: 8),
          Wrap(
            spacing: 6,
            children: presets
                .map(
                  (p) => ActionChip(
                    label: Text(p, style: const TextStyle(fontSize: 12, fontWeight: FontWeight.w600)),
                    onPressed: () => setState(() => _amountController.text = p),
                  ),
                )
                .toList(),
          ),
          const SizedBox(height: 10),
          TextField(
            controller: _titleController,
            textCapitalization: TextCapitalization.sentences,
            decoration: _fieldDecor('Nội dung', hint: 'Vd: Lẩu thái, Cafe, Grab...'),
          ),
          const SizedBox(height: 14),
          ElevatedButton(
            onPressed: _submit,
            style: ElevatedButton.styleFrom(
              backgroundColor: AppColors.primary,
              foregroundColor: Colors.white,
              padding: const EdgeInsets.symmetric(vertical: 14),
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
            ),
            child: const Text('Gửi đề xuất chia đều', style: TextStyle(fontWeight: FontWeight.w600)),
          ),
        ],
      ),
    );
  }
}

// ------------------------------------------------------------------ 3. Order Sheet

class _BotOrderSheet extends StatefulWidget {
  const _BotOrderSheet();

  @override
  State<_BotOrderSheet> createState() => _BotOrderSheetState();
}

class _BotOrderSheetState extends State<_BotOrderSheet> {
  bool _openNewSession = false;
  final _firstController = TextEditingController();
  final _secondController = TextEditingController();

  @override
  void dispose() {
    _firstController.dispose();
    _secondController.dispose();
    super.dispose();
  }

  void _submit() {
    final a = _firstController.text.trim();
    final b = _secondController.text.trim();
    if (_openNewSession) {
      if (a.isEmpty) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Nhập tên quán muốn mở đơn.')),
        );
        return;
      }
      final ttl = b.isEmpty ? '30p' : b;
      Navigator.of(context).pop('/modon $a $ttl');
    } else {
      if (a.isEmpty || b.isEmpty) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Nhập đủ giá tiền và tên món.')),
        );
        return;
      }
      Navigator.of(context).pop('/dat $a $b');
    }
  }

  @override
  Widget build(BuildContext context) {
    return _sheetContainer(
      context,
      title: 'Đặt món nhóm',
      icon: Icons.fastfood_outlined,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SegmentedButton<bool>(
            segments: const [
              ButtonSegment(value: false, label: Text('Thêm món (/dat)')),
              ButtonSegment(value: true, label: Text('Mở đơn mới (/modon)')),
            ],
            selected: {_openNewSession},
            onSelectionChanged: (s) {
              setState(() {
                _openNewSession = s.first;
                _firstController.clear();
                _secondController.clear();
              });
            },
          ),
          const SizedBox(height: 12),
          if (_openNewSession) ...[
            TextField(
              controller: _firstController,
              textCapitalization: TextCapitalization.sentences,
              decoration: _fieldDecor('Tên quán', hint: 'Vd: Phúc Long, Highlands...'),
            ),
            const SizedBox(height: 10),
            TextField(
              controller: _secondController,
              decoration: _fieldDecor('Thời hạn mở đơn', hint: 'Vd: 30p (mặc định 30 phút)'),
            ),
          ] else ...[
            TextField(
              controller: _firstController,
              decoration: _fieldDecor('Giá món', hint: 'Vd: 45k, 55000'),
            ),
            const SizedBox(height: 10),
            TextField(
              controller: _secondController,
              textCapitalization: TextCapitalization.sentences,
              decoration: _fieldDecor('Tên món', hint: 'Vd: Trà sữa Ô long ít đường'),
            ),
          ],
          const SizedBox(height: 14),
          ElevatedButton(
            onPressed: _submit,
            style: ElevatedButton.styleFrom(
              backgroundColor: AppColors.primary,
              foregroundColor: Colors.white,
              padding: const EdgeInsets.symmetric(vertical: 14),
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
            ),
            child: Text(
              _openNewSession ? 'Mở phiên đặt đơn' : 'Thêm món vào đơn',
              style: const TextStyle(fontWeight: FontWeight.w600),
            ),
          ),
        ],
      ),
    );
  }
}

// ------------------------------------------------------------------ 4. Fund Sheet

class _BotFundSheet extends StatefulWidget {
  const _BotFundSheet();

  @override
  State<_BotFundSheet> createState() => _BotFundSheetState();
}

class _BotFundSheetState extends State<_BotFundSheet> {
  String _mode = 'VIEW'; // VIEW, IN, OUT
  final _amountController = TextEditingController();
  final _noteController = TextEditingController();

  @override
  void dispose() {
    _amountController.dispose();
    _noteController.dispose();
    super.dispose();
  }

  void _submit() {
    if (_mode == 'VIEW') {
      Navigator.of(context).pop('/quy');
      return;
    }
    final amt = _amountController.text.trim();
    if (amt.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Vui lòng nhập số tiền.')),
      );
      return;
    }
    final note = _noteController.text.trim();
    final prefix = _mode == 'IN' ? '/gopquy' : '/chiquy';
    Navigator.of(context).pop(note.isEmpty ? '$prefix $amt' : '$prefix $amt $note');
  }

  @override
  Widget build(BuildContext context) {
    return _sheetContainer(
      context,
      title: 'Quỹ nhóm',
      icon: Icons.savings_outlined,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          SegmentedButton<String>(
            segments: const [
              ButtonSegment(value: 'VIEW', label: Text('Xem quỹ')),
              ButtonSegment(value: 'IN', label: Text('Góp quỹ')),
              ButtonSegment(value: 'OUT', label: Text('Chi quỹ')),
            ],
            selected: {_mode},
            onSelectionChanged: (s) => setState(() => _mode = s.first),
          ),
          if (_mode != 'VIEW') ...[
            const SizedBox(height: 12),
            TextField(
              controller: _amountController,
              decoration: _fieldDecor('Số tiền', hint: 'Vd: 500k, 200k'),
            ),
            const SizedBox(height: 10),
            TextField(
              controller: _noteController,
              textCapitalization: TextCapitalization.sentences,
              decoration: _fieldDecor('Ghi chú', hint: _mode == 'IN' ? 'Vd: Đóng quỹ tháng 12' : 'Vd: Mua nước cho nhóm'),
            ),
          ],
          const SizedBox(height: 14),
          ElevatedButton(
            onPressed: _submit,
            style: ElevatedButton.styleFrom(
              backgroundColor: AppColors.primary,
              foregroundColor: Colors.white,
              padding: const EdgeInsets.symmetric(vertical: 14),
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
            ),
            child: Text(
              _mode == 'VIEW'
                  ? 'Xem số dư quỹ hiện tại'
                  : (_mode == 'IN' ? 'Gửi đề xuất góp quỹ' : 'Gửi đề xuất chi quỹ'),
              style: const TextStyle(fontWeight: FontWeight.w600),
            ),
          ),
        ],
      ),
    );
  }
}

// ------------------------------------------------------------------ 5. AI Assistant Sheet

class _BotAiSheet extends StatefulWidget {
  const _BotAiSheet();

  @override
  State<_BotAiSheet> createState() => _BotAiSheetState();
}

class _BotAiSheetState extends State<_BotAiSheet> {
  final _promptController = TextEditingController();

  static const _examples = [
    'Tối qua đi nhậu hết 1 củ 2 mình trả chia đều',
    'Ăn bún đậu 180k mình bao cả nhóm',
    'Xem ai đang nợ tôi bao nhiêu',
    'Quỹ nhóm còn bao nhiêu tiền?',
  ];

  @override
  void dispose() {
    _promptController.dispose();
    super.dispose();
  }

  void _send([String? override]) {
    final text = (override ?? _promptController.text).trim();
    if (text.isEmpty) return;
    final formatted = text.toLowerCase().startsWith('@bot') ? text : '@bot $text';
    Navigator.of(context).pop(formatted);
  }

  @override
  Widget build(BuildContext context) {
    return _sheetContainer(
      context,
      title: 'Hỏi trợ lý AI tự nhiên',
      icon: Icons.auto_awesome,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          TextField(
            controller: _promptController,
            maxLines: 2,
            textCapitalization: TextCapitalization.sentences,
            decoration: _fieldDecor(
              'Nói như nhắn tin bình thường',
              hint: 'Vd: Lẩu Thái 600k An trả chia cho Bình và Chi',
            ),
          ),
          const SizedBox(height: 12),
          const Text(
            'Ví dụ bấm nhanh:',
            style: TextStyle(fontSize: 12, fontWeight: FontWeight.w600, color: AppColors.n600),
          ),
          const SizedBox(height: 6),
          Wrap(
            spacing: 6,
            runSpacing: 6,
            children: _examples
                .map(
                  (ex) => ActionChip(
                    avatar: const Icon(Icons.auto_awesome, size: 14, color: AppColors.primary),
                    label: Text(ex, style: const TextStyle(fontSize: 12)),
                    onPressed: () => _send(ex),
                  ),
                )
                .toList(),
          ),
          const SizedBox(height: 14),
          ElevatedButton.icon(
            onPressed: () => _send(),
            icon: const Icon(Icons.send_rounded, size: 18),
            label: const Text('Gửi cho AI xử lý', style: TextStyle(fontWeight: FontWeight.w600)),
            style: ElevatedButton.styleFrom(
              backgroundColor: AppColors.primary,
              foregroundColor: Colors.white,
              padding: const EdgeInsets.symmetric(vertical: 14),
              shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(12)),
            ),
          ),
        ],
      ),
    );
  }
}

