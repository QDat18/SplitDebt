// Trách nhiệm file: Xây dựng màn hình dashboard screen và điều phối tương tác người dùng theo chuẩn Apple HIG.

import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../../core/localization/app_strings.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_dimensions.dart';
import '../../core/widgets/fintech_components.dart';
import '../../core/widgets/motion_kit.dart';
import '../../core/widgets/premium_shell.dart';
import '../../core/network/dio_client.dart';
import '../../data/repositories/auth_repository.dart';
import '../groups/models/group_model.dart';
import '../groups/providers/group_provider.dart';
import '../groups/screens/group_detail_screen.dart';
import '../groups/widgets/error_state.dart';
import '../notifications/notification_prompt_policy.dart';
import '../notifications/push_notification_service.dart';

/// ----------------------------------------------------------------------------
/// MÀN HÌNH DASHBOARD TRANG CHỦ (MAIN DASHBOARD SCREEN - MIDNIGHT NAVY FINTECH)
/// Hiển thị tổng quan nợ ròng, nhóm chi tiêu & dữ liệu thực từ CSDL
/// ----------------------------------------------------------------------------
class DashboardScreen extends ConsumerStatefulWidget {
  final VoidCallback onNavigateToCreateExpense;
  final VoidCallback onNavigateToSettlement;
  final VoidCallback? onNavigateToGroups;

  const DashboardScreen({
    super.key,
    required this.onNavigateToCreateExpense,
    required this.onNavigateToSettlement,
    this.onNavigateToGroups,
  });

  @override
  ConsumerState<DashboardScreen> createState() => _DashboardScreenState();
}

class _DashboardScreenState extends ConsumerState<DashboardScreen>
    with SingleTickerProviderStateMixin, AutomaticKeepAliveClientMixin {
  @override
  bool get wantKeepAlive => true;

  late AnimationController _animController;
  late Animation<double> _fadeAnim;

  String _userName = 'Bạn';
  final int _unreadNotificationCount = 0;
  final currencyFormatter =
      NumberFormat.currency(locale: 'vi_VN', symbol: '₫', decimalDigits: 0);

  @override
  void initState() {
    super.initState();
    _animController = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 550),
    );

    _fadeAnim = CurvedAnimation(parent: _animController, curve: Curves.easeOut);
    _animController.forward();
    _loadUserProfile();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _maybePromptNotifications();
    });
  }

  Future<void> _maybePromptNotifications() async {
    try {
      if (!await FirebaseMessaging.instance.isSupported()) return;
      final status = await PushNotificationService.instance.currentStatus();
      if (status == AuthorizationStatus.authorized) return;

      final prefs = await SharedPreferences.getInstance();
      final count = prefs.getInt('notif_prompt_count') ?? 0;
      final lastMs = prefs.getInt('notif_prompt_last');
      final last = lastMs != null
          ? DateTime.fromMillisecondsSinceEpoch(lastMs)
          : null;
      final now = DateTime.now();

      if (!shouldPromptNotifications(count: count, last: last, now: now)) {
        return;
      }
      if (!mounted) return;

      await prefs.setInt('notif_prompt_count', count + 1);
      await prefs.setInt('notif_prompt_last', now.millisecondsSinceEpoch);

      final granted = await PushNotificationService.instance
          .requestPermissionWithRationale(context);
      if (granted) {
        final userId = await AuthRepository().getCurrentUserId();
        await PushNotificationService.instance.subscribeToUser(userId);
      }
    } catch (_) {}
  }

  Future<void> _loadUserProfile() async {
    try {
      final res = await dioClient.get('/users/me');
      if (res.data is Map) {
        final Map data = (res.data['data'] is Map)
            ? res.data['data'] as Map
            : res.data as Map;
        final name = data['fullName']?.toString() ??
            data['name']?.toString();
        if (name != null && name.isNotEmpty && mounted) {
          setState(() {
            _userName = name;
          });
        }
      }
    } catch (_) {}
  }

  @override
  void dispose() {
    _animController.dispose();
    super.dispose();
  }

  String _greetingByHour(BuildContext context) {
    final hour = DateTime.now().hour;
    if (hour < 12) return context.tr('Chào buổi sáng', 'Good morning');
    if (hour < 18) return context.tr('Chào buổi chiều', 'Good afternoon');
    return context.tr('Chào buổi tối', 'Good evening');
  }

  Future<void> _refreshDashboard() async {
    await Future.wait([
      ref.read(userGroupsProvider.notifier).fetchGroups(),
      _loadUserProfile(),
    ]);
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    final groupsAsync = ref.watch(userGroupsProvider);

    return Scaffold(
      backgroundColor: Colors.transparent,
      body: PremiumBackground(
        child: FadeTransition(
          opacity: _fadeAnim,
          child: RefreshIndicator(
            color: Theme.of(context).colorScheme.primary,
            onRefresh: _refreshDashboard,
            child: groupsAsync.when(
              loading: () => _buildLoadingSkeleton(),
              error: (error, _) => ListView(
                physics: const AlwaysScrollableScrollPhysics(),
                padding: const EdgeInsets.fromLTRB(16, 80, 16, 96),
                children: [
                  AppErrorState(
                    title: context.tr(
                      'Không tải được dữ liệu',
                      'Could not load data',
                    ),
                    message: error.toString().replaceFirst('Exception: ', ''),
                    onRetry: _refreshDashboard,
                  ),
                ],
              ),
              data: (groups) => _buildFintechContent(groups),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildLoadingSkeleton() {
    final safeTop = MediaQuery.paddingOf(context).top;
    return ListView(
      physics: const AlwaysScrollableScrollPhysics(),
      padding: EdgeInsets.fromLTRB(16, safeTop + 16, 16, 96),
      children: const [
        ShimmerBox(width: double.infinity, height: 180, radius: 20),
        SizedBox(height: 16),
        Row(
          children: [
            Expanded(
              child: ShimmerBox(width: double.infinity, height: 48, radius: 12),
            ),
            SizedBox(width: 10),
            Expanded(
              child: ShimmerBox(width: double.infinity, height: 48, radius: 12),
            ),
          ],
        ),
        SizedBox(height: 24),
        ShimmerBox(width: double.infinity, height: 190, radius: 16),
      ],
    );
  }

  Widget _buildFintechContent(List<GroupModel> groups) {
    final scheme = Theme.of(context).colorScheme;
    final receivable = groups
        .where((g) => (g.userBalance ?? 0) > 0)
        .fold<double>(0, (sum, g) => sum + (g.userBalance ?? 0));
    final payable = groups
        .where((g) => (g.userBalance ?? 0) < 0)
        .fold<double>(0, (sum, g) => sum + (g.userBalance ?? 0).abs());
    final net = receivable - payable;
    final displayName = _userName.isEmpty
        ? context.tr('bạn', 'there')
        : _userName.split(RegExp(r'\s+')).last;
    final visibleGroups = groups.take(4).toList();

    final statusText = net > 0
        ? context.tr('Đang được nhận', 'You are owed')
        : net < 0
            ? context.tr('Cần thanh toán', 'You owe')
            : context.tr('Đã cân bằng', 'All settled');
    final statusColor = net > 0
        ? AppColors.successOnDark
        : net < 0
            ? AppColors.errorOnDark
            : Colors.white.withValues(alpha: 0.78);

    return ListView(
      physics: const BouncingScrollPhysics(
        parent: AlwaysScrollableScrollPhysics(),
      ),
      padding: const EdgeInsets.only(bottom: 96),
      children: [
        NavyHeroHeader(
          headerContent: Column(
            crossAxisAlignment: CrossAxisAlignment.center,
            children: [
              Row(
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          _greetingByHour(context),
                          style: TextStyle(
                            color: Colors.white.withValues(alpha: 0.7),
                            fontSize: 13,
                          ),
                        ),
                        Text(
                          context.tr(
                            'Xin chào, $displayName',
                            'Welcome, $displayName',
                          ),
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            color: Colors.white,
                            fontSize: 20,
                            fontWeight: FontWeight.w700,
                            letterSpacing: -0.4,
                          ),
                        ),
                      ],
                    ),
                  ),
                  IconButton(
                    tooltip: context.tr('Thông báo', 'Notifications'),
                    onPressed: () {
                      HapticFeedback.lightImpact();
                      _showNotificationSheet(context);
                    },
                    icon: Stack(
                      clipBehavior: Clip.none,
                      children: [
                        const Icon(
                          Icons.notifications_none_rounded,
                          color: Colors.white,
                          size: 24,
                        ),
                        if (_unreadNotificationCount > 0)
                          Positioned(
                            right: -1,
                            top: -1,
                            child: Container(
                              width: 8,
                              height: 8,
                              decoration: const BoxDecoration(
                                color: AppColors.error,
                                shape: BoxShape.circle,
                              ),
                            ),
                          ),
                      ],
                    ),
                  ),
                ],
              ),
              const SizedBox(height: AppDimensions.s16),
              AnimatedMoneyText(
                amount: net,
                showSign: true,
                style: const TextStyle(
                  color: Colors.white,
                  fontSize: 34,
                  fontWeight: FontWeight.w700,
                  letterSpacing: -0.9,
                ),
              ),
              const SizedBox(height: 4),
              Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Text(
                    context.tr('Tổng số dư công nợ', 'Net balance'),
                    style: TextStyle(
                      color: Colors.white.withValues(alpha: 0.68),
                      fontSize: 12.5,
                    ),
                  ),
                  const SizedBox(width: 8),
                  Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 8,
                      vertical: 3,
                    ),
                    decoration: BoxDecoration(
                      color: statusColor.withValues(alpha: 0.16),
                      borderRadius: BorderRadius.circular(20),
                    ),
                    child: Text(
                      statusText,
                      style: TextStyle(
                        color: statusColor,
                        fontSize: 11.5,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                  ),
                ],
              ),
            ],
          ),
          floatingCard: Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(
                maxWidth: AppDimensions.maxContentWidth,
              ),
              child: PremiumSurface(
                elevated: true,
                padding: const EdgeInsets.all(AppDimensions.s16),
                child: Column(
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: _floatingMetric(
                            label: context.tr('Được nhận', 'To receive'),
                            amount: receivable,
                            color: AppColors.successFor(context),
                            icon: CupertinoIcons.arrow_down_left,
                          ),
                        ),
                        Container(
                          width: 0.8,
                          height: 36,
                          color: AppColors.hairlineFor(context),
                        ),
                        const SizedBox(width: AppDimensions.s16),
                        Expanded(
                          child: _floatingMetric(
                            label: context.tr('Cần trả', 'To pay'),
                            amount: payable,
                            color: AppColors.errorFor(context),
                            icon: CupertinoIcons.arrow_up_right,
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: AppDimensions.s16),
                    Row(
                      children: [
                        Expanded(
                          child: FilledButton.icon(
                            onPressed: widget.onNavigateToCreateExpense,
                            icon: const Icon(Icons.add_rounded, size: 18),
                            label: Text(
                              context.tr('Thêm chi', 'Add expense'),
                            ),
                          ),
                        ),
                        const SizedBox(width: AppDimensions.s12),
                        Expanded(
                          child: NavyActionButton(
                            icon: CupertinoIcons.arrow_2_squarepath,
                            label: context.tr('Thanh toán', 'Settle up'),
                            onPressed: widget.onNavigateToSettlement,
                          ),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
        const SizedBox(height: AppDimensions.s20),
        Align(
          alignment: Alignment.topCenter,
          child: ConstrainedBox(
            constraints: const BoxConstraints(
              maxWidth: AppDimensions.maxContentWidth,
            ),
            child: Padding(
              padding: const EdgeInsets.symmetric(
                horizontal: AppDimensions.s16,
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  SectionLabel(
                    title: context.tr('Nhóm hoạt động', 'Active groups'),
                    actionLabel: groups.isNotEmpty
                        ? context.tr('Xem tất cả', 'See all')
                        : null,
                    onAction: widget.onNavigateToGroups,
                  ),
                  const SizedBox(height: AppDimensions.s8),
                  if (visibleGroups.isEmpty)
                    AppEmptyState(
                      icon: CupertinoIcons.person_2,
                      title: context.tr(
                        'Chưa có nhóm chi tiêu',
                        'No expense groups yet',
                      ),
                      message: context.tr(
                        'Tạo nhóm mới ở mục Nhóm để bắt đầu ghi nhận và chia sẻ chi phí.',
                        'Create a group in the Groups tab to start splitting expenses.',
                      ),
                      actionLabel: widget.onNavigateToGroups != null
                          ? context.tr('Đi tới Nhóm', 'Go to Groups')
                          : null,
                      onAction: widget.onNavigateToGroups,
                    )
                  else
                    PremiumSurface(
                      padding: EdgeInsets.zero,
                      child: Column(
                        children: [
                          for (int i = 0; i < visibleGroups.length; i++) ...[
                            _fintechGroupRow(visibleGroups[i], scheme),
                            if (i < visibleGroups.length - 1)
                              const Divider(height: 1, indent: 64),
                          ],
                        ],
                      ),
                    ),
                ],
              ),
            ),
          ),
        ),
      ],
    );
  }

  Widget _floatingMetric({
    required String label,
    required double amount,
    required Color color,
    required IconData icon,
  }) {
    final scheme = Theme.of(context).colorScheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Icon(icon, size: 13, color: color),
            const SizedBox(width: 4),
            Flexible(
              child: Text(
                label,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  color: scheme.onSurfaceVariant,
                  fontSize: 12.5,
                  fontWeight: FontWeight.w500,
                ),
              ),
            ),
          ],
        ),
        const SizedBox(height: 4),
        AnimatedMoneyText(
          amount: amount,
          style: TextStyle(
            color: scheme.onSurface,
            fontSize: 16.5,
            fontWeight: FontWeight.w700,
          ),
        ),
      ],
    );
  }

  Widget _fintechGroupRow(GroupModel group, ColorScheme scheme) {
    final balance = group.userBalance ?? 0;
    final isPositive = balance > 0;
    final isNegative = balance < 0;
    final amountColor = isPositive
        ? AppColors.successFor(context)
        : isNegative
            ? AppColors.errorFor(context)
            : scheme.onSurfaceVariant;
    final amountText = isPositive
        ? '+${currencyFormatter.format(balance)}'
        : isNegative
            ? '-${currencyFormatter.format(balance.abs())}'
            : context.tr('Cân bằng', 'Settled');

    return InkWell(
      onTap: () => Navigator.of(
        context,
      ).push(fintechRoute(GroupDetailScreen(group: group))),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
        child: Row(
          children: [
            GroupAvatar(name: group.name, size: 40, radius: 11),
            const SizedBox(width: AppDimensions.s12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    group.name,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      fontWeight: FontWeight.w600,
                      fontSize: 15,
                      color: scheme.onSurface,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Text(
                    context.tr(
                      '${group.memberCount} thành viên',
                      '${group.memberCount} members',
                    ),
                    style: TextStyle(
                      fontSize: 12.5,
                      color: scheme.onSurfaceVariant,
                    ),
                  ),
                ],
              ),
            ),
            Text(
              amountText,
              style: TextStyle(
                color: amountColor,
                fontSize: 14,
                fontWeight: FontWeight.w700,
              ),
            ),
            const SizedBox(width: 4),
            Icon(
              CupertinoIcons.chevron_right,
              size: 15,
              color: scheme.onSurfaceVariant.withValues(alpha: 0.6),
            ),
          ],
        ),
      ),
    );
  }

  // --- USER HEADER ---
  Widget _buildUserHeader() {
    return Row(
      mainAxisAlignment: MainAxisAlignment.spaceBetween,
      children: [
        Row(
          children: [
            Container(
              padding: const EdgeInsets.all(2),
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                border: Border.all(color: AppColors.p500, width: 2),
              ),
              child: const CircleAvatar(
                radius: 20,
                backgroundColor: AppColors.p50,
                child: Icon(Icons.person, color: AppColors.p500, size: 22),
              ),
            ),
            const SizedBox(width: 12),
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  '${context.tr('Xin chào', 'Hello')}, $_userName!',
                  style: const TextStyle(
                    fontSize: 17,
                    fontWeight: FontWeight.w700,
                    color: AppColors.n900,
                  ),
                ),
                const SizedBox(height: 2),
                Text(
                  context.tr('Sổ tay chi tiêu nhóm', 'Group expense notebook'),
                  style: const TextStyle(
                    fontSize: 12,
                    color: AppColors.n500,
                  ),
                ),
              ],
            ),
          ],
        ),

        // Notification Bell Icon
        InkWell(
          onTap: () {
            HapticFeedback.lightImpact();
            _showNotificationSheet(context);
          },
          borderRadius: BorderRadius.circular(20),
          child: Container(
            padding: const EdgeInsets.all(9),
            decoration: BoxDecoration(
              color: AppColors.n0,
              shape: BoxShape.circle,
              boxShadow: AppDimensions.shadowSm,
            ),
            child: Stack(
              children: [
                const Icon(
                  Icons.notifications_none_rounded,
                  color: AppColors.n800,
                  size: 22,
                ),
                if (_unreadNotificationCount > 0)
                  Positioned(
                    right: 0,
                    top: 0,
                    child: Container(
                      width: 8,
                      height: 8,
                      decoration: const BoxDecoration(
                        color: AppColors.error,
                        shape: BoxShape.circle,
                      ),
                    ),
                  ),
              ],
            ),
          ),
        ),
      ],
    );
  }

  // --- SUMMARY BALANCE CARD TỪ CSDL (APPLE CARD STYLE) ---
  Widget _buildNetBalanceOverviewCard(double totalNetBalance,
      {bool hasError = false}) {
    if (hasError) {
      return Container(
        width: double.infinity,
        padding: const EdgeInsets.all(20),
        decoration: BoxDecoration(
          gradient: const LinearGradient(
            colors: [Color(0xFF2C2C2E), Color(0xFF1C1C1E)],
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
          ),
          borderRadius: BorderRadius.circular(18),
          boxShadow: [
            BoxShadow(
              color: Colors.black.withValues(alpha: 0.1),
              blurRadius: 16,
              offset: const Offset(0, 4),
            ),
          ],
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                Text(
                  context.tr('TỔNG SỐ DƯ RÒNG CÔNG NỢ', 'TOTAL NET BALANCE'),
                  style: const TextStyle(
                    color: AppColors.n400,
                    fontSize: 11,
                    letterSpacing: 0.8,
                    fontWeight: FontWeight.w600,
                  ),
                ),
                Container(
                  padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                  decoration: BoxDecoration(
                    color: AppColors.n600,
                    borderRadius: BorderRadius.circular(6),
                  ),
                  child: Text(
                    context.tr('LỖI TẢI DỮ LIỆU', 'LOAD ERROR'),
                    style: const TextStyle(
                      color: Colors.white,
                      fontSize: 10,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 8),
            const Text(
              '—',
              style: TextStyle(
                color: Colors.white,
                fontSize: 32,
                fontWeight: FontWeight.w800,
              ),
            ),
            const SizedBox(height: 12),
            const Divider(height: 1, color: Colors.white12),
            const SizedBox(height: 10),
            Text(
              context.tr(
                'Không thể tính toán số dư do tải danh sách nhóm thất bại.',
                'Unable to calculate balance because loading groups failed.',
              ),
              style: const TextStyle(color: AppColors.n400, fontSize: 12),
            ),
          ],
        ),
      );
    }

    final bool isPositive = totalNetBalance > 0.01;
    final bool isNegative = totalNetBalance < -0.01;

    final String statusLabel = isPositive
        ? context.tr('CẦN THU VỀ', 'OWED TO YOU')
        : (isNegative
            ? context.tr('CẦN TRẢ LẠI', 'YOU OWE')
            : context.tr('KHÔNG CÒN NỢ', 'SETTLED UP'));

    final Color statusTextColor = isPositive
        ? const Color(0xFF34C759) // iOS green
        : (isNegative ? const Color(0xFFFF453A) : const Color(0xFF0A84FF));

    final Color statusBgColor = isPositive
        ? const Color(0xFF34C759).withValues(alpha: 0.18)
        : (isNegative
            ? const Color(0xFFFF453A).withValues(alpha: 0.18)
            : const Color(0xFF0A84FF).withValues(alpha: 0.18));

    final String displayAmount = isPositive
        ? '+${currencyFormatter.format(totalNetBalance)}'
        : (isNegative
            ? '-${currencyFormatter.format(totalNetBalance.abs())}'
            : '0 ₫');

    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(20),
      decoration: BoxDecoration(
        gradient: const LinearGradient(
          colors: [Color(0xFF2C2C2E), Color(0xFF1C1C1E)],
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
        ),
        borderRadius: BorderRadius.circular(18),
        boxShadow: [
          BoxShadow(
            color: Colors.black.withValues(alpha: 0.12),
            blurRadius: 18,
            offset: const Offset(0, 4),
          ),
        ],
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Text(
                context.tr('TỔNG TIỀN CẦN THU / TRẢ', 'TOTAL NET BALANCE'),
                style: const TextStyle(
                  color: AppColors.n400,
                  fontSize: 11,
                  letterSpacing: 0.8,
                  fontWeight: FontWeight.w600,
                ),
              ),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                decoration: BoxDecoration(
                  color: statusBgColor,
                  borderRadius: BorderRadius.circular(12),
                ),
                child: Text(
                  statusLabel,
                  style: TextStyle(
                    color: statusTextColor,
                    fontSize: 10,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Text(
            displayAmount,
            style: const TextStyle(
              color: Colors.white,
              fontSize: 32,
              fontWeight: FontWeight.w800,
              letterSpacing: -0.5,
            ),
          ),
          const SizedBox(height: 14),
          const Divider(height: 1, color: Colors.white12),
          const SizedBox(height: 10),
          Text(
            isPositive
                ? context.tr(
                    'Các thành viên trong nhóm đang nợ bạn.',
                    'Group members currently owe you.',
                  )
                : (isNegative
                    ? context.tr(
                        'Bạn có khoản chi cần thanh toán cho nhóm.',
                        'You have pending payments to settle.',
                      )
                    : context.tr(
                        'Bạn và các thành viên đều đã sòng phẳng.',
                        'You and all members are settled up.',
                      )),
            style: const TextStyle(
              color: AppColors.n400,
              fontSize: 12,
            ),
          ),
        ],
      ),
    );
  }

  // --- QUICK ACTION BUTTONS ROW (APPLE HIG & HUMANIZER) ---
  Widget _buildQuickActionsRow() {
    return Row(
      children: [
        // Action 1: Tạo khoản chi mới
        Expanded(
          child: InkWell(
            onTap: widget.onNavigateToCreateExpense,
            borderRadius: BorderRadius.circular(14),
            child: Container(
              padding: const EdgeInsets.all(14),
              decoration: BoxDecoration(
                color: AppColors.n0,
                borderRadius: BorderRadius.circular(14),
                boxShadow: AppDimensions.shadowSm,
              ),
              child: Row(
                children: [
                  Container(
                    width: 40,
                    height: 40,
                    decoration: BoxDecoration(
                      color: AppColors.p50,
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: const Icon(
                      Icons.add_circle_outline_rounded,
                      color: AppColors.p500,
                      size: 22,
                    ),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          context.tr('Tạo chi tiêu', 'Add expense'),
                          style: const TextStyle(
                            fontSize: 14,
                            fontWeight: FontWeight.w600,
                            color: AppColors.n800,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          context.tr('Nhập chi tiêu mới', 'New group expense'),
                          style: const TextStyle(
                            fontSize: 11,
                            color: AppColors.n500,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),

        const SizedBox(width: 12),

        // Action 2: Quyết toán nợ
        Expanded(
          child: InkWell(
            onTap: widget.onNavigateToSettlement,
            borderRadius: BorderRadius.circular(14),
            child: Container(
              padding: const EdgeInsets.all(14),
              decoration: BoxDecoration(
                color: AppColors.n0,
                borderRadius: BorderRadius.circular(14),
                boxShadow: AppDimensions.shadowSm,
              ),
              child: Row(
                children: [
                  Container(
                    width: 40,
                    height: 40,
                    decoration: BoxDecoration(
                      color: AppColors.warningTint,
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: const Icon(
                      Icons.payments_outlined,
                      color: AppColors.warning,
                      size: 22,
                    ),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          context.tr('Quyết toán', 'Settle up'),
                          style: const TextStyle(
                            fontSize: 14,
                            fontWeight: FontWeight.w600,
                            color: AppColors.n800,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          context.tr('Tính tiền phải trả', 'Calculate payouts'),
                          style: const TextStyle(
                            fontSize: 11,
                            color: AppColors.n500,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ],
    );
  }

  // --- ACTIVE GROUPS SECTION (APPLE HIG INSET GROUPED) ---
  Widget _buildActiveGroupsSection(
      AsyncValue<List<GroupModel>> groupsAsync, List<GroupModel> groupsList) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.only(left: 4, bottom: 8),
          child: Text(
            '${context.tr('NHÓM CHI TIÊU', 'EXPENSE GROUPS')} (${groupsList.length})',
            style: const TextStyle(
              fontSize: 12,
              fontWeight: FontWeight.w600,
              color: AppColors.n500,
              letterSpacing: 0.5,
            ),
          ),
        ),
        if (groupsAsync.isLoading && groupsList.isEmpty)
          const Center(
            child: Padding(
              padding: EdgeInsets.all(24.0),
              child: CircularProgressIndicator(),
            ),
          )
        else if (groupsAsync.hasError)
          ErrorStateWidget(
            errorMessage: context.tr(
              'Không thể tải danh sách nhóm.',
              'Failed to load groups.',
            ),
            onRetry: () => ref.read(userGroupsProvider.notifier).fetchGroups(),
          )
        else if (groupsList.isEmpty)
          Container(
            width: double.infinity,
            padding: const EdgeInsets.all(24),
            decoration: BoxDecoration(
              color: AppColors.n0,
              borderRadius: BorderRadius.circular(14),
              boxShadow: AppDimensions.shadowSm,
            ),
            child: Column(
              children: [
                const Icon(Icons.group_off_rounded, size: 44, color: AppColors.n400),
                const SizedBox(height: 10),
                Text(
                  context.tr(
                    'Bạn chưa có nhóm chi tiêu nào',
                    'You have no expense groups yet',
                  ),
                  style: const TextStyle(
                    fontSize: 15,
                    fontWeight: FontWeight.w600,
                    color: AppColors.n800,
                  ),
                ),
                const SizedBox(height: 4),
                Text(
                  context.tr(
                    'Chuyển sang tab "Nhóm" để tạo hoặc tham gia nhóm mới.',
                    'Switch to the "Groups" tab to create or join a group.',
                  ),
                  textAlign: TextAlign.center,
                  style: const TextStyle(fontSize: 12, color: AppColors.n500),
                ),
              ],
            ),
          )
        else
          ...groupsList.map((group) {
            final double balance = group.userBalance ?? 0.0;
            final bool isPositive = balance > 0.01;
            final bool isNegative = balance < -0.01;

            return Container(
              margin: const EdgeInsets.only(bottom: 10),
              decoration: BoxDecoration(
                color: AppColors.n0,
                borderRadius: BorderRadius.circular(14),
                boxShadow: AppDimensions.shadowSm,
              ),
              child: Material(
                color: Colors.transparent,
                child: InkWell(
                  borderRadius: BorderRadius.circular(14),
                  onTap: () {
                    Navigator.push(
                      context,
                      MaterialPageRoute(
                        builder: (_) => GroupDetailScreen(group: group),
                      ),
                    );
                  },
                  child: Padding(
                    padding: const EdgeInsets.all(14),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          children: [
                            Container(
                              width: 42,
                              height: 42,
                              decoration: BoxDecoration(
                                color: AppColors.p50,
                                borderRadius: BorderRadius.circular(12),
                              ),
                              child: const Icon(
                                Icons.groups_rounded,
                                color: AppColors.p500,
                                size: 22,
                              ),
                            ),
                            const SizedBox(width: 12),
                            Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(
                                    group.name,
                                    style: const TextStyle(
                                      fontSize: 15,
                                      fontWeight: FontWeight.w600,
                                      color: AppColors.n800,
                                    ),
                                  ),
                                  const SizedBox(height: 2),
                                  Text(
                                    '${group.memberCount} ${context.tr('thành viên', 'members')} • ${group.currentUserRole}',
                                    style: const TextStyle(
                                      fontSize: 12,
                                      color: AppColors.n500,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                            const Icon(
                              Icons.chevron_right_rounded,
                              color: AppColors.n400,
                              size: 20,
                            ),
                          ],
                        ),
                        const SizedBox(height: 10),
                        const Divider(height: 1, color: AppColors.n100),
                        const SizedBox(height: 8),
                        Row(
                          mainAxisAlignment: MainAxisAlignment.spaceBetween,
                          children: [
                            Text(
                              context.tr('Số dư của bạn:', 'Your balance:'),
                              style: const TextStyle(
                                fontSize: 13,
                                color: AppColors.n500,
                              ),
                            ),
                            Text(
                              isPositive
                                  ? '+${currencyFormatter.format(balance)}'
                                  : (isNegative
                                      ? '-${currencyFormatter.format(balance.abs())}'
                                      : '0 ₫'),
                              style: TextStyle(
                                fontSize: 14,
                                fontWeight: FontWeight.w700,
                                color: isPositive
                                    ? AppColors.success
                                    : (isNegative
                                        ? AppColors.error
                                        : AppColors.n700),
                              ),
                            ),
                          ],
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            );
          }),
      ],
    );
  }

  // --- MODAL THÔNG BÁO PUSH REAL-TIME FCM (APPLE HIG) ---
  Future<void> _showNotificationSheet(BuildContext context) async {
    final future = _loadNotifications();
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: AppColors.n100,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
      ),
      builder: (context) => SizedBox(
        height: MediaQuery.sizeOf(context).height * 0.65,
        child: Column(
          children: [
            // iOS drag indicator
            Container(
              width: 36,
              height: 4,
              margin: const EdgeInsets.only(top: 10, bottom: 8),
              decoration: BoxDecoration(
                color: AppColors.n300,
                borderRadius: BorderRadius.circular(2),
              ),
            ),
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
              child: Row(
                children: [
                  const Text(
                    'Thông báo',
                    style: TextStyle(
                      fontSize: 17,
                      fontWeight: FontWeight.w700,
                      color: AppColors.n900,
                    ),
                  ),
                  const Spacer(),
                  IconButton(
                    icon: const Icon(Icons.close_rounded, size: 20),
                    onPressed: () => Navigator.pop(context),
                  ),
                ],
              ),
            ),
            const Divider(height: 1, color: AppColors.n200),
            Expanded(
              child: FutureBuilder<List<Map<String, dynamic>>>(
                future: future,
                builder: (context, snapshot) {
                  if (snapshot.hasError) {
                    return Center(
                      child: Text('Không tải được thông báo: ${snapshot.error}'),
                    );
                  }
                  if (!snapshot.hasData) {
                    return const Center(child: CircularProgressIndicator());
                  }
                  final notifications = snapshot.data!;
                  if (notifications.isEmpty) {
                    return const Center(
                      child: Text(
                        'Chưa có thông báo nào.',
                        style: TextStyle(color: AppColors.n500),
                      ),
                    );
                  }
                  return ListView.separated(
                    padding: const EdgeInsets.all(16),
                    itemCount: notifications.length,
                    separatorBuilder: (_, __) => const SizedBox(height: 8),
                    itemBuilder: (context, index) {
                      final item = notifications[index];
                      return Container(
                        decoration: BoxDecoration(
                          color: AppColors.n0,
                          borderRadius: BorderRadius.circular(12),
                          boxShadow: AppDimensions.shadowSm,
                        ),
                        child: ListTile(
                          contentPadding: const EdgeInsets.symmetric(
                              horizontal: 14, vertical: 4),
                          leading: Container(
                            width: 36,
                            height: 36,
                            decoration: BoxDecoration(
                              color: AppColors.p50,
                              borderRadius: BorderRadius.circular(10),
                            ),
                            child: const Icon(
                              Icons.notifications_none_rounded,
                              color: AppColors.p500,
                              size: 20,
                            ),
                          ),
                          title: Text(
                            item['title']?.toString() ?? '',
                            style: const TextStyle(
                              fontSize: 14,
                              fontWeight: FontWeight.w600,
                              color: AppColors.n800,
                            ),
                          ),
                          subtitle: Text(
                            item['content']?.toString() ?? '',
                            style: const TextStyle(
                              fontSize: 12,
                              color: AppColors.n500,
                            ),
                          ),
                          onTap: () {
                            Navigator.pop(context);
                            widget.onNavigateToSettlement();
                          },
                        ),
                      );
                    },
                  );
                },
              ),
            ),
          ],
        ),
      ),
    );
  }

  Future<List<Map<String, dynamic>>> _loadNotifications() async {
    final userId = await AuthRepository().getCurrentUserId();
    final response = await dioClient
        .get('/notifications', queryParameters: {'userId': userId});
    return (response.data['data'] as List)
        .map((e) => Map<String, dynamic>.from(e as Map))
        .toList();
  }
}
