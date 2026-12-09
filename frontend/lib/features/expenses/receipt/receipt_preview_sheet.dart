// Trách nhiệm file: Màn hình xem trước & chỉnh sửa kết quả quét hoá đơn dạng bảng (ReceiptPreviewSheet).

import 'dart:io';
import 'dart:math' as math;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../../../core/network/dio_client.dart';
import '../../../core/theme/app_colors.dart';
import '../../../core/theme/app_dimensions.dart';
import 'receipt_applier.dart';
import 'receipt_models.dart';

enum PreviewAction { rescan, use, totalOnly }

class ReceiptPreviewSheet extends StatefulWidget {
  final ParsedReceipt receipt;
  final String? imagePath;
  final String? rawOcrText;
  final ValueChanged<ParsedReceipt>? onEdited;

  const ReceiptPreviewSheet({
    super.key,
    required this.receipt,
    this.imagePath,
    this.rawOcrText,
    this.onEdited,
  });

  @override
  State<ReceiptPreviewSheet> createState() => _ReceiptPreviewSheetState();
}

class _EditableItemRow {
  final TextEditingController nameController;
  final TextEditingController qtyController;
  final TextEditingController priceController;

  _EditableItemRow({
    required String name,
    required int quantity,
    required int totalPrice,
  })  : nameController = TextEditingController(text: name),
        qtyController = TextEditingController(text: '$quantity'),
        priceController = TextEditingController(text: '$totalPrice');

  void dispose() {
    nameController.dispose();
    qtyController.dispose();
    priceController.dispose();
  }
}

class _ReceiptPreviewSheetState extends State<ReceiptPreviewSheet> {
  late final List<_EditableItemRow> _rows;
  bool _showImage = false;
  bool _aiLoading = false;
  bool _viaAi = false;
  String? _storeName;
  late int _totalAmount;
  late List<ParsedAdjustment> _adjustments;
  late List<String> _warnings;

  @override
  void initState() {
    super.initState();
    _storeName = widget.receipt.storeName;
    _totalAmount = widget.receipt.totalAmount;
    _adjustments = List<ParsedAdjustment>.from(widget.receipt.adjustments);
    _warnings = List<String>.from(widget.receipt.warnings);
    _rows = widget.receipt.items
        .map(
          (item) => _EditableItemRow(
            name: item.name,
            quantity: item.quantity,
            totalPrice: item.totalPrice,
          ),
        )
        .toList();
  }

  @override
  void didUpdateWidget(covariant ReceiptPreviewSheet oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.receipt != widget.receipt) {
      _viaAi = false;
      _storeName = widget.receipt.storeName;
      _totalAmount = widget.receipt.totalAmount;
      _adjustments = List<ParsedAdjustment>.from(widget.receipt.adjustments);
      _warnings = List<String>.from(widget.receipt.warnings);
      for (final row in _rows) {
        row.dispose();
      }
      _rows
        ..clear()
        ..addAll(
          widget.receipt.items.map(
            (item) => _EditableItemRow(
              name: item.name,
              quantity: item.quantity,
              totalPrice: item.totalPrice,
            ),
          ),
        );
    }
  }

  @override
  void dispose() {
    for (final row in _rows) {
      row.dispose();
    }
    super.dispose();
  }

  ParsedReceipt _buildCurrentReceipt() {
    final items = _rows.map((r) {
      final name = r.nameController.text.trim();
      final qty = math.max(1, int.tryParse(r.qtyController.text.trim()) ?? 1);
      final price =
          math.max(0, int.tryParse(r.priceController.text.trim()) ?? 0);
      return ParsedItem(
        name: name.isEmpty ? 'Món mới' : name,
        quantity: qty,
        totalPrice: price,
      );
    }).toList();

    return ParsedReceipt(
      storeName: _storeName,
      receiptDate: widget.receipt.receiptDate,
      items: items,
      adjustments: _adjustments,
      totalAmount: _totalAmount,
      warnings: _warnings,
    );
  }

  Future<void> _parseWithAi() async {
    final ocr = widget.rawOcrText?.trim() ?? '';
    if (ocr.isEmpty || _aiLoading) return;
    setState(() => _aiLoading = true);
    try {
      final resp = await dioClient.post(
        '/receipts/parse',
        data: {'ocrText': ocr},
      );
      final body = resp.data;
      final data = body is Map ? body['data'] : null;
      if (data is! Map) {
        _showAiFallbackSnack('AI tạm thời không khả dụng, giữ kết quả cục bộ.');
        return;
      }
      final rawItems = data['items'];
      if (rawItems is! List || rawItems.isEmpty) {
        _showAiFallbackSnack('AI chưa tách được món, giữ kết quả cục bộ.');
        return;
      }
      final newRows = <_EditableItemRow>[];
      var aiRowsSum = 0;
      for (final item in rawItems) {
        if (item is! Map) continue;
        final name = '${item['name'] ?? ''}'.trim();
        if (name.isEmpty) continue;
        final qty = math.max(1, (item['quantity'] as num?)?.toInt() ?? 1);
        final unitPrice = math.max(0, (item['unitPrice'] as num?)?.toInt() ?? 0);
        final rawLineTotal = math.max(0, (item['lineTotal'] as num?)?.toInt() ?? 0);
        final lineTotal = rawLineTotal > 0 ? rawLineTotal : (qty * unitPrice);
        aiRowsSum += lineTotal;
        newRows.add(
          _EditableItemRow(name: name, quantity: qty, totalPrice: lineTotal),
        );
      }
      if (newRows.isEmpty) {
        _showAiFallbackSnack('AI chưa tách được món, giữ kết quả cục bộ.');
        return;
      }
      for (final r in _rows) {
        r.dispose();
      }
      _rows
        ..clear()
        ..addAll(newRows);
      final rawStore = data['storeName'];
      final aiStore = rawStore is String ? rawStore.trim() : '';
      if (aiStore.isNotEmpty && aiStore.toLowerCase() != 'null') {
        _storeName = aiStore;
      }
      final vat = (data['vat'] as num?)?.toInt() ?? 0;
      final discount = (data['discount'] as num?)?.toInt() ?? 0;
      final aiTotal = (data['total'] as num?)?.toInt();
      if (aiTotal != null && aiTotal > 0) {
        _totalAmount = aiTotal;
      } else {
        _totalAmount = math.max(0, aiRowsSum + vat - discount);
      }
      final newAdjustments = <ParsedAdjustment>[];
      if (vat > 0) {
        newAdjustments.add(
          ParsedAdjustment(type: AdjustmentType.vat, label: 'VAT', amount: vat),
        );
      }
      if (discount > 0) {
        newAdjustments.add(
          ParsedAdjustment(
            type: AdjustmentType.discount,
            label: 'Giảm giá',
            amount: -discount,
          ),
        );
      }
      _adjustments = newAdjustments;
      final newWarnings = <String>[];
      if (data['totalMismatch'] == true) {
        newWarnings.add(
          'Tổng các món AI tách chưa khớp tổng hóa đơn — vui lòng kiểm tra lại.',
        );
      }
      _warnings = newWarnings;
      _viaAi = true;
      _notifyChanged();
    } catch (_) {
      _showAiFallbackSnack('Không gọi được AI, giữ nguyên kết quả quét cục bộ.');
    } finally {
      if (mounted) {
        setState(() => _aiLoading = false);
      }
    }
  }

  void _showAiFallbackSnack(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(message)),
    );
  }

  void _notifyChanged() {
    setState(() {});
    widget.onEdited?.call(_buildCurrentReceipt());
  }

  void _addRow() {
    _rows.add(_EditableItemRow(name: '', quantity: 1, totalPrice: 0));
    _notifyChanged();
  }

  void _removeRow(int index) {
    final removed = _rows.removeAt(index);
    removed.dispose();
    _notifyChanged();
  }

  String _formatVnd(int value) {
    final absVal = value.abs().toString();
    final buf = StringBuffer();
    for (var i = 0; i < absVal.length; i++) {
      if (i > 0 && (absVal.length - i) % 3 == 0) {
        buf.write('.');
      }
      buf.write(absVal[i]);
    }
    return '${buf.toString()}đ';
  }

  String _formatAdjustment(int amount) {
    final formatted = _formatVnd(amount);
    return amount >= 0 ? '+$formatted' : '-$formatted';
  }

  String _formatDate(DateTime date) {
    final dd = date.day.toString().padLeft(2, '0');
    final mm = date.month.toString().padLeft(2, '0');
    return '$dd/$mm/${date.year}';
  }

  @override
  Widget build(BuildContext context) {
    final textTheme = Theme.of(context).textTheme;
    final currentReceipt = _buildCurrentReceipt();
    final applied = ReceiptApplier.apply(currentReceipt, DateTime.now());
    final formTotal = applied.totalAmount;
    final storeSuffix = (_storeName != null && _storeName!.trim().isNotEmpty)
        ? ' · ${_storeName!.trim()}'
        : '';

    return SafeArea(
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxHeight: MediaQuery.of(context).size.height * 0.88,
        ),
        child: Container(
          decoration: const BoxDecoration(
            color: AppColors.n100,
            borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
          ),
          padding: EdgeInsets.fromLTRB(
            AppDimensions.s16,
            AppDimensions.s12,
            AppDimensions.s16,
            AppDimensions.s16 + MediaQuery.of(context).viewInsets.bottom,
          ),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Center(
                child: Container(
                  width: 36,
                  height: 4,
                  margin: const EdgeInsets.only(bottom: AppDimensions.s12),
                  decoration: BoxDecoration(
                    color: AppColors.n300,
                    borderRadius: BorderRadius.circular(2),
                  ),
                ),
              ),
              Row(
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          'Kết quả quét$storeSuffix',
                          style: textTheme.titleMedium?.copyWith(
                            fontWeight: FontWeight.w700,
                            color: AppColors.n900,
                          ),
                        ),
                        if (widget.receipt.receiptDate != null) ...[
                          const SizedBox(height: AppDimensions.s4),
                          Text(
                            _formatDate(widget.receipt.receiptDate!),
                            style: textTheme.bodySmall?.copyWith(
                              color: AppColors.n500,
                            ),
                          ),
                        ],
                      ],
                    ),
                  ),
                  if (widget.imagePath != null)
                    TextButton.icon(
                      onPressed: () => setState(() => _showImage = !_showImage),
                      icon: Icon(
                        _showImage
                            ? Icons.visibility_off_outlined
                            : Icons.image_outlined,
                        size: 16,
                      ),
                      label: Text(_showImage ? 'Ẩn ảnh' : 'Xem ảnh'),
                    ),
                ],
              ),
              if (_showImage && widget.imagePath != null) ...[
                const SizedBox(height: AppDimensions.s8),
                ClipRRect(
                  borderRadius: BorderRadius.circular(12),
                  child: SizedBox(
                    height: 150,
                    child: InteractiveViewer(
                      child: Image.file(
                        File(widget.imagePath!),
                        fit: BoxFit.contain,
                      ),
                    ),
                  ),
                ),
              ],
              const SizedBox(height: AppDimensions.s12),
              Flexible(
                child: SingleChildScrollView(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Container(
                        padding: const EdgeInsets.all(AppDimensions.s12),
                        decoration: BoxDecoration(
                          color: AppColors.n0,
                          borderRadius: BorderRadius.circular(14),
                          boxShadow: AppDimensions.shadowSm,
                        ),
                        child: Column(
                          children: [
                            // Table header
                            Padding(
                              padding: const EdgeInsets.only(bottom: AppDimensions.s8),
                              child: Row(
                                children: [
                                  Expanded(
                                    child: Text(
                                      'Tên món',
                                      style: textTheme.labelSmall?.copyWith(
                                        color: AppColors.n500,
                                        fontWeight: FontWeight.w600,
                                      ),
                                    ),
                                  ),
                                  const SizedBox(width: 6),
                                  SizedBox(
                                    width: 44,
                                    child: Text(
                                      'SL',
                                      textAlign: TextAlign.center,
                                      style: textTheme.labelSmall?.copyWith(
                                        color: AppColors.n500,
                                        fontWeight: FontWeight.w600,
                                      ),
                                    ),
                                  ),
                                  const SizedBox(width: 6),
                                  SizedBox(
                                    width: 88,
                                    child: Text(
                                      'Thành tiền',
                                      textAlign: TextAlign.right,
                                      style: textTheme.labelSmall?.copyWith(
                                        color: AppColors.n500,
                                        fontWeight: FontWeight.w600,
                                      ),
                                    ),
                                  ),
                                  const SizedBox(width: 28),
                                ],
                              ),
                            ),
                            const Divider(height: 1, color: AppColors.n200),
                            const SizedBox(height: AppDimensions.s4),
                            ...List.generate(_rows.length, (index) {
                              final row = _rows[index];
                              return Padding(
                                key: ObjectKey(row),
                                padding: const EdgeInsets.symmetric(vertical: 4),
                                child: Row(
                                  crossAxisAlignment: CrossAxisAlignment.center,
                                  children: [
                                    Expanded(
                                      child: TextFormField(
                                        controller: row.nameController,
                                        style: textTheme.bodySmall?.copyWith(
                                          color: AppColors.n900,
                                        ),
                                        decoration: _cellDecoration('Tên món'),
                                        onChanged: (_) => _notifyChanged(),
                                      ),
                                    ),
                                    const SizedBox(width: 6),
                                    SizedBox(
                                      width: 44,
                                      child: TextFormField(
                                        controller: row.qtyController,
                                        textAlign: TextAlign.center,
                                        keyboardType: TextInputType.number,
                                        inputFormatters: [
                                          FilteringTextInputFormatter.digitsOnly,
                                        ],
                                        style: textTheme.bodySmall?.copyWith(
                                          color: AppColors.n900,
                                        ),
                                        decoration: _cellDecoration('1'),
                                        onChanged: (_) => _notifyChanged(),
                                      ),
                                    ),
                                    const SizedBox(width: 6),
                                    SizedBox(
                                      width: 88,
                                      child: TextFormField(
                                        controller: row.priceController,
                                        textAlign: TextAlign.right,
                                        keyboardType: TextInputType.number,
                                        inputFormatters: [
                                          FilteringTextInputFormatter.digitsOnly,
                                        ],
                                        style: textTheme.bodySmall?.copyWith(
                                          fontWeight: FontWeight.w600,
                                          color: AppColors.n900,
                                        ),
                                        decoration: _cellDecoration('0'),
                                        onChanged: (_) => _notifyChanged(),
                                      ),
                                    ),
                                    SizedBox(
                                      width: 28,
                                      height: 28,
                                      child: IconButton(
                                        padding: EdgeInsets.zero,
                                        tooltip: 'Xoá món',
                                        icon: const Icon(
                                          Icons.close_rounded,
                                          size: 16,
                                          color: AppColors.n400,
                                        ),
                                        onPressed: () => _removeRow(index),
                                      ),
                                    ),
                                  ],
                                ),
                              );
                            }),
                            Align(
                              alignment: Alignment.centerLeft,
                              child: TextButton.icon(
                                onPressed: _addRow,
                                icon: const Icon(Icons.add_rounded, size: 16),
                                label: const Text('+ Thêm món'),
                                style: TextButton.styleFrom(
                                  foregroundColor: AppColors.p500,
                                  padding: const EdgeInsets.symmetric(
                                    horizontal: 4,
                                    vertical: 4,
                                  ),
                                ),
                              ),
                            ),
                            if (_adjustments.isNotEmpty) ...[
                              const Divider(height: 16, color: AppColors.n200),
                              ..._adjustments.map((adj) {
                                return Padding(
                                  padding: const EdgeInsets.symmetric(
                                    vertical: AppDimensions.s4,
                                  ),
                                  child: Row(
                                    children: [
                                      Expanded(
                                        child: Text(
                                          adj.label,
                                          style: textTheme.bodySmall?.copyWith(
                                            color: AppColors.n600,
                                          ),
                                        ),
                                      ),
                                      const SizedBox(width: AppDimensions.s12),
                                      Text(
                                        _formatAdjustment(adj.amount),
                                        style: textTheme.bodySmall?.copyWith(
                                          fontWeight: FontWeight.w600,
                                          color: adj.amount < 0
                                              ? AppColors.success
                                              : AppColors.n700,
                                        ),
                                      ),
                                    ],
                                  ),
                                );
                              }),
                            ],
                            const Divider(height: 16, color: AppColors.n200),
                            Row(
                              children: [
                                Expanded(
                                  child: Text(
                                    'TỔNG',
                                    style: textTheme.titleSmall?.copyWith(
                                      fontWeight: FontWeight.w700,
                                      color: AppColors.n900,
                                    ),
                                  ),
                                ),
                                Text(
                                  _formatVnd(formTotal),
                                  style: textTheme.titleSmall?.copyWith(
                                    fontWeight: FontWeight.w700,
                                    color: AppColors.p600,
                                  ),
                                ),
                              ],
                            ),
                            if (!applied.adjustmentSkipped &&
                                (formTotal - _totalAmount).abs() > 1000) ...[
                              const SizedBox(height: AppDimensions.s8),
                              Align(
                                alignment: Alignment.centerLeft,
                                child: Text(
                                  'Tổng in trên hoá đơn: ${_formatVnd(_totalAmount)}. Có thể đã sót món, hãy kiểm tra.',
                                  style: textTheme.bodySmall?.copyWith(
                                    color: AppColors.warning,
                                    fontWeight: FontWeight.w500,
                                  ),
                                ),
                              ),
                            ],
                            if (applied.adjustmentSkipped) ...[
                              const SizedBox(height: AppDimensions.s8),
                              Align(
                                alignment: Alignment.centerLeft,
                                child: Text(
                                  'Không áp được giảm giá/phụ phí, hãy kiểm tra lại.',
                                  style: textTheme.bodySmall?.copyWith(
                                    color: AppColors.warning,
                                    fontWeight: FontWeight.w500,
                                  ),
                                ),
                              ),
                            ],
                          ],
                        ),
                      ),
                      if (_warnings.isNotEmpty) ...[
                        const SizedBox(height: AppDimensions.s12),
                        Container(
                          padding: const EdgeInsets.all(AppDimensions.s12),
                          decoration: BoxDecoration(
                            color: AppColors.warningTint,
                            borderRadius: BorderRadius.circular(12),
                          ),
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: _warnings
                                .map(
                                  (w) => Row(
                                    crossAxisAlignment:
                                        CrossAxisAlignment.start,
                                    children: [
                                      const Icon(
                                        Icons.warning_amber_rounded,
                                        size: 18,
                                        color: AppColors.warning,
                                      ),
                                      const SizedBox(width: AppDimensions.s8),
                                      Expanded(
                                        child: Text(
                                          w,
                                          style: textTheme.bodySmall?.copyWith(
                                            color: AppColors.n900,
                                          ),
                                        ),
                                      ),
                                    ],
                                  ),
                                )
                                .toList(),
                          ),
                        ),
                      ],
                      if (_adjustments.isNotEmpty) ...[
                        const SizedBox(height: AppDimensions.s10),
                        Text(
                          'VAT/phí/giảm giá sẽ được chia theo tỉ lệ giá từng món.',
                          style: textTheme.bodySmall?.copyWith(
                            color: AppColors.n600,
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
              ),
              const SizedBox(height: AppDimensions.s14),
              if (widget.rawOcrText != null &&
                  widget.rawOcrText!.trim().isNotEmpty) ...[
                Builder(
                  builder: (context) {
                    final needsAiFix = !_viaAi &&
                        (_warnings.isNotEmpty ||
                            (!applied.adjustmentSkipped &&
                                (formTotal - _totalAmount).abs() > 1000));
                    return SizedBox(
                      width: double.infinity,
                      child: OutlinedButton.icon(
                        onPressed: _aiLoading ? null : _parseWithAi,
                        icon: _aiLoading
                            ? const SizedBox(
                                width: 16,
                                height: 16,
                                child: CircularProgressIndicator(strokeWidth: 2),
                              )
                            : Icon(
                                Icons.auto_awesome,
                                size: 18,
                                color: _viaAi
                                    ? const Color(0xFF15803D)
                                    : (needsAiFix
                                        ? AppColors.warning
                                        : AppColors.p500),
                              ),
                        label: Text(
                          _aiLoading
                              ? 'Đang tách món bằng AI...'
                              : (_viaAi
                                  ? 'Đã tách món bằng AI (Thử lại)'
                                  : (needsAiFix
                                      ? 'Tách lại bằng AI (Sửa dấu & lệch tổng)'
                                      : 'Tách món bằng AI')),
                        ),
                        style: OutlinedButton.styleFrom(
                          backgroundColor:
                              needsAiFix ? AppColors.warningTint : null,
                          foregroundColor: _viaAi
                              ? const Color(0xFF15803D)
                              : (needsAiFix ? AppColors.n900 : AppColors.p600),
                          side: BorderSide(
                            color: _viaAi
                                ? const Color(0xFF86EFAC)
                                : (needsAiFix
                                    ? AppColors.warning
                                    : AppColors.p200),
                          ),
                          padding: const EdgeInsets.symmetric(vertical: 11),
                          shape: RoundedRectangleBorder(
                            borderRadius: BorderRadius.circular(12),
                          ),
                        ),
                      ),
                    );
                  },
                ),
                const SizedBox(height: AppDimensions.s10),
              ],
              Row(
                children: [
                  Expanded(
                    child: OutlinedButton(
                      onPressed: () =>
                          Navigator.of(context).pop(PreviewAction.rescan),
                      style: OutlinedButton.styleFrom(
                        foregroundColor: AppColors.n800,
                        side: const BorderSide(color: AppColors.n300),
                        padding: const EdgeInsets.symmetric(vertical: 14),
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(12),
                        ),
                      ),
                      child: const Text('Quét lại'),
                    ),
                  ),
                  const SizedBox(width: AppDimensions.s12),
                  Expanded(
                    child: ElevatedButton(
                      onPressed: _rows.isEmpty
                          ? null
                          : () {
                              widget.onEdited?.call(_buildCurrentReceipt());
                              Navigator.of(context).pop(PreviewAction.use);
                            },
                      style: ElevatedButton.styleFrom(
                        backgroundColor: AppColors.p500,
                        foregroundColor: AppColors.n0,
                        elevation: 0,
                        padding: const EdgeInsets.symmetric(vertical: 14),
                        shape: RoundedRectangleBorder(
                          borderRadius: BorderRadius.circular(12),
                        ),
                      ),
                      child: const Text('Dùng kết quả'),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: AppDimensions.s4),
              TextButton(
                onPressed: () {
                  widget.onEdited?.call(_buildCurrentReceipt());
                  Navigator.of(context).pop(PreviewAction.totalOnly);
                },
                style: TextButton.styleFrom(
                  foregroundColor: AppColors.n700,
                ),
                child: const Text('Chỉ dùng tổng tiền'),
              ),
            ],
          ),
        ),
      ),
    );
  }

  InputDecoration _cellDecoration(String hint) {
    return InputDecoration(
      hintText: hint,
      isDense: true,
      contentPadding: const EdgeInsets.symmetric(horizontal: 8, vertical: 6),
      filled: true,
      fillColor: AppColors.n100,
      border: OutlineInputBorder(
        borderRadius: BorderRadius.circular(8),
        borderSide: const BorderSide(color: AppColors.n200, width: 0.5),
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(8),
        borderSide: const BorderSide(color: AppColors.n200, width: 0.5),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(8),
        borderSide: const BorderSide(color: AppColors.p500, width: 1),
      ),
    );
  }
}
