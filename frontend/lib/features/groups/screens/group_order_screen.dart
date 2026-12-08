// Trách nhiệm file: Màn hình Đặt đơn nhóm (liên kết GrabFood/ShopeeFood) cho thành viên tự chọn món và chia ship/voucher minh bạch.

import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:url_launcher/url_launcher.dart';
import '../../../core/api/api_client.dart';
import '../../../core/constants/app_constants.dart';
import '../../../core/theme/app_colors.dart';
import '../../../core/theme/pdf_components.dart';
import '../../../data/repositories/auth_repository.dart';
import '../../expenses/receipt/receipt_flow.dart';

class GroupOrderScreen extends StatefulWidget {
  final int groupId;
  final String groupName;
  const GroupOrderScreen({
    super.key,
    required this.groupId,
    required this.groupName,
  });

  @override
  State<GroupOrderScreen> createState() => _GroupOrderScreenState();
}

class _GroupOrderScreenState extends State<GroupOrderScreen> {
  List<Map<String, dynamic>> _orders = [];
  int? _currentUserId;
  bool _loading = true;
  bool _busy = false;
  Timer? _countdownTimer;

  @override
  void initState() {
    super.initState();
    _load();
    _countdownTimer = Timer.periodic(const Duration(seconds: 1), (_) {
      if (!mounted) return;
      final hasOpen = _orders.any((o) => o['status'] == 'OPEN');
      if (hasOpen) setState(() {});
    });
  }

  @override
  void dispose() {
    _countdownTimer?.cancel();
    super.dispose();
  }

  DateTime? _parseServerDeadline(dynamic rawValue) {
    final raw = rawValue?.toString().trim() ?? '';
    if (raw.isEmpty) return null;
    final hasZone =
        raw.endsWith('Z') || RegExp(r'[+-]\d{2}:?\d{2}$').hasMatch(raw);
    return DateTime.tryParse(hasZone ? raw : '${raw}Z')?.toLocal();
  }

  String _formatCountdown(DateTime deadline) {
    final diff = deadline.difference(DateTime.now());
    if (diff.isNegative || diff.inSeconds <= 0) return 'Đã hết giờ gom';
    final mins = diff.inMinutes;
    final secs = diff.inSeconds % 60;
    return 'Còn ${mins.toString().padLeft(2, '0')}:${secs.toString().padLeft(2, '0')}';
  }

  Future<void> _load() async {
    setState(() => _loading = true);
    try {
      _currentUserId ??= await AuthRepository().getCurrentUserId();
      final data = await ApiClient.get('/v1/groups/${widget.groupId}/orders');
      if (!mounted) return;
      setState(() {
        _orders = (data as List? ?? [])
            .map((e) => Map<String, dynamic>.from(e as Map))
            .toList();
        _loading = false;
      });
    } catch (_) {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _createOrderSession() async {
    final storeCtrl = TextEditingController();
    final urlCtrl = TextEditingController();
    var splitMode = 'PROPORTIONAL';
    var deadlineMinutes = 30;

    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setD) => AlertDialog(
          title: const Text('Mở phiên đặt đơn nhóm'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                TextField(
                  controller: storeCtrl,
                  decoration: const InputDecoration(
                    labelText: 'Tên quán (VD: Phúc Long / Cơm tấm)',
                  ),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: urlCtrl,
                  decoration: const InputDecoration(
                    labelText: 'Link GrabFood / Đơn nhóm (tuỳ chọn)',
                    hintText: 'https://food.grab.com/...',
                  ),
                ),
                const SizedBox(height: 12),
                DropdownButtonFormField<int>(
                  value: deadlineMinutes,
                  decoration: const InputDecoration(labelText: 'Thời gian gom món'),
                  items: const [
                    DropdownMenuItem(value: 15, child: Text('15 phút')),
                    DropdownMenuItem(value: 30, child: Text('30 phút')),
                    DropdownMenuItem(value: 60, child: Text('60 phút')),
                  ],
                  onChanged: (v) {
                    if (v != null) setD(() => deadlineMinutes = v);
                  },
                ),
                const SizedBox(height: 12),
                DropdownButtonFormField<String>(
                  value: splitMode,
                  decoration: const InputDecoration(labelText: 'Chia phí ship'),
                  items: const [
                    DropdownMenuItem(
                      value: 'PROPORTIONAL',
                      child: Text('Theo tỷ lệ giá món (Khuyên dùng)'),
                    ),
                    DropdownMenuItem(
                      value: 'EQUAL',
                      child: Text('Chia đều theo đầu người'),
                    ),
                  ],
                  onChanged: (v) {
                    if (v != null) setD(() => splitMode = v);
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
                if (storeCtrl.text.trim().isNotEmpty) {
                  Navigator.pop(ctx, true);
                }
              },
              child: const Text('Mở phiên'),
            ),
          ],
        ),
      ),
    );

    final store = storeCtrl.text.trim();
    final url = urlCtrl.text.trim();
    await Future<void>.delayed(const Duration(milliseconds: 250));
    storeCtrl.dispose();
    urlCtrl.dispose();

    if (ok != true || !mounted) return;
    setState(() => _busy = true);
    try {
      await ApiClient.post('/v1/groups/${widget.groupId}/orders', {
        'storeName': store,
        'sourceUrl': url,
        'shippingSplitMode': splitMode,
        'deadlineMinutes': deadlineMinutes,
      });
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không tạo được phiên đặt đơn: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _addItem(int orderId) async {
    final nameCtrl = TextEditingController();
    final qtyCtrl = TextEditingController(text: '1');
    final priceCtrl = TextEditingController();
    final noteCtrl = TextEditingController();

    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Tự chọn món của bạn'),
        content: SingleChildScrollView(
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextField(
                controller: nameCtrl,
                decoration: const InputDecoration(labelText: 'Tên món'),
              ),
              const SizedBox(height: 10),
              Row(
                children: [
                  SizedBox(
                    width: 80,
                    child: TextField(
                      controller: qtyCtrl,
                      keyboardType: TextInputType.number,
                      decoration: const InputDecoration(labelText: 'SL'),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: TextField(
                      controller: priceCtrl,
                      keyboardType: TextInputType.number,
                      decoration: const InputDecoration(labelText: 'Đơn giá (đ)'),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 10),
              TextField(
                controller: noteCtrl,
                decoration: const InputDecoration(
                  labelText: 'Ghi chú (ít đường, không hành...)',
                ),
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
              final price = double.tryParse(priceCtrl.text.trim()) ?? 0;
              if (nameCtrl.text.trim().isNotEmpty && price > 0) {
                Navigator.pop(ctx, true);
              }
            },
            child: const Text('Thêm món'),
          ),
        ],
      ),
    );

    final name = nameCtrl.text.trim();
    final qty = int.tryParse(qtyCtrl.text.trim()) ?? 1;
    final price = double.tryParse(priceCtrl.text.trim()) ?? 0;
    final note = noteCtrl.text.trim();
    await Future<void>.delayed(const Duration(milliseconds: 250));
    nameCtrl.dispose();
    qtyCtrl.dispose();
    priceCtrl.dispose();
    noteCtrl.dispose();

    if (ok != true || !mounted) return;
    setState(() => _busy = true);
    try {
      await ApiClient.post('/v1/orders/$orderId/items', {
        'itemName': name,
        'quantity': qty,
        'unitPrice': price,
        'note': note,
      });
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không thêm được món: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _openGrabApp(String url) async {
    final target = url.trim().isNotEmpty ? url.trim() : 'https://food.grab.com/vn/vi/';
    final uri = Uri.tryParse(target);
    if (uri != null && await canLaunchUrl(uri)) {
      await launchUrl(uri, mode: LaunchMode.externalApplication);
      return;
    }
    await Clipboard.setData(ClipboardData(text: target));
    if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Không mở được app Grab, đã sao chép link quán.')),
      );
    }
  }

  Future<void> _scanGrabReceipt(int orderId) async {
    final applied = await ReceiptFlow.run(
      context,
      hasExistingItems: false,
      onScanningChanged: (busy) {
        if (mounted) setState(() => _busy = busy);
      },
    );
    if (applied == null || !mounted || applied.items.isEmpty) return;

    setState(() => _busy = true);
    try {
      for (final item in applied.items) {
        if (item.price <= 0) continue;
        await ApiClient.post('/v1/orders/$orderId/items', {
          'itemName': item.name,
          'quantity': 1,
          'unitPrice': item.price,
          'note': 'Nhập từ ảnh đơn Grab (OCR)',
        });
      }
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Đã tự động nhập ${applied.items.length} món từ ảnh Grab!')),
        );
      }
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Lỗi nhập món từ OCR: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _toggleLock(int orderId, bool lock) async {
    setState(() => _busy = true);
    try {
      await ApiClient.post('/v1/orders/$orderId/lock?locked=$lock', {});
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không cập nhật được trạng thái khóa: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _cloneItem(int orderId, Map<String, dynamic> item) async {
    setState(() => _busy = true);
    try {
      await ApiClient.post('/v1/orders/$orderId/items', {
        'itemName': item['itemName'],
        'quantity': 1,
        'unitPrice': item['unitPrice'],
        'note': item['note'],
      });
      await _load();
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              'Đã thêm +1 ${item['itemName']} giống ${item['userName'] ?? 'bạn'}!',
            ),
          ),
        );
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không đặt giống được món: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _shareOrder(Map<String, dynamic> order) {
    final shareToken = order['shareToken']?.toString().trim();
    if (shareToken == null || shareToken.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Chưa có mã chia sẻ bảo mật cho đơn này')),
      );
      return;
    }
    final origin =
        AppConstants.apiBaseUrl.replaceFirst(RegExp(r'/api/?$'), '');
    final url = '$origin/public/orders/$shareToken';
    Clipboard.setData(ClipboardData(text: url));
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(
        content: Text('Đã sao chép link đơn nhóm công khai (kèm chi tiết 3 tầng)!'),
      ),
    );
  }

  Future<void> _removeItem(int orderId, int itemId) async {
    setState(() => _busy = true);
    try {
      await ApiClient.delete('/v1/orders/$orderId/items/$itemId');
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không xóa được món: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _convertOrder(Map<String, dynamic> order) async {
    final shipCtrl = TextEditingController(text: '15000');
    final freeshipCtrl = TextEditingController(text: '0');
    final voucherCtrl = TextEditingController(text: '0');
    var mode = order['shippingSplitMode']?.toString() ?? 'PROPORTIONAL';
    var discountMode =
        order['discountSplitMode']?.toString() ?? 'PROPORTIONAL';
    var payFromFund = false;

    final ok = await showDialog<bool>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setD) => AlertDialog(
          title: const Text('Chốt đơn & Chia tiền 3 tầng'),
          content: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                TextField(
                  controller: shipCtrl,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(labelText: 'Phí giao hàng + nền tảng (đ)'),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: freeshipCtrl,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(labelText: 'Giảm Freeship (trừ thẳng phí ship)'),
                ),
                const SizedBox(height: 10),
                TextField(
                  controller: voucherCtrl,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(labelText: 'Voucher giảm toàn đơn'),
                ),
                const SizedBox(height: 10),
                DropdownButtonFormField<String>(
                  value: mode,
                  decoration: const InputDecoration(labelText: 'Chia phí ship còn lại'),
                  items: const [
                    DropdownMenuItem(value: 'PROPORTIONAL', child: Text('Theo tỷ lệ giá món')),
                    DropdownMenuItem(value: 'EQUAL', child: Text('Chia đều')),
                  ],
                  onChanged: (v) {
                    if (v != null) setD(() => mode = v);
                  },
                ),
                const SizedBox(height: 10),
                DropdownButtonFormField<String>(
                  value: discountMode,
                  decoration: const InputDecoration(labelText: 'Chia Voucher giảm giá'),
                  items: const [
                    DropdownMenuItem(value: 'PROPORTIONAL', child: Text('Theo tỷ lệ giá món (Khuyên dùng)')),
                    DropdownMenuItem(value: 'EQUAL', child: Text('Chia đều')),
                  ],
                  onChanged: (v) {
                    if (v != null) setD(() => discountMode = v);
                  },
                ),
                const SizedBox(height: 8),
                SwitchListTile.adaptive(
                  dense: true,
                  contentPadding: EdgeInsets.zero,
                  title: const Text('Thanh toán bằng Quỹ nhóm'),
                  subtitle: const Text(
                    'Trừ thẳng số dư Quỹ nhóm thay vì ghi nợ từng bạn',
                    style: TextStyle(fontSize: 11.5),
                  ),
                  value: payFromFund,
                  onChanged: (v) => setD(() => payFromFund = v),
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
              onPressed: () => Navigator.pop(ctx, true),
              child: const Text('Chốt & Tạo khoản chi'),
            ),
          ],
        ),
      ),
    );

    final ship = double.tryParse(shipCtrl.text.trim()) ?? 0;
    final freeship = double.tryParse(freeshipCtrl.text.trim()) ?? 0;
    final voucher = double.tryParse(voucherCtrl.text.trim()) ?? 0;
    await Future<void>.delayed(const Duration(milliseconds: 250));
    shipCtrl.dispose();
    freeshipCtrl.dispose();
    voucherCtrl.dispose();

    if (ok != true || !mounted) return;
    setState(() => _busy = true);
    try {
      await ApiClient.post('/v1/orders/${order['id']}/convert', {
        'shippingFee': ship,
        'freeshipDiscount': freeship,
        'orderDiscount': voucher,
        'shippingSplitMode': mode,
        'discountSplitMode': discountMode,
        'payFromGroupFund': payFromFund,
      });
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              payFromFund
                  ? 'Đã chốt đơn nhóm và trừ thẳng từ Quỹ nhóm!'
                  : 'Đã chốt đơn nhóm và gửi thông báo VietQR tới từng thành viên!',
            ),
          ),
        );
      }
      await _load();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không chốt được đơn: $e')),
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
        title: Text('Đặt đơn nhóm • ${widget.groupName}'),
      ),
      floatingActionButton: FloatingActionButton.extended(
        backgroundColor: AppColors.p500,
        foregroundColor: AppColors.n0,
        onPressed: _busy ? null : _createOrderSession,
        icon: const Icon(Icons.add_shopping_cart_rounded),
        label: const Text('Mở đơn Grab mới'),
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : _orders.isEmpty
              ? Center(
                  child: Padding(
                    padding: const EdgeInsets.all(24),
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        const Icon(Icons.delivery_dining_rounded,
                            size: 52, color: AppColors.p500),
                        const SizedBox(height: 12),
                        const Text(
                          'Chưa có phiên đặt đơn nhóm nào',
                          style: TextStyle(fontSize: 16, fontWeight: FontWeight.w700),
                        ),
                        const SizedBox(height: 6),
                        const Text(
                          'Dán link quán GrabFood để mọi người tự chọn món trên máy của mình.',
                          textAlign: TextAlign.center,
                          style: TextStyle(color: AppColors.n500, fontSize: 13),
                        ),
                      ],
                    ),
                  ),
                )
              : RefreshIndicator(
                  onRefresh: _load,
                  child: ListView(
                    padding: const EdgeInsets.fromLTRB(16, 16, 16, 90),
                    children: [
                      for (final order in _orders) _buildOrderCard(order),
                    ],
                  ),
                ),
    );
  }

  Widget _buildOrderCard(Map<String, dynamic> order) {
    final status = order['status']?.toString() ?? 'OPEN';
    final isOpen = status == 'OPEN';
    final isLocked = status == 'LOCKED';
    final isActiveOrder = isOpen || isLocked;
    final isCreator = (order['creatorId'] as num?)?.toInt() == _currentUserId;
    final items = (order['items'] as List? ?? [])
        .map((e) => Map<String, dynamic>.from(e as Map))
        .toList();
    final aggregated = (order['aggregatedItems'] as List? ?? [])
        .map((e) => Map<String, dynamic>.from(e as Map))
        .toList();
    final breakdown = (order['breakdown'] as List? ?? [])
        .map((e) => Map<String, dynamic>.from(e as Map))
        .toList();
    final url = order['sourceUrl']?.toString() ?? '';
    final deadline = _parseServerDeadline(order['deadline']);
    final orderId = (order['id'] as num).toInt();

    final (statusText, statusBg, statusFg) = switch (status) {
      'OPEN' => ('Đang gom món', AppColors.successTint, AppColors.success),
      'LOCKED' => ('Đã khóa giỏ (đang đặt)', AppColors.warningTint, AppColors.warning),
      _ => ('Đã chốt đơn', AppColors.n100, AppColors.n600),
    };

    return Container(
      margin: const EdgeInsets.only(bottom: 14),
      padding: const EdgeInsets.all(16),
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
              Expanded(
                child: Text(
                  order['storeName']?.toString() ?? '',
                  style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w800),
                ),
              ),
              IconButton(
                visualDensity: VisualDensity.compact,
                tooltip: 'Chia sẻ đơn nhóm công khai',
                icon: const Icon(Icons.share_outlined, size: 19, color: AppColors.navy900),
                onPressed: () => _shareOrder(order),
              ),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                decoration: BoxDecoration(
                  color: statusBg,
                  borderRadius: BorderRadius.circular(999),
                ),
                child: Text(
                  statusText,
                  style: TextStyle(
                    fontSize: 11,
                    fontWeight: FontWeight.w700,
                    color: statusFg,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 4),
          Row(
            children: [
              Expanded(
                child: Text(
                  'Chủ đơn: ${order['creatorName'] ?? ''}',
                  style: const TextStyle(fontSize: 12, color: AppColors.n500),
                ),
              ),
              if (isActiveOrder && deadline != null)
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                  decoration: BoxDecoration(
                    color: deadline.difference(DateTime.now()).inMinutes < 5
                        ? AppColors.warningTint
                        : AppColors.p50,
                    borderRadius: BorderRadius.circular(999),
                  ),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(
                        Icons.timer_outlined,
                        size: 12,
                        color: deadline.difference(DateTime.now()).inMinutes < 5
                            ? AppColors.warning
                            : AppColors.primary,
                      ),
                      const SizedBox(width: 4),
                      Text(
                        _formatCountdown(deadline),
                        style: TextStyle(
                          fontSize: 11,
                          fontWeight: FontWeight.w700,
                          color: deadline.difference(DateTime.now()).inMinutes < 5
                              ? AppColors.warning
                              : AppColors.primary,
                        ),
                      ),
                    ],
                  ),
                ),
            ],
          ),
          const SizedBox(height: 8),
          InkWell(
            onTap: () => _openGrabApp(url),
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
              decoration: BoxDecoration(
                color: AppColors.successTint,
                borderRadius: BorderRadius.circular(10),
              ),
              child: Row(
                children: [
                  const Icon(Icons.open_in_new_rounded,
                      size: 16, color: AppColors.success),
                  const SizedBox(width: 6),
                  Expanded(
                    child: Text(
                      url.isNotEmpty
                          ? url
                          : 'Mở GrabFood để xem menu & đặt món',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(
                        fontSize: 12,
                        color: AppColors.success,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                  ),
                  const Text(
                    'Mở Grab',
                    style: TextStyle(
                      fontSize: 11,
                      color: AppColors.success,
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                ],
              ),
            ),
          ),
          const Divider(height: 22),
          Text(
            'DANH SÁCH MÓN (${items.length})',
            style: const TextStyle(
              fontSize: 11,
              fontWeight: FontWeight.w700,
              color: AppColors.n500,
            ),
          ),
          const SizedBox(height: 6),
          if (items.isEmpty)
            const Padding(
              padding: EdgeInsets.symmetric(vertical: 8),
              child: Text('Chưa có món nào. Hãy tự thêm món của bạn!',
                  style: TextStyle(fontSize: 12, color: AppColors.n500)),
            ),
          for (final item in items)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 3),
              child: Row(
                children: [
                  Expanded(
                    child: Text(
                      '${item['userName']}: ${item['quantity']}× ${item['itemName']}${(item['note'] ?? '').toString().isNotEmpty ? ' (${item['note']})' : ''}',
                      style: const TextStyle(fontSize: 13),
                    ),
                  ),
                  if (isOpen)
                    Padding(
                      padding: const EdgeInsets.only(right: 6),
                      child: InkWell(
                        borderRadius: BorderRadius.circular(999),
                        onTap: _busy ? null : () => _cloneItem(orderId, item),
                        child: Container(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 8,
                            vertical: 3,
                          ),
                          decoration: BoxDecoration(
                            color: AppColors.p50,
                            borderRadius: BorderRadius.circular(999),
                          ),
                          child: const Text(
                            '+1',
                            style: TextStyle(
                              fontSize: 11,
                              fontWeight: FontWeight.w800,
                              color: AppColors.p500,
                            ),
                          ),
                        ),
                      ),
                    ),
                  Text(
                    money(((item['unitPrice'] as num?) ?? 0) * ((item['quantity'] as num?) ?? 1)),
                    style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 13),
                  ),
                  if (isOpen &&
                      (isCreator ||
                          (item['userId'] as num?)?.toInt() == _currentUserId))
                    IconButton(
                      visualDensity: VisualDensity.compact,
                      padding: EdgeInsets.zero,
                      constraints:
                          const BoxConstraints(minWidth: 28, minHeight: 28),
                      icon: const Icon(Icons.close_rounded,
                          size: 16, color: AppColors.error),
                      onPressed: _busy
                          ? null
                          : () => _removeItem(
                              orderId, (item['id'] as num).toInt()),
                    ),
                ],
              ),
            ),
          if (aggregated.isNotEmpty) ...[
            const Divider(height: 20),
            Row(
              children: [
                const Expanded(
                  child: Text(
                    'GOM MÓN ĐẶT TRÊN GRAB',
                    style: TextStyle(
                      fontSize: 11,
                      fontWeight: FontWeight.w700,
                      color: AppColors.n500,
                    ),
                  ),
                ),
                TextButton(
                  onPressed: () {
                    final summary = aggregated
                        .map((a) => '${a['quantity']}x ${a['label']}')
                        .join('\n');
                    Clipboard.setData(ClipboardData(text: summary));
                    ScaffoldMessenger.of(context).showSnackBar(
                      const SnackBar(content: Text('Đã copy bảng gom món!')),
                    );
                  },
                  child: const Text('Copy món', style: TextStyle(fontSize: 11)),
                ),
              ],
            ),
            for (final agg in aggregated)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 2),
                child: Text(
                  '• ${agg['quantity']}× ${agg['label']}',
                  style: const TextStyle(
                      fontSize: 12.5,
                      fontWeight: FontWeight.w600,
                      color: AppColors.navy900),
                ),
              ),
          ],
          if (breakdown.isNotEmpty) ...[
            const Divider(height: 20),
            const Text(
              'DỰ TÍNH CHIA TIỀN MINH BẠCH',
              style: TextStyle(
                fontSize: 11,
                fontWeight: FontWeight.w700,
                color: AppColors.n500,
              ),
            ),
            const SizedBox(height: 6),
            for (final b in breakdown)
              Padding(
                padding: const EdgeInsets.symmetric(vertical: 2),
                child: Row(
                  children: [
                    Expanded(
                      child: Text(
                        '${b['fullName']} (Món ${money(b['itemsTotal'])} + Ship ${money(b['shippingShare'])} - Giảm ${money(b['discountShare'])})',
                        style: const TextStyle(fontSize: 11.5, color: AppColors.n600),
                      ),
                    ),
                    Text(
                      money(b['finalAmount']),
                      style: const TextStyle(
                        fontSize: 13,
                        fontWeight: FontWeight.w800,
                        color: AppColors.navy900,
                      ),
                    ),
                  ],
                ),
              ),
          ],
          if (isActiveOrder) ...[
            const SizedBox(height: 14),
            if (isOpen)
              Row(
                children: [
                  Expanded(
                    child: OutlinedButton.icon(
                      onPressed: _busy ? null : () => _addItem(orderId),
                      icon: const Icon(Icons.add_rounded, size: 18),
                      label: const Text('Chọn món'),
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: OutlinedButton.icon(
                      onPressed: _busy ? null : () => _scanGrabReceipt(orderId),
                      icon: const Icon(Icons.document_scanner_outlined, size: 17),
                      label: const Text('Quét đơn Grab'),
                    ),
                  ),
                ],
              ),
            if (isCreator) ...[
              const SizedBox(height: 8),
              Row(
                children: [
                  Expanded(
                    child: OutlinedButton.icon(
                      onPressed: _busy ? null : () => _toggleLock(orderId, !isLocked),
                      icon: Icon(isLocked ? Icons.lock_open_rounded : Icons.lock_outline_rounded, size: 17),
                      label: Text(isLocked ? 'Mở khóa' : 'Khóa giỏ'),
                    ),
                  ),
                  const SizedBox(width: 8),
                  Expanded(
                    child: FilledButton(
                      style: FilledButton.styleFrom(backgroundColor: AppColors.p500),
                      onPressed: _busy || items.isEmpty ? null : () => _convertOrder(order),
                      child: const Text('Chốt đơn'),
                    ),
                  ),
                ],
              ),
            ],
          ],
        ],
      ),
    );
  }
}

