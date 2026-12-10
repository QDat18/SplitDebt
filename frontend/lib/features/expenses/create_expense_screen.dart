// Trách nhiệm file: Xây dựng màn hình create expense screen và điều phối tương tác người dùng với trạng thái nghiệp vụ.

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../core/theme/app_colors.dart';
import '../../core/theme/app_dimensions.dart';
import '../../core/theme/app_typography.dart';
import '../../core/widgets/premium_shell.dart';
import '../../core/api/api_client.dart';
import '../../data/repositories/auth_repository.dart';
import '../settlements/group_settlement_screen.dart';
import 'models/expense_item_detail.dart';
import 'receipt/receipt_flow.dart';
import 'receipt/receipt_ocr_lab_screen.dart';
export 'models/expense_item_detail.dart';

/// ----------------------------------------------------------------------------
/// DỮ LIỆU MẪU BAN ĐẦU CHO MÀN HÌNH TẠO KHOẢN CHI
/// ----------------------------------------------------------------------------
class CategoryItem {
  final String id;
  final String name;
  final IconData icon;
  final Color color;

  const CategoryItem({
    required this.id,
    required this.name,
    required this.icon,
    required this.color,
  });
}

class GroupMemberItem {
  final String id;
  final String name;
  final String avatarUrl;
  double amount;
  double percentage;
  double weight;
  bool isSelected;

  GroupMemberItem({
    required this.id,
    required this.name,
    required this.avatarUrl,
    this.amount = 0.0,
    this.percentage = 0.0,
    this.weight = 1.0,
    this.isSelected = true,
  });
}

enum SplitMode { equal, amount, percent, weight, item }

/// ----------------------------------------------------------------------------
/// MÀN HÌNH TẠO KHOẢN CHI CHI TIẾT (CREATE EXPENSE SCREEN)
/// Chuyển động mượt mà, đầy đủ các chế độ chia tiền & chuẩn Design Tokens
/// ----------------------------------------------------------------------------
class CreateExpenseScreen extends ConsumerStatefulWidget {
  final int? groupId;
  final bool isActive;
  final Map<String, dynamic>? editingExpense;
  final String? initialTitle;
  const CreateExpenseScreen({
    super.key,
    this.groupId,
    this.isActive = true,
    this.editingExpense,
    this.initialTitle,
  });

  @override
  ConsumerState<CreateExpenseScreen> createState() =>
      _CreateExpenseScreenState();
}

class _CreateExpenseScreenState extends ConsumerState<CreateExpenseScreen>
    with SingleTickerProviderStateMixin {
  // Controller hiệu ứng chuyển động xuất hiện màn hình
  late AnimationController _animController;
  late Animation<double> _fadeAnim;
  late Animation<Offset> _slideAnim;

  // Controllers cho các ô nhập dữ liệu
  final TextEditingController _amountController = TextEditingController();
  final TextEditingController _titleController = TextEditingController();
  final TextEditingController _noteController = TextEditingController();
  final Map<String, TextEditingController> _percentControllers = {};

  final currencyFormatter =
      NumberFormat.currency(locale: 'vi_VN', symbol: '₫', decimalDigits: 0);

  // Danh mục khoản chi
  final List<CategoryItem> _categories = [
    CategoryItem(
        id: 'food',
        name: 'Ăn uống',
        icon: Icons.restaurant_rounded,
        color: AppColors.error),
    CategoryItem(
        id: 'transport',
        name: 'Di chuyển',
        icon: Icons.directions_car_rounded,
        color: AppColors.avatarPalette[1]),
    CategoryItem(
        id: 'shopping',
        name: 'Mua sắm',
        icon: Icons.shopping_bag_rounded,
        color: AppColors.avatarPalette[3]),
    CategoryItem(
        id: 'entertainment',
        name: 'Giải trí',
        icon: Icons.local_activity_rounded,
        color: AppColors.avatarPalette[0]),
    CategoryItem(
        id: 'stay',
        name: 'Khách sạn',
        icon: Icons.hotel_rounded,
        color: AppColors.avatarPalette[2]),
    CategoryItem(
        id: 'other',
        name: 'Khác',
        icon: Icons.more_horiz_rounded,
        color: AppColors.n500),
  ];

  late CategoryItem _selectedCategory;

  // Danh sách thành viên nhóm mẫu
  late List<GroupMemberItem> _members;
  String _payerId = '';
  DateTime _expenseDate = DateTime.now();
  int? _groupId;
  List<Map<String, dynamic>> _groups = [];
  bool _loadingMembers = true;
  bool _saving = false;
  String? _loadError;

  // Chế độ chia tiền
  SplitMode _splitMode = SplitMode.equal;

  // Danh sách item nếu dùng chế độ chia theo Món (SplitMode.item)
  List<ExpenseItemDetail> _items = [];

  // Ảnh hóa đơn đính kèm (giả lập)
  bool _hasReceipt = false;
  bool _isOcrScanning = false;
  bool _appliedEditingExpense = false;

  bool get _isEditing => widget.editingExpense != null;

  @override
  void initState() {
    super.initState();

    _selectedCategory = _categories.first;
    final editing = widget.editingExpense;
    if (editing != null) {
      _groupId = (editing['groupId'] as num?)?.toInt() ?? widget.groupId;
      _titleController.text = editing['title']?.toString() ?? '';
      _noteController.text = editing['description']?.toString() ?? '';
      final total = (editing['totalAmount'] as num?)?.toDouble() ?? 0;
      if (total > 0) {
        _amountController.text = NumberFormat('#,###', 'vi_VN').format(total.round());
      }
      final dateStr = editing['expenseDate']?.toString();
      if (dateStr != null && dateStr.isNotEmpty) {
        _expenseDate = DateTime.tryParse(dateStr) ?? DateTime.now();
      }
    } else if (widget.initialTitle != null &&
        widget.initialTitle!.trim().isNotEmpty) {
      _titleController.text = widget.initialTitle!.trim();
    }

    _members = [];
    _loadGroups();

    // Animation khởi tạo
    _animController = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 600),
    );

    _fadeAnim = CurvedAnimation(
      parent: _animController,
      curve: Curves.easeOut,
    );

    _slideAnim = Tween<Offset>(
      begin: const Offset(0, 0.08),
      end: Offset.zero,
    ).animate(CurvedAnimation(
      parent: _animController,
      curve: Curves.easeOutCubic,
    ));

    _animController.forward();
    _recalculateSplit();
  }

  Future<void> _loadGroups() async {
    setState(() {
      _loadingMembers = true;
      _loadError = null;
    });
    try {
      final groups = (await ApiClient.get('/groups') as List)
          .map((g) => Map<String, dynamic>.from(g as Map))
          .toList();
      if (!mounted) return;
      _groups = groups;
      final preferred = _groupId ?? widget.groupId;
      _groupId = groups.any((g) => g['id'] == preferred)
          ? preferred
          : (groups.isEmpty ? null : (groups.first['id'] as num).toInt());
      if (_groupId != null) {
        await _loadMembers();
      } else {
        setState(() => _loadingMembers = false);
      }
    } catch (error) {
      if (mounted)
        setState(() {
          _loadError = '$error';
          _loadingMembers = false;
        });
    }
  }

  @override
  void didUpdateWidget(covariant CreateExpenseScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.isActive && !oldWidget.isActive) _loadGroups();
  }

  Future<void> _loadMembers() async {
    setState(() {
      _loadingMembers = true;
      _loadError = null;
    });
    try {
      final currentId = await AuthRepository().getCurrentUserId();
      final data = await ApiClient.get('/groups/$_groupId/members') as List;
      if (!mounted) return;
      for (final controller in _percentControllers.values) {
        controller.dispose();
      }
      _percentControllers.clear();
      _members = data
          .map((m) => GroupMemberItem(
              id: m['userId'].toString(),
              name: m['fullName']?.toString() ?? 'Thành viên',
              avatarUrl: m['avatarUrl']?.toString() ?? ''))
          .toList();
      _payerId = _members.any((m) => m.id == '$currentId')
          ? '$currentId'
          : (_members.isEmpty ? '' : _members.first.id);
      _items = [];
      _applyEditingExpenseIfNeeded();
      _initPercentControllers();
      _recalculateSplit();
      setState(() => _loadingMembers = false);
    } catch (error) {
      if (mounted)
        setState(() {
          _loadError = '$error';
          _loadingMembers = false;
        });
    }
  }

  void _applyEditingExpenseIfNeeded() {
    final editing = widget.editingExpense;
    if (editing == null || _appliedEditingExpense) return;
    _appliedEditingExpense = true;

    final payerId = editing['payerId']?.toString();
    if (payerId != null && _members.any((m) => m.id == payerId)) {
      _payerId = payerId;
    }

    final rawParts = (editing['participants'] as List? ?? [])
        .map((e) => Map<String, dynamic>.from(e as Map))
        .toList();
    if (rawParts.isNotEmpty) {
      final splitStr = rawParts.first['splitType']?.toString().toUpperCase();
      _splitMode = switch (splitStr) {
        'AMOUNT' => SplitMode.amount,
        'PERCENTAGE' || 'PERCENT' => SplitMode.percent,
        'WEIGHT' => SplitMode.weight,
        'ITEM' => SplitMode.item,
        _ => SplitMode.equal,
      };
      final byUserId = {
        for (final p in rawParts) p['userId'].toString(): p,
      };
      for (final m in _members) {
        final matched = byUserId[m.id];
        if (matched != null) {
          m.isSelected = true;
          m.amount = (matched['amount'] as num?)?.toDouble() ?? 0.0;
          m.percentage = (matched['percentage'] as num?)?.toDouble() ?? 0.0;
          m.weight = (matched['weight'] as num?)?.toDouble() ?? 1.0;
        } else {
          m.isSelected = false;
        }
      }
    }

    final rawItems = (editing['items'] as List? ?? [])
        .map((e) => Map<String, dynamic>.from(e as Map))
        .toList();
    if (rawItems.isNotEmpty) {
      _items = rawItems.asMap().entries.map((entry) {
        final item = entry.value;
        final totalPrice = (item['totalPrice'] as num?)?.toDouble() ??
            (((item['unitPrice'] as num?)?.toDouble() ?? 0) *
                ((item['quantity'] as num?)?.toDouble() ?? 1));
        final assigned = (item['participants'] as List? ?? [])
            .map((p) => (p as Map)['userId'].toString())
            .toList();
        return ExpenseItemDetail(
          id: item['id']?.toString() ?? 'edit_${entry.key}',
          name: item['itemName']?.toString() ?? '',
          price: totalPrice,
          assignedMemberIds: assigned,
        );
      }).toList();
    }
  }

  Future<void> _saveExpense() async {
    if (_saving || _groupId == null) return;
    final selected = _members.where((m) => m.isSelected).toList();
    if (_titleController.text.trim().isEmpty ||
        _totalAmount <= 0 ||
        selected.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(const SnackBar(
          content: Text('Nhập tên, số tiền và chọn người tham gia.')));
      return;
    }
    if (_splitMode == SplitMode.item &&
        (_items.isEmpty ||
            _items.any(
                (item) => item.assignedMemberIds.isEmpty || item.price <= 0) ||
            (_items.fold<double>(0, (sum, item) => sum + item.price) -
                        _totalAmount)
                    .abs() >
                0.01)) {
      ScaffoldMessenger.of(context).showSnackBar(const SnackBar(
          content: Text(
              'Mỗi món cần người chia; tổng các món phải bằng tổng khoản chi.')));
      return;
    }
    setState(() => _saving = true);
    try {
      final payload = <String, dynamic>{
        'groupId': _groupId,
        'payerId': int.parse(_payerId),
        'title': _titleController.text.trim(),
        'description': _noteController.text.trim(),
        'totalAmount': _totalAmount,
        'expenseDate': DateFormat('yyyy-MM-dd').format(_expenseDate),
        'splitType': _splitMode.name.toUpperCase(),
        'participants': selected
            .map((m) => {
                  'userId': int.parse(m.id),
                  'amount': m.amount,
                  'percentage': m.percentage,
                  'weight': m.weight
                })
            .toList(),
        if (_items.isNotEmpty)
          'items': _items
              .map((item) => {
                    'itemName': item.name,
                    'quantity': 1,
                    'unitPrice': item.price,
                    if (_splitMode == SplitMode.item)
                      'participants': item.assignedMemberIds
                          .map((id) => {'userId': int.parse(id)})
                          .toList(),
                  })
              .toList(),
      };
      if (_isEditing) {
        final updated = await ApiClient.put(
          '/v1/expenses/${widget.editingExpense!['id']}',
          payload,
        );
        if (!mounted) return;
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text('Đã cập nhật khoản chi và gửi lại yêu cầu xác nhận.'),
          ),
        );
        Navigator.pop(
          context,
          updated is Map ? Map<String, dynamic>.from(updated) : null,
        );
        return;
      }
      await ApiClient.post('/v1/expenses', payload);
      if (!mounted) return;
      _titleController.clear();
      _amountController.clear();
      _noteController.clear();
      ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Đã lưu khoản chi vào nhóm.')));
      await Navigator.push(
          context,
          MaterialPageRoute(
              builder: (_) => GroupSettlementScreen(groupId: _groupId)));
    } catch (error) {
      if (mounted)
        ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(content: Text('Không lưu được khoản chi: $error')));
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  void dispose() {
    _animController.dispose();
    _amountController.dispose();
    _titleController.dispose();
    _noteController.dispose();
    for (var ctrl in _percentControllers.values) {
      ctrl.dispose();
    }
    super.dispose();
  }

  // --- HÀM TÍNH TOÁN VÀ CẬP NHẬT CHẾ ĐỘ CHIA TIỀN ---
  double get _totalAmount {
    final cleanStr = _amountController.text.replaceAll(RegExp(r'[^0-9]'), '');
    return double.tryParse(cleanStr) ?? 0.0;
  }

  String _formatPercent(double p) {
    if (p == p.roundToDouble()) {
      return p.toInt().toString();
    }
    return p.toStringAsFixed(1);
  }

  void _initPercentControllers() {
    for (var m in _members) {
      _percentControllers[m.id] = TextEditingController(
        text: m.isSelected && m.percentage > 0
            ? _formatPercent(m.percentage)
            : (m.isSelected ? '0' : ''),
      );
    }
  }

  void _syncPercentControllers({String? excludeId}) {
    for (var m in _members) {
      if (m.id == excludeId) continue;
      final ctrl = _percentControllers[m.id];
      if (ctrl != null) {
        final formatted = m.isSelected ? _formatPercent(m.percentage) : '';
        if (ctrl.text != formatted) {
          ctrl.value = TextEditingValue(
            text: formatted,
            selection: TextSelection.collapsed(offset: formatted.length),
          );
        }
      }
    }
  }

  void _splitEquallyPercent() {
    HapticFeedback.selectionClick();
    final selected = _members.where((m) => m.isSelected).toList();
    if (selected.isEmpty) return;

    final count = selected.length;
    final basePct = double.parse((100.0 / count).toStringAsFixed(1));
    double runningSum = 0.0;

    for (int i = 0; i < count; i++) {
      if (i == count - 1) {
        selected[i].percentage =
            double.parse((100.0 - runningSum).toStringAsFixed(1));
      } else {
        selected[i].percentage = basePct;
        runningSum += basePct;
      }
    }

    for (var m in _members) {
      if (m.isSelected) {
        m.amount = (_totalAmount * m.percentage) / 100.0;
      } else {
        m.percentage = 0.0;
        m.amount = 0.0;
      }
    }
    _syncPercentControllers();
    setState(() {});
  }

  void _autoBalancePercent([GroupMemberItem? target]) {
    HapticFeedback.lightImpact();
    final selected = _members.where((m) => m.isSelected).toList();
    if (selected.isEmpty) return;

    final targetMember = target ?? selected.last;
    final sumOthers = selected
        .where((m) => m.id != targetMember.id)
        .fold(0.0, (s, m) => s + m.percentage);
    final remaining = (100.0 - sumOthers).clamp(0.0, 100.0);
    final roundedRemaining = double.parse(remaining.toStringAsFixed(1));

    targetMember.percentage = roundedRemaining;
    for (var m in _members) {
      m.amount = (_totalAmount * m.percentage) / 100.0;
    }
    _syncPercentControllers();
    setState(() {});
  }

  void _onPercentChanged(GroupMemberItem editedMember, String value) {
    final cleanVal = value.replaceAll(',', '.').trim();
    final valNum = double.tryParse(cleanVal) ?? 0.0;
    editedMember.percentage = valNum;

    final selectedMembers = _members.where((m) => m.isSelected).toList();
    if (selectedMembers.length > 1) {
      // Tự động tính phần % cho người cuối cùng khi nhập các người trước
      final targetMember = (selectedMembers.last.id == editedMember.id)
          ? (selectedMembers.length >= 2
              ? selectedMembers[selectedMembers.length - 2]
              : null)
          : selectedMembers.last;

      if (targetMember != null && targetMember.id != editedMember.id) {
        final sumOthers = selectedMembers
            .where((m) => m.id != targetMember.id)
            .fold(0.0, (s, m) => s + m.percentage);
        final remaining = 100.0 - sumOthers;
        if (remaining >= 0) {
          final roundedRemaining = double.parse(remaining.toStringAsFixed(1));
          targetMember.percentage = roundedRemaining;
          final targetCtrl = _percentControllers[targetMember.id];
          if (targetCtrl != null) {
            final formatted = _formatPercent(roundedRemaining);
            targetCtrl.value = TextEditingValue(
              text: formatted,
              selection: TextSelection.collapsed(offset: formatted.length),
            );
          }
        }
      }
    }

    for (var m in _members) {
      m.amount = (_totalAmount * m.percentage) / 100.0;
    }
    setState(() {});
  }

  void _recalculateSplit() {
    final selectedMembers = _members.where((m) => m.isSelected).toList();
    final selectedCount = selectedMembers.length;
    if (selectedCount == 0 || _totalAmount <= 0) return;

    if (_splitMode == SplitMode.equal) {
      final perPerson = _totalAmount / selectedCount;
      for (var m in _members) {
        if (m.isSelected) {
          m.amount = perPerson;
          m.percentage = 100.0 / selectedCount;
        } else {
          m.amount = 0.0;
          m.percentage = 0.0;
        }
      }
    } else if (_splitMode == SplitMode.percent) {
      final totalPct = selectedMembers.fold(0.0, (s, m) => s + m.percentage);
      if (totalPct == 0.0) {
        final defaultPct =
            double.parse((100.0 / selectedCount).toStringAsFixed(1));
        double runningSum = 0.0;
        for (int i = 0; i < selectedCount; i++) {
          if (i == selectedCount - 1) {
            selectedMembers[i].percentage =
                double.parse((100.0 - runningSum).toStringAsFixed(1));
          } else {
            selectedMembers[i].percentage = defaultPct;
            runningSum += defaultPct;
          }
        }
      }
      for (var m in _members) {
        if (m.isSelected) {
          m.amount = (_totalAmount * m.percentage) / 100.0;
        } else {
          m.percentage = 0.0;
          m.amount = 0.0;
        }
      }
      _syncPercentControllers();
    } else if (_splitMode == SplitMode.weight) {
      final totalWeight = _members
          .where((m) => m.isSelected)
          .fold(0.0, (sum, m) => sum + m.weight);
      for (var m in _members) {
        if (m.isSelected && totalWeight > 0) {
          m.amount = (_totalAmount * m.weight) / totalWeight;
          m.percentage = (m.weight / totalWeight) * 100.0;
        }
      }
    }
  }

  // Cộng nhanh số tiền (+50k, +100k...)
  void _addQuickAmount(double value) {
    HapticFeedback.lightImpact();
    final current = _totalAmount;
    final updated = current + value;
    _amountController.text =
        currencyFormatter.format(updated).replaceAll('₫', '').trim();
    setState(() {
      _recalculateSplit();
    });
  }

  Future<void> _scanReceiptOCR() async {
    if (_isOcrScanning) return;
    final applied = await ReceiptFlow.run(
      context,
      hasExistingItems: _items.isNotEmpty,
      onScanningChanged: (scanning) {
        if (mounted) {
          setState(() => _isOcrScanning = scanning);
        }
      },
    );
    if (applied == null || !mounted) return;

    setState(() {
      _hasReceipt = true;
      _titleController.text = applied.title;
      if (applied.expenseDate != null) {
        _expenseDate = applied.expenseDate!;
      }
      _amountController.text = currencyFormatter
          .format(applied.totalAmount)
          .replaceAll('₫', '')
          .trim();
      final defaultAssigneeIds = _members
          .where((m) => m.isSelected)
          .map((m) => m.id)
          .toList();
      _items = applied.items
          .map((item) => item.assignedMemberIds.isEmpty
              ? ExpenseItemDetail(
                  id: item.id,
                  name: item.name,
                  price: item.price,
                  assignedMemberIds: List<String>.from(defaultAssigneeIds),
                )
              : item)
          .toList();
      _splitMode = (applied.totalOnly || _items.isEmpty)
          ? SplitMode.equal
          : SplitMode.item;
      _recalculateSplit();
    });
    // Quét hoá đơn chỉ điền sẵn form; nhắc rõ để người dùng không tưởng là đã lưu.
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(
      content: Text('Đã điền từ hoá đơn (ngày ${DateFormat('dd/MM/yyyy').format(_expenseDate)}). '
          'Kiểm tra lại rồi bấm Lưu để thêm vào chi tiêu nhóm.'),
      duration: const Duration(seconds: 5),
    ));
  }

  void _openOcrLab() {
    if (!kDebugMode) return;
    Navigator.of(context).push(
      MaterialPageRoute(builder: (_) => const ReceiptOcrLabScreen()),
    );
  }

  @override
  Widget build(BuildContext context) {
    if (_loadingMembers)
      return const Center(child: CircularProgressIndicator());
    if (_loadError != null || _members.isEmpty)
      return Center(
          child: Column(mainAxisSize: MainAxisSize.min, children: [
        Text(_loadError ??
            'Hãy tạo nhóm và thêm thành viên trước khi ghi khoản chi.'),
        TextButton(onPressed: _loadGroups, child: const Text('Tải lại nhóm')),
      ]));

    return Scaffold(
      backgroundColor: AppColors.n50,
      appBar: _buildAppBar(context),
      body: FadeTransition(
        opacity: _fadeAnim,
        child: SlideTransition(
          position: _slideAnim,
          child: Column(
            children: [
              Expanded(
                child: SingleChildScrollView(
                  physics: const BouncingScrollPhysics(),
                  padding: const EdgeInsets.symmetric(
                      horizontal: AppDimensions.s16,
                      vertical: AppDimensions.s12),
                  child: Center(
                    child: ConstrainedBox(
                      constraints: const BoxConstraints(
                        maxWidth: AppDimensions.maxContentWidth,
                      ),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          // --- 1. THÔNG TIN CƠ BẢN ---
                          PremiumSurface(
                            padding: const EdgeInsets.all(AppDimensions.s16),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                const Text('Nhóm chi tiêu',
                                    style: TextStyle(fontWeight: FontWeight.w600)),
                                const SizedBox(height: 8),
                                DropdownButtonFormField<int>(
                                  value: _groupId,
                                  isExpanded: true,
                                  items: _groups
                                      .map((g) => DropdownMenuItem<int>(
                                          value: (g['id'] as num).toInt(),
                                          child: Text(g['name'] as String)))
                                      .toList(),
                                  onChanged: _saving
                                      ? null
                                      : (id) {
                                          _groupId = id;
                                          _loadMembers();
                                        },
                                ),
                                const SizedBox(height: AppDimensions.s16),
                                const Text('Tên khoản chi',
                                    style: TextStyle(fontWeight: FontWeight.w600)),
                                const SizedBox(height: 8),
                                TextField(
                                  controller: _titleController,
                                  decoration: const InputDecoration(
                                      hintText: 'Ăn tối nhà hàng'),
                                ),
                                const SizedBox(height: AppDimensions.s16),
                                _buildAmountInputCard(),
                                const SizedBox(height: AppDimensions.s16),
                                _buildTitleAndCategoryCard(),
                              ],
                            ),
                          ),
                          const SizedBox(height: AppDimensions.s16),

                          // --- 2. QUÉT HÓA ĐƠN OCR ---
                          _buildReceiptSection(),
                          if (_items.isNotEmpty &&
                              _splitMode != SplitMode.item) ...[
                            const SizedBox(height: AppDimensions.s12),
                            _buildScannedItemsSummaryCard(),
                          ],
                          const SizedBox(height: AppDimensions.s16),

                          // --- 3. NGƯỜI TRẢ TIỀN & NGÀY ---
                          PremiumSurface(
                            padding: const EdgeInsets.all(AppDimensions.s16),
                            child: _buildPayerSelectorCard(),
                          ),
                          const SizedBox(height: AppDimensions.s16),

                          // --- 4. CHẾ ĐỘ CHIA TIỀN (SPLIT MODES) ---
                          PremiumSurface(
                            padding: const EdgeInsets.all(AppDimensions.s16),
                            child: _buildSplitModeSection(),
                          ),
                          const SizedBox(height: AppDimensions.s24),
                        ],
                      ),
                    ),
                  ),
                ),
              ),

              // --- 6. NÚT LƯU KHOẢN CHI THỦ CÔNG / SUBMIT ---
              _buildStickySubmitBar(),
            ],
          ),
        ),
      ),
    );
  }

  // --- APP BAR VỚI BADGE NHÓM DU LỊCH ---
  PreferredSizeWidget _buildAppBar(BuildContext context) =>
      AppBar(title: Text(_isEditing ? 'Chỉnh sửa khoản chi' : 'Thêm khoản chi'));

  // --- CARD Ô NHẬP TỔNG SỐ TIỀN & PHÍM NGHỆ THUẬT ---
  Widget _buildAmountInputCard() =>
      Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        const Text('Số tiền', style: TextStyle(fontWeight: FontWeight.w600)),
        const SizedBox(height: 8),
        TextField(
            controller: _amountController,
            keyboardType: TextInputType.number,
            style: const TextStyle(
                color: AppColors.p500,
                fontSize: 26,
                fontWeight: FontWeight.w800),
            decoration:
                const InputDecoration(hintText: '0', suffixText: 'VND')),
        const SizedBox(height: 8),
        Wrap(children: [
          _buildQuickAmountChip('+50K', 50000),
          _buildQuickAmountChip('+100K', 100000)
        ]),
      ]);

  Widget _buildQuickAmountChip(String label, double amount) {
    return Padding(
      padding: const EdgeInsets.only(right: AppDimensions.s8),
      child: InkWell(
        onTap: () => _addQuickAmount(amount),
        borderRadius: AppDimensions.radius12,
        child: Container(
          padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
          decoration: BoxDecoration(
            color: AppColors.p50,
            borderRadius: AppDimensions.radius12,
            border: Border.all(color: AppColors.p200),
          ),
          child: Text(label,
              style: AppTypography.label
                  .copyWith(color: AppColors.p600, fontSize: 13)),
        ),
      ),
    );
  }

  // --- CARD TIÊU ĐỀ KHOẢN CHI & DANH MỤC HORIZONTAL SCROLL ---
  Widget _buildScannedItemsSummaryCard() {
    return PremiumSurface(
      padding: const EdgeInsets.all(AppDimensions.s16),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              const Icon(Icons.receipt_long_outlined,
                  size: 18, color: AppColors.p500),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  'Chi tiết các món từ hóa đơn OCR (${_items.length})',
                  style: const TextStyle(
                    fontWeight: FontWeight.w700,
                    fontSize: 13.5,
                    color: AppColors.navy900,
                  ),
                ),
              ),
            ],
          ),
          const Divider(height: 18, color: AppColors.n100),
          for (final item in _items)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 4),
              child: Row(
                children: [
                  Expanded(
                    child: Text(
                      item.name,
                      style: const TextStyle(
                        fontSize: 13,
                        color: AppColors.n800,
                      ),
                    ),
                  ),
                  Text(
                    currencyFormatter.format(item.price),
                    style: const TextStyle(
                      fontSize: 13,
                      fontWeight: FontWeight.w700,
                      color: AppColors.navy900,
                    ),
                  ),
                ],
              ),
            ),
        ],
      ),
    );
  }

  Widget _buildTitleAndCategoryCard() =>
      Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        const Text('Danh mục', style: TextStyle(fontWeight: FontWeight.w600)),
        const SizedBox(height: 8),
        Wrap(
            spacing: 6,
            runSpacing: 4,
            children: _categories
                .map((cat) => ChoiceChip(
                    label: Text(cat.name, style: const TextStyle(fontSize: 11)),
                    avatar: Icon(cat.icon, size: 14),
                    selected: _selectedCategory.id == cat.id,
                    onSelected: (_) => setState(() => _selectedCategory = cat),
                    selectedColor: AppColors.p50,
                    backgroundColor: Colors.white,
                    showCheckmark: false,
                    side: const BorderSide(color: AppColors.n200),
                    padding: const EdgeInsets.symmetric(horizontal: 4)))
                .toList()),
      ]);

  // --- KHU VỰC AI SCAN HÓA ĐƠN OCR ---
  Widget _buildReceiptSection() {
    return Container(
      padding: const EdgeInsets.all(AppDimensions.s16),
      decoration: BoxDecoration(
        color: AppColors.n0,
        borderRadius: AppDimensions.radius20,
        boxShadow: AppDimensions.shadowSm,
      ),
      child: Column(
        children: [
          Row(
            children: [
              Container(
                padding: const EdgeInsets.all(8),
                decoration: const BoxDecoration(
                  color: AppColors.p50,
                  shape: BoxShape.circle,
                ),
                child: const Icon(Icons.document_scanner_rounded,
                    color: AppColors.p500, size: 20),
              ),
              const SizedBox(width: AppDimensions.s12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text('Quét hóa đơn OCR',
                        style: AppTypography.label.copyWith(fontSize: 14)),
                    const SizedBox(height: 2),
                    Text('Tự động tách tên món & số tiền',
                        style: AppTypography.caption),
                  ],
                ),
              ),
              const SizedBox(width: AppDimensions.s8),
              if (_isOcrScanning)
                const Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(
                          strokeWidth: 2.2, color: AppColors.p500),
                    ),
                    SizedBox(width: 8),
                    Text(
                      'Đang đọc hoá đơn…',
                      style: TextStyle(fontSize: 12, color: AppColors.p600),
                    ),
                  ],
                )
              else
                OutlinedButton.icon(
                  onPressed: _scanReceiptOCR,
                  onLongPress: kDebugMode ? _openOcrLab : null,
                  style: OutlinedButton.styleFrom(
                    side: const BorderSide(color: AppColors.p500),
                    shape: RoundedRectangleBorder(
                        borderRadius: AppDimensions.radius12),
                    padding:
                        const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
                  ),
                  icon: const Icon(Icons.document_scanner_outlined,
                      size: 16, color: AppColors.p500),
                  label: Text(_hasReceipt ? 'Quét lại' : 'Quét hoá đơn',
                      style: AppTypography.label
                          .copyWith(color: AppColors.p500, fontSize: 13)),
                ),
            ],
          ),
          if (_hasReceipt) ...[
            const SizedBox(height: AppDimensions.s12),
            Container(
              padding: const EdgeInsets.all(AppDimensions.s12),
              decoration: BoxDecoration(
                color: AppColors.successTint,
                borderRadius: AppDimensions.radius12,
                border: Border.all(color: AppColors.success.withOpacity(0.3)),
              ),
              child: Row(
                children: [
                  const Icon(Icons.check_circle_rounded,
                      color: AppColors.success, size: 20),
                  const SizedBox(width: AppDimensions.s8),
                  Expanded(
                    child: Text(
                        _items.isNotEmpty
                            ? 'Đã áp dụng hoá đơn (${_items.length} món)!'
                            : 'Đã áp dụng tổng tiền từ hoá đơn!',
                        style: AppTypography.bodySmall.copyWith(
                            color: AppColors.n800,
                            fontWeight: FontWeight.w600)),
                  ),
                  IconButton(
                    icon: const Icon(Icons.close,
                        size: 16, color: AppColors.n600),
                    onPressed: () {
                      setState(() {
                        _hasReceipt = false;
                      });
                    },
                  ),
                ],
              ),
            ),
          ]
        ],
      ),
    );
  }

  // --- CARD CHỌN NGƯỜI TRẢ TIỀN (PAYER) ---
  Widget _buildPayerSelectorCard() =>
      Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Expanded(
            child:
                Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          const Text('Người trả',
              style: TextStyle(fontWeight: FontWeight.w600)),
          const SizedBox(height: 8),
          DropdownButtonFormField<String>(
              value: _payerId,
              isExpanded: true,
              items: _members
                  .map((m) => DropdownMenuItem(
                      value: m.id,
                      child: Text(m.name,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(fontSize: 12))))
                  .toList(),
              onChanged: (v) => setState(() => _payerId = v!))
        ])),
        const SizedBox(width: 12),
        Expanded(
            child:
                Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          const Text('Ngày', style: TextStyle(fontWeight: FontWeight.w600)),
          const SizedBox(height: 8),
          SizedBox(
            width: double.infinity,
            height: 52,
            child: OutlinedButton.icon(
              onPressed: () async {
                final d = await showDatePicker(
                    context: context,
                    initialDate: _expenseDate,
                    firstDate: DateTime(2000),
                    lastDate: DateTime.now().add(const Duration(days: 365)));
                if (d != null && mounted) setState(() => _expenseDate = d);
              },
              style: OutlinedButton.styleFrom(
                backgroundColor: AppColors.n0,
                foregroundColor: AppColors.n900,
                side: const BorderSide(color: AppColors.n200),
                padding: const EdgeInsets.symmetric(horizontal: 12),
                shape: RoundedRectangleBorder(
                  borderRadius: AppDimensions.radius12,
                ),
                alignment: Alignment.centerLeft,
              ),
              icon: const Icon(Icons.calendar_today_outlined,
                  size: 16, color: AppColors.n600),
              label: Text(
                DateFormat('dd/MM/yyyy').format(_expenseDate),
                style: const TextStyle(fontSize: 13),
              ),
            ),
          )
        ])),
      ]);

  // --- PHẦN CHỌN CHẾ ĐỘ CHIA TIỀN (5 MODES) VỚI TAB CHUYỂN ĐỘNG ---
  Widget _buildSplitModeSection() =>
      Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        const Text('Chia cho', style: TextStyle(fontWeight: FontWeight.w600)),
        const SizedBox(height: 12),
        Wrap(spacing: 4, runSpacing: 6, children: [
          _buildSplitTabItem(
              'Chia đều', SplitMode.equal, Icons.pie_chart_outline),
          _buildSplitTabItem(
              'Số tiền', SplitMode.amount, Icons.payments_outlined),
          _buildSplitTabItem('%', SplitMode.percent, Icons.percent),
          _buildSplitTabItem('Hệ số', SplitMode.weight, Icons.balance),
          _buildSplitTabItem('Theo món', SplitMode.item, Icons.restaurant)
        ]),
        const SizedBox(height: 14),
        _buildActiveSplitContent()
      ]);

  Widget _buildSplitTabItem(String label, SplitMode mode, IconData icon) =>
      ChoiceChip(
          label: Text(label, style: const TextStyle(fontSize: 11)),
          selected: _splitMode == mode,
          showCheckmark: false,
          onSelected: (_) => setState(() {
                _splitMode = mode;
                _recalculateSplit();
              }),
          selectedColor: AppColors.p50,
          backgroundColor: Colors.white,
          padding: const EdgeInsets.symmetric(horizontal: 3));

  Widget _buildActiveSplitContent() {
    switch (_splitMode) {
      case SplitMode.equal:
        return _buildEqualSplitContent();
      case SplitMode.amount:
        return _buildAmountSplitContent();
      case SplitMode.percent:
        return _buildPercentSplitContent();
      case SplitMode.weight:
        return _buildWeightSplitContent();
      case SplitMode.item:
        return _buildItemSplitContent();
    }
  }

  // 1. Chia đều (EQUAL)
  Widget _buildEqualSplitContent() {
    final selectedMembers = _members.where((m) => m.isSelected).toList();
    final perPerson = selectedMembers.isNotEmpty
        ? _totalAmount / selectedMembers.length
        : 0.0;

    return Container(
      key: const ValueKey('equal_split'),
      padding: const EdgeInsets.all(AppDimensions.s16),
      decoration: BoxDecoration(
        color: AppColors.n0,
        borderRadius: AppDimensions.radius20,
        boxShadow: AppDimensions.shadowSm,
      ),
      child: Column(
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Text('Tự động chia đều cho ${selectedMembers.length} người',
                  style:
                      AppTypography.bodySmall.copyWith(color: AppColors.n600)),
              Text('${currencyFormatter.format(perPerson)} /người',
                  style: AppTypography.title
                      .copyWith(color: AppColors.p600, fontSize: 14)),
            ],
          ),
          const Divider(height: 20, color: AppColors.n100),
          ..._members.map((m) {
            return CheckboxListTile(
              contentPadding: EdgeInsets.zero,
              activeColor: AppColors.p500,
              shape:
                  RoundedRectangleBorder(borderRadius: AppDimensions.radius12),
              secondary: CircleAvatar(
                  radius: 16,
                  backgroundImage:
                      m.avatarUrl.isEmpty ? null : NetworkImage(m.avatarUrl)),
              title: Text(m.name,
                  style: AppTypography.bodyMedium
                      .copyWith(fontWeight: FontWeight.w600)),
              subtitle: Text(
                  m.isSelected
                      ? currencyFormatter.format(perPerson)
                      : 'Không tham gia',
                  style: AppTypography.caption.copyWith(
                      color: m.isSelected ? AppColors.p600 : AppColors.n400)),
              value: m.isSelected,
              onChanged: (val) {
                setState(() {
                  m.isSelected = val ?? false;
                  _recalculateSplit();
                });
              },
            );
          }),
        ],
      ),
    );
  }

  // 2. Chia theo Số tiền cụ thể (AMOUNT)
  Widget _buildAmountSplitContent() {
    final sum =
        _members.fold(0.0, (s, m) => s + (m.isSelected ? m.amount : 0.0));
    final diff = _totalAmount - sum;
    final isExact = diff.abs() < 1.0;

    return Container(
      key: const ValueKey('amount_split'),
      padding: const EdgeInsets.all(AppDimensions.s16),
      decoration: BoxDecoration(
        color: AppColors.n0,
        borderRadius: AppDimensions.radius20,
        boxShadow: AppDimensions.shadowSm,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          // Banner cảnh báo lệch số tiền
          Container(
            padding: const EdgeInsets.all(AppDimensions.s12),
            decoration: BoxDecoration(
              color: isExact ? AppColors.successTint : AppColors.warningTint,
              borderRadius: AppDimensions.radius12,
            ),
            child: Row(
              children: [
                Icon(
                    isExact
                        ? Icons.check_circle_rounded
                        : Icons.warning_rounded,
                    color: isExact ? AppColors.success : AppColors.warning,
                    size: 20),
                const SizedBox(width: AppDimensions.s8),
                Expanded(
                  child: Text(
                    isExact
                        ? 'Tổng số tiền nhập vào vừa đủ 100%!'
                        : 'Còn thiếu: ${currencyFormatter.format(diff)}',
                    style: AppTypography.bodySmall.copyWith(
                      fontWeight: FontWeight.w700,
                      color: isExact ? AppColors.success : AppColors.warning,
                    ),
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: AppDimensions.s12),
          ..._members.map((m) {
            return Padding(
              padding: const EdgeInsets.only(bottom: AppDimensions.s12),
              child: Row(
                children: [
                  CircleAvatar(
                      radius: 16,
                      backgroundImage: m.avatarUrl.isEmpty
                          ? null
                          : NetworkImage(m.avatarUrl)),
                  const SizedBox(width: AppDimensions.s8),
                  Expanded(
                      child: Text(m.name,
                          style: AppTypography.bodyMedium
                              .copyWith(fontWeight: FontWeight.w600))),
                  SizedBox(
                    width: 120,
                    height: 40,
                    child: TextField(
                      keyboardType: TextInputType.number,
                      textAlign: TextAlign.right,
                      style: AppTypography.bodyMedium.copyWith(
                          fontWeight: FontWeight.w700, color: AppColors.p600),
                      inputFormatters: [FilteringTextInputFormatter.digitsOnly],
                      decoration: InputDecoration(
                        hintText: '0 ₫',
                        contentPadding: const EdgeInsets.symmetric(
                            horizontal: 10, vertical: 8),
                        fillColor: AppColors.n50,
                        filled: true,
                        border: OutlineInputBorder(
                            borderRadius: AppDimensions.radius12,
                            borderSide:
                                const BorderSide(color: AppColors.n200)),
                      ),
                      onChanged: (val) {
                        final valNum = double.tryParse(val) ?? 0.0;
                        setState(() {
                          m.amount = valNum;
                        });
                      },
                    ),
                  ),
                ],
              ),
            );
          }),
        ],
      ),
    );
  }

  // 3. Chia theo Phần trăm % (PERCENT)
  Widget _buildPercentSplitContent() {
    final selectedMembers = _members.where((m) => m.isSelected).toList();
    final totalPct = selectedMembers.fold(0.0, (s, m) => s + m.percentage);
    final isExact = (totalPct - 100.0).abs() < 0.05;
    final isOver = totalPct > 100.05;
    final remainingPct = (100.0 - totalPct);

    return Container(
      key: const ValueKey('percent_split'),
      padding: const EdgeInsets.all(AppDimensions.s16),
      decoration: BoxDecoration(
        color: AppColors.n0,
        borderRadius: AppDimensions.radius20,
        boxShadow: AppDimensions.shadowSm,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          // Banner trạng thái tổng phần trăm
          Container(
            padding: const EdgeInsets.symmetric(
                horizontal: AppDimensions.s12, vertical: AppDimensions.s8),
            decoration: BoxDecoration(
              color: isExact
                  ? AppColors.successTint
                  : (isOver ? AppColors.errorTint : AppColors.warningTint),
              borderRadius: AppDimensions.radius12,
              border: Border.all(
                color: isExact
                    ? AppColors.success.withOpacity(0.3)
                    : (isOver
                        ? AppColors.error.withOpacity(0.3)
                        : AppColors.warning.withOpacity(0.3)),
              ),
            ),
            child: Row(
              children: [
                Icon(
                  isExact
                      ? Icons.check_circle_rounded
                      : (isOver ? Icons.warning_rounded : Icons.info_rounded),
                  color: isExact
                      ? AppColors.success
                      : (isOver ? AppColors.error : AppColors.warning),
                  size: 20,
                ),
                const SizedBox(width: AppDimensions.s8),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        isExact
                            ? 'Tổng phần trăm: 100% (Đạt chuẩn)'
                            : isOver
                                ? 'Tổng phần trăm: ${_formatPercent(totalPct)}% (Vượt quá ${_formatPercent(totalPct - 100)}%)'
                                : 'Tổng phần trăm: ${_formatPercent(totalPct)}% (Còn thiếu ${_formatPercent(remainingPct)}%)',
                        style: AppTypography.bodySmall.copyWith(
                          fontWeight: FontWeight.w700,
                          color: isExact
                              ? AppColors.success
                              : (isOver ? AppColors.error : AppColors.warning),
                        ),
                      ),
                      Text(
                        isExact
                            ? 'Các phần chia đã khớp hoàn toàn 100%.'
                            : 'Nhập số % cho từng người (tự động tính phần người cuối).',
                        style: AppTypography.caption.copyWith(fontSize: 11),
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),

          const SizedBox(height: AppDimensions.s12),

          // Thanh công cụ nhanh: Chia đều % và Tự bù 100%
          Row(
            children: [
              Expanded(
                child: OutlinedButton.icon(
                  onPressed: _splitEquallyPercent,
                  style: OutlinedButton.styleFrom(
                    padding:
                        const EdgeInsets.symmetric(vertical: 8, horizontal: 8),
                    side: const BorderSide(color: AppColors.p300),
                    shape: RoundedRectangleBorder(
                        borderRadius: AppDimensions.radius12),
                    backgroundColor: AppColors.p50.withOpacity(0.5),
                  ),
                  icon: const Icon(Icons.pie_chart_outline_rounded,
                      size: 16, color: AppColors.p600),
                  label: Text('Chia đều %',
                      style: AppTypography.label
                          .copyWith(fontSize: 12, color: AppColors.p600)),
                ),
              ),
              const SizedBox(width: AppDimensions.s8),
              Expanded(
                child: OutlinedButton.icon(
                  onPressed:
                      remainingPct > 0.05 ? () => _autoBalancePercent() : null,
                  style: OutlinedButton.styleFrom(
                    padding:
                        const EdgeInsets.symmetric(vertical: 8, horizontal: 8),
                    side: BorderSide(
                        color: remainingPct > 0.05
                            ? AppColors.p500
                            : AppColors.n300),
                    shape: RoundedRectangleBorder(
                        borderRadius: AppDimensions.radius12),
                    backgroundColor: remainingPct > 0.05
                        ? AppColors.p50
                        : AppColors.n100.withOpacity(0.3),
                  ),
                  icon: Icon(Icons.auto_fix_high_rounded,
                      size: 16,
                      color: remainingPct > 0.05
                          ? AppColors.p500
                          : AppColors.n400),
                  label: Text('Tự bù 100%',
                      style: AppTypography.label.copyWith(
                          fontSize: 12,
                          color: remainingPct > 0.05
                              ? AppColors.p600
                              : AppColors.n400)),
                ),
              ),
            ],
          ),

          const Divider(height: 24, color: AppColors.n100),

          // Danh sách từng thành viên
          ..._members.map((m) {
            final ctrl = _percentControllers[m.id];
            return Padding(
              padding: const EdgeInsets.only(bottom: AppDimensions.s12),
              child: Row(
                children: [
                  Checkbox(
                    value: m.isSelected,
                    activeColor: AppColors.p500,
                    shape: RoundedRectangleBorder(
                        borderRadius: BorderRadius.circular(4)),
                    onChanged: (val) {
                      setState(() {
                        m.isSelected = val ?? false;
                        if (!m.isSelected) {
                          m.percentage = 0.0;
                          m.amount = 0.0;
                          _percentControllers[m.id]?.text = '0';
                        }
                        _recalculateSplit();
                      });
                    },
                  ),
                  CircleAvatar(
                      radius: 16,
                      backgroundImage: m.avatarUrl.isEmpty
                          ? null
                          : NetworkImage(m.avatarUrl)),
                  const SizedBox(width: AppDimensions.s8),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(m.name,
                            style: AppTypography.bodyMedium
                                .copyWith(fontWeight: FontWeight.w600)),
                        Text(
                          m.isSelected
                              ? currencyFormatter.format(m.amount)
                              : 'Không tham gia',
                          style: AppTypography.caption.copyWith(
                            color:
                                m.isSelected ? AppColors.p600 : AppColors.n400,
                            fontWeight: m.isSelected
                                ? FontWeight.w700
                                : FontWeight.normal,
                          ),
                        ),
                      ],
                    ),
                  ),
                  if (m.isSelected) ...[
                    if (remainingPct > 0.1 &&
                        (100.0 - totalPct + m.percentage) > 0)
                      Padding(
                        padding: const EdgeInsets.only(right: 6),
                        child: InkWell(
                          onTap: () => _autoBalancePercent(m),
                          borderRadius: AppDimensions.radius8,
                          child: Container(
                            padding: const EdgeInsets.symmetric(
                                horizontal: 6, vertical: 4),
                            decoration: BoxDecoration(
                              color: AppColors.p50,
                              borderRadius: AppDimensions.radius8,
                              border: Border.all(color: AppColors.p200),
                            ),
                            child: Row(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                const Icon(Icons.add_rounded,
                                    size: 12, color: AppColors.p600),
                                Text('Bù',
                                    style: AppTypography.caption.copyWith(
                                        fontSize: 10,
                                        color: AppColors.p600,
                                        fontWeight: FontWeight.w700)),
                              ],
                            ),
                          ),
                        ),
                      ),
                    SizedBox(
                      width: 85,
                      height: 42,
                      child: TextField(
                        controller: ctrl,
                        keyboardType: const TextInputType.numberWithOptions(
                            decimal: true),
                        textAlign: TextAlign.right,
                        style: AppTypography.bodyMedium.copyWith(
                            fontWeight: FontWeight.w700,
                            color: AppColors.p600,
                            fontSize: 15),
                        inputFormatters: [
                          FilteringTextInputFormatter.allow(
                              RegExp(r'^\d*[\.,]?\d{0,2}')),
                        ],
                        decoration: InputDecoration(
                          hintText: '0',
                          suffixText: '%',
                          suffixStyle: AppTypography.bodySmall.copyWith(
                              fontWeight: FontWeight.w700,
                              color: AppColors.p500),
                          contentPadding: const EdgeInsets.symmetric(
                              horizontal: 10, vertical: 8),
                          fillColor: AppColors.n50,
                          filled: true,
                          border: OutlineInputBorder(
                              borderRadius: AppDimensions.radius12,
                              borderSide:
                                  const BorderSide(color: AppColors.n200)),
                          enabledBorder: OutlineInputBorder(
                              borderRadius: AppDimensions.radius12,
                              borderSide:
                                  const BorderSide(color: AppColors.n200)),
                          focusedBorder: OutlineInputBorder(
                              borderRadius: AppDimensions.radius12,
                              borderSide: const BorderSide(
                                  color: AppColors.p500, width: 1.8)),
                        ),
                        onChanged: (val) => _onPercentChanged(m, val),
                      ),
                    ),
                  ],
                ],
              ),
            );
          }),
        ],
      ),
    );
  }

  // 4. Chia theo Tỷ trọng / Hệ số (WEIGHT)
  Widget _buildWeightSplitContent() {
    return Container(
      key: const ValueKey('weight_split'),
      padding: const EdgeInsets.all(AppDimensions.s16),
      decoration: BoxDecoration(
        color: AppColors.n0,
        borderRadius: AppDimensions.radius20,
        boxShadow: AppDimensions.shadowSm,
      ),
      child: Column(
        children: _members.map((m) {
          return Padding(
            padding: const EdgeInsets.only(bottom: AppDimensions.s12),
            child: Row(
              children: [
                CircleAvatar(
                    radius: 16,
                    backgroundImage:
                        m.avatarUrl.isEmpty ? null : NetworkImage(m.avatarUrl)),
                const SizedBox(width: AppDimensions.s8),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(m.name,
                          style: AppTypography.bodyMedium
                              .copyWith(fontWeight: FontWeight.w600)),
                      Text(currencyFormatter.format(m.amount),
                          style: AppTypography.caption.copyWith(
                              color: AppColors.p600,
                              fontWeight: FontWeight.w700)),
                    ],
                  ),
                ),

                // Bộ tăng giảm Hệ số (+ / -)
                Container(
                  decoration: BoxDecoration(
                    color: AppColors.n50,
                    borderRadius: AppDimensions.radius12,
                    border: Border.all(color: AppColors.n200),
                  ),
                  child: Row(
                    children: [
                      IconButton(
                        icon: const Icon(Icons.remove,
                            size: 16, color: AppColors.n700),
                        onPressed: () {
                          if (m.weight > 0.5) {
                            setState(() {
                              m.weight -= 0.5;
                              _recalculateSplit();
                            });
                          }
                        },
                      ),
                      Text('${m.weight}x',
                          style: AppTypography.label
                              .copyWith(color: AppColors.p600)),
                      IconButton(
                        icon: const Icon(Icons.add,
                            size: 16, color: AppColors.p600),
                        onPressed: () {
                          setState(() {
                            m.weight += 0.5;
                            _recalculateSplit();
                          });
                        },
                      ),
                    ],
                  ),
                ),
              ],
            ),
          );
        }).toList(),
      ),
    );
  }

  // 5. Chia theo Món ăn / Món hàng (ITEM)
  Widget _buildItemSplitContent() {
    return Container(
      key: const ValueKey('item_split'),
      padding: const EdgeInsets.all(AppDimensions.s16),
      decoration: BoxDecoration(
        color: AppColors.n0,
        borderRadius: AppDimensions.radius20,
        boxShadow: AppDimensions.shadowSm,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Text('Danh sách món ăn (${_items.length})',
                  style: AppTypography.label),
              TextButton.icon(
                onPressed: _addNewItemDialog,
                icon: const Icon(Icons.add_circle_outline_rounded,
                    size: 16, color: AppColors.p500),
                label: Text('Thêm món',
                    style: AppTypography.label
                        .copyWith(color: AppColors.p500, fontSize: 13)),
              ),
            ],
          ),
          const SizedBox(height: AppDimensions.s8),
          if (_items.isEmpty)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 20),
              child: Center(
                child: Text(
                    'Bấm "Quét bill" hoặc "Thêm món" để chia từng món ăn!',
                    style: AppTypography.caption),
              ),
            )
          else
            ..._items.map((item) {
              return Container(
                margin: const EdgeInsets.only(bottom: AppDimensions.s12),
                padding: const EdgeInsets.all(AppDimensions.s12),
                decoration: BoxDecoration(
                  color: AppColors.n50,
                  borderRadius: AppDimensions.radius12,
                  border: Border.all(color: AppColors.n200),
                ),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      children: [
                        Text(item.name,
                            style: AppTypography.bodyMedium
                                .copyWith(fontWeight: FontWeight.w700)),
                        Text(currencyFormatter.format(item.price),
                            style: AppTypography.bodyMedium.copyWith(
                                fontWeight: FontWeight.w700,
                                color: AppColors.p600)),
                      ],
                    ),
                    const SizedBox(height: 6),
                    Wrap(
                      spacing: 6,
                      children: _members.map((m) {
                        final isAssigned =
                            item.assignedMemberIds.contains(m.id);
                        return FilterChip(
                          label: Text(m.name,
                              style: TextStyle(
                                  fontSize: 11,
                                  color: isAssigned
                                      ? AppColors.p700
                                      : AppColors.n600)),
                          selected: isAssigned,
                          selectedColor: AppColors.p100,
                          onSelected: (val) {
                            setState(() {
                              if (val) {
                                item.assignedMemberIds.add(m.id);
                              } else {
                                item.assignedMemberIds.remove(m.id);
                              }
                            });
                          },
                        );
                      }).toList(),
                    ),
                  ],
                ),
              );
            }),
        ],
      ),
    );
  }

  // Dialog Thêm món ăn mới thủ công
  void _addNewItemDialog() {
    final itemNameCtrl = TextEditingController();
    final itemPriceCtrl = TextEditingController();

    showDialog(
      context: context,
      builder: (ctx) {
        return AlertDialog(
          shape: RoundedRectangleBorder(borderRadius: AppDimensions.radius20),
          title: Text('Thêm món ăn mới', style: AppTypography.title),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                controller: itemNameCtrl,
                decoration: const InputDecoration(
                    labelText: 'Tên món (Ví dụ: Lẩu thái)'),
              ),
              const SizedBox(height: 12),
              TextField(
                controller: itemPriceCtrl,
                keyboardType: TextInputType.number,
                decoration: const InputDecoration(labelText: 'Giá món (₫)'),
              ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(ctx),
              child: const Text('Hủy'),
            ),
            ElevatedButton(
              onPressed: () {
                if (itemNameCtrl.text.isNotEmpty &&
                    itemPriceCtrl.text.isNotEmpty) {
                  final price = double.tryParse(itemPriceCtrl.text) ?? 0;
                  setState(() {
                    _items.add(ExpenseItemDetail(
                      id: DateTime.now().millisecondsSinceEpoch.toString(),
                      name: itemNameCtrl.text,
                      price: price,
                      assignedMemberIds: _members.map((m) => m.id).toList(),
                    ));
                  });
                  Navigator.pop(ctx);
                }
              },
              child: const Text('Thêm'),
            ),
          ],
        );
      },
    );
  }

  // --- thanh NÚT LƯU KHOẢN CHI DƯỚI CÙNG (STICKY SUBMIT BAR) ---
  Widget _buildStickySubmitBar() => SafeArea(
      child: Padding(
          padding: const EdgeInsets.all(20),
          child: SizedBox(
              width: double.infinity,
              child: FilledButton(
                  onPressed: _saving ? null : _saveExpense,
                  child: Text(_saving
                      ? 'Đang lưu...'
                      : (_isEditing ? 'Cập nhật khoản chi' : 'Lưu khoản chi'))))));
}
