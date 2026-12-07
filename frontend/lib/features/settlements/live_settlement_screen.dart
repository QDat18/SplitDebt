// Trách nhiệm file: Xây dựng màn hình live settlement screen và điều phối tương tác người dùng với trạng thái nghiệp vụ.

import 'dart:async';
import '../../core/navigation/route_observer.dart';
import '../../core/theme/pdf_components.dart';
import '../../core/utils/visible_poller.dart';
import '../notifications/notification_screen.dart';
import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import '../../core/network/dio_client.dart';
import '../../core/theme/app_colors.dart';
import '../../data/repositories/auth_repository.dart';
import 'data/settlement_api_service.dart';
import 'models/settlement_models.dart';
import 'presentation/payment_dialog.dart';

class GroupSettlementScreen extends StatefulWidget {
  final int? groupId;
  final bool isActive;
  const GroupSettlementScreen({super.key, this.groupId, this.isActive = true});
  @override
  State<GroupSettlementScreen> createState() => _GroupSettlementScreenState();
}

class _GroupSettlementScreenState extends State<GroupSettlementScreen>
    with WidgetsBindingObserver, RouteAware {
  final _api = SettlementApiService();
  final _currency =
      NumberFormat.currency(locale: 'vi_VN', symbol: '₫', decimalDigits: 0);
  StreamSubscription<RemoteMessage>? _messages;
  List<Map<String, dynamic>> _groups = [];
  int? _userId;
  int? _groupId;
  int? _loadedGroupId;
  bool get _hasData => _debt != null && _loadedGroupId == _groupId;
  DebtSummary? _debt;
  SmartSettlementResult? _smart;
  List<SettlementRecord> _settlements = [];
  bool _loading = true;
  bool _busy = false;
  String? _error;
  int _tab = 0;
  int _version = 0;
  bool _pendingUserReload = false;
  late final VisiblePoller _poller;
  bool _subscribedToRoute = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _poller = VisiblePoller(
      interval: const Duration(seconds: 20),
      onTick: () => _load(silent: true),
    );
    _poller.start();
    _messages = FirebaseMessaging.onMessage.listen((message) {
      if (message.data['groupId']?.toString() == _groupId?.toString()) {
        _load(silent: true);
      }
    });
    _initialize();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (!_subscribedToRoute) {
      final route = ModalRoute.of(context);
      if (route != null) {
        appRouteObserver.subscribe(this, route);
        _subscribedToRoute = true;
      }
    }
  }

  @override
  void didPushNext() {
    _poller.setCovered(true);
  }

  @override
  void didPopNext() {
    _poller.setCovered(false);
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _poller.onLifecycle(state);
    if (state == AppLifecycleState.resumed && !_poller.isCovered) {
      _load(silent: true);
    }
  }

  @override
  void dispose() {
    appRouteObserver.unsubscribe(this);
    _poller.stop();
    WidgetsBinding.instance.removeObserver(this);
    _messages?.cancel();
    super.dispose();
  }

  @override
  void didUpdateWidget(covariant GroupSettlementScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.isActive && !oldWidget.isActive) _initialize();
  }

  Future<void> _initialize() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final userId = await AuthRepository().getCurrentUserId();
      final response = await dioClient.get('/groups');
      final groups = (response.data['data'] as List)
          .map((e) => Map<String, dynamic>.from(e as Map))
          .toList();
      if (!mounted) return;
      _userId = userId;
      _groups = groups;
      final preferred = _groupId ?? widget.groupId;
      _groupId = groups.any((g) => g['id'] == preferred)
          ? preferred
          : (groups.isEmpty ? null : (groups.first['id'] as num).toInt());
      if (_groupId != null) {
        await _load(userInitiated: true);
      } else {
        setState(() => _loading = false);
      }
    } catch (error) {
      if (mounted) {
        if (_hasData) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(
              content: Text('Không tải lại được. Kiểm tra kết nối và thử lại.'),
            ),
          );
        }
        setState(() {
          if (!_hasData) _error = '$error';
          _loading = false;
        });
      }
    }
  }

  Future<void> _load({bool silent = false, bool userInitiated = false}) async {
    final group = _groupId;
    final user = _userId;
    if (group == null || user == null || !mounted) return;
    if (userInitiated) {
      _pendingUserReload = true;
    }
    final version = ++_version;
    if (!silent) {
      setState(() {
        _loading = true;
        _error = null;
      });
    }
    try {
      final results = await Future.wait<Object>([
        _api.getDebtSummary(group),
        _api.getSmartSettlement(group),
        _api.getSettlements(group),
      ]);
      if (!mounted || version != _version) return;
      _pendingUserReload = false;
      setState(() {
        _debt = results[0] as DebtSummary;
        _smart = results[1] as SmartSettlementResult;
        _settlements = results[2] as List<SettlementRecord>;
        _loadedGroupId = group;
        _error = null;
        _loading = false;
      });
    } catch (error) {
      if (!mounted || version != _version) return;
      final shouldNotify = (userInitiated || _pendingUserReload) && _hasData;
      _pendingUserReload = false;
      if (shouldNotify) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text('Không tải lại được. Kiểm tra kết nối và thử lại.'),
          ),
        );
      }
      if (silent) {
        debugPrint('GroupSettlementScreen silent load error: $error');
        final hasData = _hasData;
        setState(() {
          if (!hasData) {
            _error = '$error';
          }
          _loading = false;
        });
      } else {
        setState(() {
          if (!_hasData) {
            _error = '$error';
          }
          _loading = false;
        });
      }
    }
  }

  Future<void> _openPayment(SettlementRecord record) async {
    await Navigator.push<void>(
        context,
        MaterialPageRoute(
            builder: (_) => PaymentDialog(
                groupId: record.groupId,
                currentUserId: _userId!,
                settlement: record,
                onUpdated: () {})));
    await _load(silent: true);
  }

  Future<void> _remindInChat(SettlementRecord record) async {
    if (_busy) return;
    final tone = await showModalBottomSheet<String>(
      context: context,
      backgroundColor: AppColors.n0,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (ctx) => SafeArea(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 20),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Text(
                'Chọn giọng điệu nhắc nợ qua SplitDebt Bot',
                style: TextStyle(fontSize: 16, fontWeight: FontWeight.w800),
              ),
              const SizedBox(height: 4),
              Text(
                'Hệ thống đứng tên gửi nhắc nhẹ ${record.debtorName} (${money(record.amount)}) vào Chat nhóm & thông báo đẩy.',
                style: const TextStyle(fontSize: 12, color: AppColors.n500),
              ),
              const SizedBox(height: 12),
              _toneOptionCard(
                ctx,
                tone: 'POLITE',
                icon: Icons.sentiment_satisfied_alt_rounded,
                color: AppColors.p500,
                title: 'Lịch sự & nhẹ nhàng',
                subtitle: 'Nhắc khéo kèm hướng dẫn mở VietQR',
              ),
              const SizedBox(height: 8),
              _toneOptionCard(
                ctx,
                tone: 'FUNNY',
                icon: Icons.celebration_rounded,
                color: AppColors.success,
                title: 'Hài hước (kiểu bạn thân)',
                subtitle: 'Vũ trụ gửi tín hiệu chốt đơn vui vẻ',
              ),
              const SizedBox(height: 8),
              _toneOptionCard(
                ctx,
                tone: 'URGENT',
                icon: Icons.flash_on_rounded,
                color: AppColors.warning,
                title: 'Chốt sổ gấp',
                subtitle: 'Nhắc hoàn tất nhanh trong 10 giây',
              ),
            ],
          ),
        ),
      ),
    );
    if (tone == null || !mounted) return;

    setState(() => _busy = true);
    try {
      await dioClient.post(
        '/groups/${record.groupId}/settlements/${record.id}/nudge',
        data: {'tone': tone},
      );
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
            content: Text('SplitDebt Bot đã gửi lời nhắc vào Chat nhóm!'),
          ),
        );
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không gửi được nhắc nhở: $e')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Widget _toneOptionCard(
    BuildContext ctx, {
    required String tone,
    required IconData icon,
    required Color color,
    required String title,
    required String subtitle,
  }) {
    return InkWell(
      borderRadius: BorderRadius.circular(12),
      onTap: () => Navigator.pop(ctx, tone),
      child: Container(
        padding: const EdgeInsets.all(12),
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(12),
          border: Border.all(color: AppColors.n200),
          color: AppColors.n50,
        ),
        child: Row(
          children: [
            CircleAvatar(
              radius: 18,
              backgroundColor: color.withValues(alpha: 0.14),
              child: Icon(icon, color: color, size: 18),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    title,
                    style: const TextStyle(
                      fontSize: 14,
                      fontWeight: FontWeight.w700,
                      color: AppColors.navy900,
                    ),
                  ),
                  Text(
                    subtitle,
                    style: const TextStyle(fontSize: 12, color: AppColors.n500),
                  ),
                ],
              ),
            ),
            const Icon(Icons.chevron_right_rounded, color: AppColors.n400),
          ],
        ),
      ),
    );
  }

  Future<void> _create(DebtEdge edge) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      final record =
          await _api.createSettlement(groupId: _groupId!, suggestion: edge);
      if (mounted && record.debtorId == _userId) {
        await _openPayment(record);
      } else {
        await _load(userInitiated: true);
        if (mounted)
          ScaffoldMessenger.of(context).showSnackBar(const SnackBar(
              content: Text(
                  'Đã tạo yêu cầu. Người trả cần mở tài khoản của họ và báo đã thanh toán.')));
      }
    } catch (error) {
      if (mounted)
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text('$error')));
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
        title: const Text('Công nợ & Tất toán'),
        actions: [
          const NotificationBell(),
          IconButton(
            onPressed: _loading ? null : _initialize,
            icon: const Icon(Icons.refresh),
            tooltip: 'Tải lại',
          ),
        ],
      ),
      body: (_loading && !_hasData)
          ? const Center(child: CircularProgressIndicator())
          : (_error != null && !_hasData)
              ? Center(
                  child: TextButton(
                    onPressed: _initialize,
                    child: const Text('Không tải được công nợ. Thử lại'),
                  ),
                )
              : _groups.isEmpty
                  ? const Center(child: Text('Bạn chưa tham gia nhóm nào.'))
                  : RefreshIndicator(
                      onRefresh: () => _load(silent: true, userInitiated: true),
                      child: ListView(
                        padding: const EdgeInsets.all(16),
                        children: [
                          if (widget.groupId == null) ...[
                            DropdownButtonFormField<int>(
                              value: _groupId,
                              decoration: InputDecoration(
                                labelText: 'Chọn nhóm',
                                filled: true,
                                fillColor: AppColors.n0,
                                border: OutlineInputBorder(
                                  borderRadius: BorderRadius.circular(14),
                                  borderSide: const BorderSide(color: AppColors.n200),
                                ),
                              ),
                              items: _groups
                                  .map((g) => DropdownMenuItem(
                                        value: (g['id'] as num).toInt(),
                                        child: Text(g['name']?.toString() ?? ''),
                                      ))
                                  .toList(),
                              onChanged: (v) {
                                setState(() {
                                  _groupId = v;
                                  _debt = _smart = null;
                                  _settlements = [];
                                });
                                _load();
                              },
                            ),
                            const SizedBox(height: 14),
                          ],
                          _buildHeroSummaryCard(),
                          const SizedBox(height: 14),
                          _buildSegmentedTabs(),
                          const SizedBox(height: 16),
                          if (_tab == 0)
                            ..._buildActionableTab()
                          else
                            ..._buildOverviewHistoryTab(),
                          const SizedBox(height: 24),
                        ],
                      ),
                    ),
    );
  }

  Widget _buildHeroSummaryCard() {
    final toPay = _debt?.totalToPay ?? 0;
    final toReceive = _debt?.totalToReceive ?? 0;
    final net = toReceive - toPay;
    final String headline;
    final Color accent;
    if (net.abs() < 1) {
      headline = 'Bạn đã hết nợ trong nhóm';
      accent = const Color(0xFF4ADE80);
    } else if (net > 0) {
      headline = '+${money(net)}';
      accent = const Color(0xFF4ADE80);
    } else {
      headline = '-${money(net.abs())}';
      accent = const Color(0xFFFF8A80);
    }

    return Container(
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
            'SỐ DƯ RÒNG CỦA BẠN',
            style: TextStyle(
              color: AppColors.n300,
              fontSize: 11,
              fontWeight: FontWeight.w700,
              letterSpacing: 0.7,
            ),
          ),
          const SizedBox(height: 6),
          Text(
            headline,
            style: TextStyle(
              color: accent,
              fontSize: net.abs() < 1 ? 20 : 28,
              fontWeight: FontWeight.w800,
            ),
          ),
          const SizedBox(height: 14),
          Row(
            children: [
              Expanded(
                child: _miniMetric('Bạn cần trả', money(toPay), const Color(0xFFFF8A80)),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: _miniMetric('Bạn sẽ nhận', money(toReceive), const Color(0xFF4ADE80)),
              ),
            ],
          ),
        ],
      ),
    );
  }

  Widget _miniMetric(String label, String value, Color color) => Container(
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
        decoration: BoxDecoration(
          color: Colors.white.withValues(alpha: 0.08),
          borderRadius: BorderRadius.circular(12),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(label, style: const TextStyle(color: AppColors.n300, fontSize: 11)),
            const SizedBox(height: 4),
            Text(
              value,
              style: TextStyle(color: color, fontSize: 15, fontWeight: FontWeight.w800),
            ),
          ],
        ),
      );

  Widget _buildSegmentedTabs() {
    final pendingCount = _settlements
        .where((s) =>
            (s.status == 'PENDING' && s.debtorId == _userId) ||
            (s.status == 'PAID' && s.creditorId == _userId))
        .length;

    return Container(
      padding: const EdgeInsets.all(4),
      decoration: BoxDecoration(
        color: AppColors.n200,
        borderRadius: BorderRadius.circular(14),
      ),
      child: Row(
        children: [
          Expanded(
            child: _tabButton(
              0,
              pendingCount > 0 ? 'Cần xử lý ($pendingCount)' : 'Cần xử lý',
            ),
          ),
          Expanded(child: _tabButton(1, 'Tối ưu & Lịch sử')),
        ],
      ),
    );
  }

  Widget _tabButton(int index, String label) {
    final active = _tab == index;
    return GestureDetector(
      onTap: () => setState(() => _tab = index),
      child: AnimatedContainer(
        duration: const Duration(milliseconds: 180),
        padding: const EdgeInsets.symmetric(vertical: 10),
        decoration: BoxDecoration(
          color: active ? AppColors.n0 : Colors.transparent,
          borderRadius: BorderRadius.circular(10),
        ),
        child: Text(
          label,
          textAlign: TextAlign.center,
          style: TextStyle(
            fontSize: 13,
            fontWeight: FontWeight.w700,
            color: active ? AppColors.navy900 : AppColors.n600,
          ),
        ),
      ),
    );
  }

  List<Widget> _buildActionableTab() {
    final activeRecords = _settlements
        .where((s) => s.status == 'PENDING' || s.status == 'PAID')
        .toList();
    final openSuggestions = (_smart?.suggestions ?? [])
        .where((e) => !activeRecords.any(
            (s) => s.debtorId == e.debtorId && s.creditorId == e.creditorId))
        .toList();
    final mySuggestions = openSuggestions
        .where((e) => e.debtorId == _userId || e.creditorId == _userId)
        .toList();

    return [
      if (activeRecords.isNotEmpty) ...[
        const Text(
          'GIAO DỊCH ĐANG CHỜ',
          style: TextStyle(
            color: AppColors.n500,
            fontSize: 12,
            fontWeight: FontWeight.w700,
            letterSpacing: 0.6,
          ),
        ),
        const SizedBox(height: 8),
        for (final r in activeRecords) _recordCard(r),
        const SizedBox(height: 16),
      ],
      const Text(
        'ĐỀ XUẤT THANH TOÁN CHO BẠN',
        style: TextStyle(
          color: AppColors.n500,
          fontSize: 12,
          fontWeight: FontWeight.w700,
          letterSpacing: 0.6,
        ),
      ),
      const SizedBox(height: 8),
      if (mySuggestions.isEmpty && activeRecords.isEmpty)
        Container(
          padding: const EdgeInsets.all(20),
          decoration: BoxDecoration(
            color: AppColors.n0,
            borderRadius: BorderRadius.circular(16),
            border: Border.all(color: AppColors.n200),
          ),
          child: const Column(
            children: [
              Icon(Icons.check_circle_outline_rounded,
                  size: 36, color: AppColors.success),
              SizedBox(height: 8),
              Text(
                'Tuyệt vời! Bạn không có khoản nợ nào cần xử lý.',
                textAlign: TextAlign.center,
                style: TextStyle(fontWeight: FontWeight.w600, color: AppColors.n700),
              ),
            ],
          ),
        ),
      for (final e in mySuggestions) _suggestionCard(e),
    ];
  }

  List<Widget> _buildOverviewHistoryTab() {
    final completedRecords =
        _settlements.where((s) => s.status == 'CONFIRMED').toList();
    final activeRecords = _settlements
        .where((s) => s.status == 'PENDING' || s.status == 'PAID')
        .toList();
    final otherSuggestions = (_smart?.suggestions ?? [])
        .where((e) => !activeRecords.any(
            (s) => s.debtorId == e.debtorId && s.creditorId == e.creditorId))
        .toList();

    return [
      Row(
        children: [
          Expanded(
            child: _countBox(
              'Trước tối ưu',
              _smart?.beforeTransactionCount ?? 0,
              false,
            ),
          ),
          const Padding(
            padding: EdgeInsets.symmetric(horizontal: 10),
            child: Icon(Icons.arrow_forward_rounded, color: AppColors.p500),
          ),
          Expanded(
            child: _countBox(
              'Sau tối ưu',
              _smart?.afterTransactionCount ?? 0,
              true,
            ),
          ),
        ],
      ),
      const SizedBox(height: 20),
      const Text(
        'CHI TIẾT CÔNG NỢ CỦA BẠN',
        style: TextStyle(
          color: AppColors.n500,
          fontSize: 12,
          fontWeight: FontWeight.w700,
          letterSpacing: 0.6,
        ),
      ),
      const SizedBox(height: 8),
      if ((_debt?.youOwe ?? []).isEmpty && (_debt?.owedToYou ?? []).isEmpty)
        const Padding(
          padding: EdgeInsets.symmetric(vertical: 12),
          child: Text('Không có công nợ cá nhân trong nhóm.',
              style: TextStyle(color: AppColors.n500)),
        ),
      for (final e in _debt?.youOwe ?? <DebtEdge>[])
        _debtCard(e.creditorName, 'Bạn cần trả ${e.creditorName}', -e.amount),
      for (final e in _debt?.owedToYou ?? <DebtEdge>[])
        _debtCard(e.debtorName, '${e.debtorName} cần trả bạn', e.amount),
      if (otherSuggestions.isNotEmpty) ...[
        const SizedBox(height: 20),
        const Text(
          'TẤT CẢ ĐỀ XUẤT XÉN NỢ NHÓM',
          style: TextStyle(
            color: AppColors.n500,
            fontSize: 12,
            fontWeight: FontWeight.w700,
            letterSpacing: 0.6,
          ),
        ),
        const SizedBox(height: 8),
        for (final e in otherSuggestions) _suggestionCard(e),
      ],
      if (completedRecords.isNotEmpty) ...[
        const SizedBox(height: 20),
        const Text(
          'LỊCH SỬ ĐÃ TẤT TOÁN',
          style: TextStyle(
            color: AppColors.n500,
            fontSize: 12,
            fontWeight: FontWeight.w700,
            letterSpacing: 0.6,
          ),
        ),
        const SizedBox(height: 8),
        for (final r in completedRecords) _recordCard(r),
      ],
    ];
  }

  Widget _suggestionCard(DebtEdge e) {
    final isDebtor = _userId == e.debtorId;
    final isCreditor = _userId == e.creditorId;
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: AppColors.n0,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: AppColors.n200),
      ),
      child: Column(
        children: [
          Row(
            children: [
              PersonBadge(e.debtorName, color: AppColors.error),
              const Padding(
                padding: EdgeInsets.symmetric(horizontal: 8),
                child: Icon(Icons.arrow_forward_rounded,
                    size: 18, color: AppColors.p500),
              ),
              PersonBadge(e.creditorName, color: AppColors.success),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  '${e.debtorName} → ${e.creditorName}',
                  style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 13),
                  overflow: TextOverflow.ellipsis,
                ),
              ),
              Text(
                money(e.amount),
                style: const TextStyle(
                  color: AppColors.navy900,
                  fontWeight: FontWeight.w800,
                  fontSize: 15,
                ),
              ),
            ],
          ),
          if (isDebtor || isCreditor) ...[
            const SizedBox(height: 12),
            SizedBox(
              width: double.infinity,
              child: FilledButton.icon(
                style: FilledButton.styleFrom(
                  backgroundColor: isDebtor ? AppColors.p500 : AppColors.navy900,
                  padding: const EdgeInsets.symmetric(vertical: 11),
                ),
                onPressed: _busy ? null : () => _create(e),
                icon: Icon(
                  isDebtor ? Icons.qr_code_2_rounded : Icons.notifications_active_outlined,
                  size: 18,
                ),
                label: Text(isDebtor ? 'Trả ngay (VietQR / Chuyển khoản)' : 'Gửi nhắc thanh toán'),
              ),
            ),
          ],
        ],
      ),
    );
  }

  Widget _countBox(String title, int count, bool after) => Container(
        padding: const EdgeInsets.all(14),
        decoration: BoxDecoration(
          color: after ? AppColors.successTint : AppColors.n0,
          borderRadius: BorderRadius.circular(14),
          border: Border.all(color: after ? AppColors.success.withValues(alpha: 0.3) : AppColors.n200),
        ),
        child: Column(
          children: [
            Text(title,
                style: TextStyle(
                    fontSize: 11,
                    color: after ? AppColors.success : AppColors.n500,
                    fontWeight: FontWeight.w600)),
            const SizedBox(height: 6),
            Text('$count giao dịch',
                style: TextStyle(
                    fontWeight: FontWeight.w800,
                    fontSize: 15,
                    color: after ? AppColors.success : AppColors.navy900)),
          ],
        ),
      );

  Widget _debtCard(String name, String subtitle, double amount) => Container(
        margin: const EdgeInsets.only(bottom: 8),
        decoration: BoxDecoration(
          color: AppColors.n0,
          borderRadius: BorderRadius.circular(14),
          border: Border.all(color: AppColors.n200),
        ),
        child: ListTile(
          leading: PersonBadge(name, color: amount < 0 ? AppColors.error : AppColors.success),
          title: Text(name,
              style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w700)),
          subtitle: Text(subtitle, style: const TextStyle(fontSize: 12, color: AppColors.n500)),
          trailing: Text(
            '${amount > 0 ? '+' : ''}${money(amount)}',
            style: TextStyle(
              color: amount < 0 ? AppColors.error : AppColors.success,
              fontSize: 14,
              fontWeight: FontWeight.w800,
            ),
          ),
        ),
      );

  Widget _recordCard(SettlementRecord record) {
    final canPay = record.status == 'PENDING' && record.debtorId == _userId;
    final canConfirm = record.status == 'PAID' && record.creditorId == _userId;
    final label = switch (record.status) {
      'PENDING' => 'Chờ người trả chuyển tiền',
      'PAID' => 'Chờ người nhận xác nhận',
      'CONFIRMED' => 'Đã tất toán xong',
      _ => record.status,
    };
    final color = record.status == 'CONFIRMED'
        ? AppColors.success
        : record.status == 'PAID'
            ? AppColors.warning
            : AppColors.p500;
    return Container(
      margin: const EdgeInsets.only(bottom: 10),
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: AppColors.n0,
        borderRadius: BorderRadius.circular(18),
        border: Border.all(
          color: record.status == 'PAID' ? AppColors.warning : AppColors.n200,
        ),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              PersonBadge(record.debtorName, color: AppColors.p500),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  '${record.debtorName}${record.debtorId == _userId ? ' (Bạn)' : ''} → ${record.creditorName}${record.creditorId == _userId ? ' (Bạn)' : ''}',
                  style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 14),
                ),
              ),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
                decoration: BoxDecoration(
                  color: color.withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(999),
                ),
                child: Text(
                  label,
                  style: TextStyle(color: color, fontSize: 11, fontWeight: FontWeight.w700),
                ),
              ),
            ],
          ),
          const SizedBox(height: 10),
          Text(
            _currency.format(record.amount),
            style: const TextStyle(
              fontSize: 22,
              fontWeight: FontWeight.w800,
              color: AppColors.navy900,
            ),
          ),
          if (canPay || canConfirm) ...[
            const SizedBox(height: 12),
            SizedBox(
              width: double.infinity,
              child: FilledButton.icon(
                style: FilledButton.styleFrom(
                  backgroundColor: canPay ? AppColors.p500 : AppColors.success,
                  padding: const EdgeInsets.symmetric(vertical: 12),
                ),
                onPressed: _busy ? null : () => _openPayment(record),
                icon: Icon(
                  canPay ? Icons.qr_code_2_rounded : Icons.verified_outlined,
                ),
                label: Text(canPay ? 'Thanh toán / Hiện VietQR' : 'Xác nhận đã nhận tiền'),
              ),
            ),
          ] else if (record.status == 'PENDING' && record.creditorId == _userId) ...[
            const SizedBox(height: 12),
            SizedBox(
              width: double.infinity,
              child: OutlinedButton.icon(
                onPressed: _busy ? null : () => _remindInChat(record),
                icon: const Icon(Icons.chat_bubble_outline_rounded, size: 17),
                label: const Text('Nhắc trong Chat nhóm'),
              ),
            ),
          ],
        ],
      ),
    );
  }
}
