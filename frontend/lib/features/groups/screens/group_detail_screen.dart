// Trách nhiệm file: Xây dựng màn hình chi tiết nhóm (GroupDetailScreen) theo chuẩn Apple HIG / iOS Design.

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/network/dio_client.dart';
import '../../../core/theme/app_colors.dart';
import '../../../core/theme/app_dimensions.dart';
import '../../../core/theme/pdf_components.dart';
import '../../../data/repositories/auth_repository.dart';
import '../../expenses/create_expense_screen.dart';
import '../../expenses/expense_read_screen.dart';
import '../../expenses/recurring_expense_screen.dart';
import '../../settlements/group_settlement_screen.dart';
import '../../alerts/alert_settings_screen.dart';
import '../../chat/group_chat_screen.dart';
import '../data/group_board_repository.dart';
import '../models/group_board_model.dart';
import '../models/group_member_model.dart';
import '../models/group_model.dart';
import '../providers/group_provider.dart';
import '../widgets/group_board_tab.dart';
import 'add_member_dialog.dart';
import 'group_invite_dialog.dart';
import 'group_settings_screen.dart';
import 'group_order_screen.dart';
import 'group_fund_screen.dart';

class GroupDetailScreen extends ConsumerStatefulWidget {
  final GroupModel group;
  final int initialTab;

  const GroupDetailScreen({
    super.key,
    required this.group,
    this.initialTab = 0,
  });

  @override
  ConsumerState<GroupDetailScreen> createState() => _GroupDetailScreenState();
}

class _GroupDetailScreenState extends ConsumerState<GroupDetailScreen> {
  late int _tab;
  int _expenseFilter = 0;
  int? _user;
  List<Map<String, dynamic>> _expenses = [];

  // Phân trang tab "Chi tiêu" (server: /v1/expenses/group/{id}/page, khoản mới thêm trước).
  static const int expensePageSize = 20;
  int _expensePage = 0;
  bool _expenseHasMore = false;
  bool _loadingMoreExpenses = false;
  int _expenseMatchCount = 0;
  num _groupTotalAmount = 0;
  int _groupExpenseCount = 0;

  String get _expenseFilterCode => switch (_expenseFilter) {
        1 => 'PENDING_ME',
        2 => 'DISPUTED',
        _ => 'ALL',
      };

  Future<Map<String, dynamic>> _fetchExpensePage(int page) async {
    final res = await dioClient.get(
      '/v1/expenses/group/${widget.group.id}/page',
      queryParameters: {
        'page': page,
        'size': expensePageSize,
        'filter': _expenseFilterCode,
      },
    );
    return Map<String, dynamic>.from(res.data['data'] as Map);
  }

  void _applyExpensePage(Map<String, dynamic> data, {required bool append}) {
    final items = (data['items'] as List? ?? [])
        .map((e) => Map<String, dynamic>.from(e as Map))
        .toList();
    if (append) {
      final seen = _expenses.map((e) => e['id']).toSet();
      _expenses = [
        ..._expenses,
        ...items.where((e) => !seen.contains(e['id'])),
      ];
    } else {
      _expenses = items;
    }
    _expensePage = (data['page'] as num?)?.toInt() ?? 0;
    _expenseHasMore = data['hasMore'] == true;
    _expenseMatchCount =
        (data['totalElements'] as num?)?.toInt() ?? _expenses.length;
    _groupTotalAmount = (data['groupTotalAmount'] as num?) ?? 0;
    _groupExpenseCount =
        (data['groupExpenseCount'] as num?)?.toInt() ?? _expenses.length;
  }

  /// Đổi bộ lọc → tải lại từ trang đầu.
  Future<void> _reloadExpenses() async {
    try {
      final data = await _fetchExpensePage(0);
      if (!mounted) return;
      setState(() => _applyExpensePage(data, append: false));
    } catch (_) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(
              content: Text('Không tải được danh sách chi tiêu. Thử lại nhé.')),
        );
      }
    }
  }

  Future<void> _loadMoreExpenses() async {
    if (_loadingMoreExpenses || !_expenseHasMore) return;
    setState(() => _loadingMoreExpenses = true);
    try {
      final data = await _fetchExpensePage(_expensePage + 1);
      if (!mounted) return;
      setState(() => _applyExpensePage(data, append: true));
    } catch (_) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Không tải thêm được. Thử lại nhé.')),
        );
      }
    } finally {
      if (mounted) setState(() => _loadingMoreExpenses = false);
    }
  }
  Map<String, dynamic> _debt = {};
  GroupBoardPost? _boardHighlight;
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _tab = widget.initialTab;
    _load();
  }

  Future<void> _load() async {
    try {
      _user = await AuthRepository().getCurrentUserId();
      final result = await Future.wait([
        _fetchExpensePage(0),
        dioClient.get(
          '/groups/${widget.group.id}/debts',
          queryParameters: {'userId': _user},
        ),
      ]);
      if (!mounted) return;
      setState(() {
        _applyExpensePage(result[0] as Map<String, dynamic>, append: false);
        _debt = Map<String, dynamic>.from((result[1] as dynamic).data['data']);
        _loading = false;
        _error = null;
      });
      _loadBoardHighlight();
    } catch (_) {
      if (mounted) {
        setState(() {
          _error = 'Không tải được thông tin nhóm. Hãy thử lại.';
          _loading = false;
        });
      }
    }
  }

  Future<void> _loadBoardHighlight() async {
    try {
      final gid = int.tryParse(widget.group.id);
      if (gid == null) return;
      final posts = await GroupBoardRepository().listPosts(gid);
      if (!mounted) return;
      final highlight = posts.cast<GroupBoardPost?>().firstWhere(
            (p) => p != null && (p.pinned || (p.isPoll && !p.closed)),
            orElse: () => null,
          );
      setState(() => _boardHighlight = highlight);
    } catch (_) {
      // Optional banner; ignore transient errors
    }
  }

  Future<void> _open(Widget screen) async {
    await Navigator.push(context, MaterialPageRoute(builder: (_) => screen));
    if (mounted) _load();
  }

  Widget _quickActionCard({
    required IconData icon,
    required String label,
    required VoidCallback onTap,
  }) {
    return Expanded(
      child: OutlinedButton(
        style: OutlinedButton.styleFrom(
          backgroundColor: AppColors.n0,
          foregroundColor: AppColors.navy900,
          side: const BorderSide(color: AppColors.n200),
          padding: const EdgeInsets.symmetric(vertical: 10, horizontal: 6),
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(12),
          ),
        ),
        onPressed: onTap,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Icon(icon, size: 18, color: AppColors.p500),
            const SizedBox(height: 4),
            Text(
              label,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(fontSize: 12, fontWeight: FontWeight.w600),
            ),
          ],
        ),
      ),
    );
  }

  Future<void> _addGuestMember() async {
    final ctrl = TextEditingController();
    final name = await showDialog<String>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Thêm Khách (không cần tài khoản)'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text(
              'Nhập tên bạn bè chưa cài SplitDebt để chia tiền chung và gửi link hóa đơn công khai kèm VietQR.',
              style: TextStyle(fontSize: 13, color: AppColors.n600),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: ctrl,
              autofocus: true,
              textCapitalization: TextCapitalization.words,
              decoration: const InputDecoration(
                labelText: 'Tên khách',
                hintText: 'Ví dụ: Minh (bạn Hùng)',
                border: OutlineInputBorder(),
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx),
            child: const Text('Huỷ'),
          ),
          FilledButton(
            onPressed: () {
              final text = ctrl.text.trim();
              if (text.isEmpty) return;
              Navigator.pop(ctx, text);
            },
            child: const Text('Thêm khách'),
          ),
        ],
      ),
    );
    await Future<void>.delayed(const Duration(milliseconds: 200));
    ctrl.dispose();

    if (name == null || name.isEmpty || !mounted) return;
    try {
      await dioClient.post(
        '/groups/${widget.group.id}/guests',
        data: {'fullName': name},
      );
      ref.invalidate(groupMembersProvider(widget.group.id));
      ref.invalidate(userGroupsProvider);
      await _load();
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Đã thêm "$name (Khách)" vào nhóm!')),
        );
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text('Không thêm được khách: ${e.toString().replaceAll('Exception: ', '')}'),
            backgroundColor: AppColors.error,
          ),
        );
      }
    }
  }

  Future<void> _copyGroupSummary() async {
    // Tổng kết cần đủ mọi khoản, không chỉ trang đang hiện.
    var all = _expenses;
    try {
      final res = await dioClient.get('/v1/expenses/group/${widget.group.id}');
      all = (res.data['data'] as List)
          .map((e) => Map<String, dynamic>.from(e))
          .toList();
    } catch (_) {}
    if (!mounted) return;
    final total = all.fold<num>(
        0, (sum, e) => sum + (e['totalAmount'] as num? ?? 0));
    final lines = <String>[
      '=== TỔNG KẾT NHÓM: ${widget.group.name} ===',
      'Tổng chi tiêu: ${money(total)} (${all.length} khoản)',
      '',
      'Chi tiết khoản chi:',
      for (final e in all)
        '- ${e['title']} (${e['expenseDate']}): ${money(e['totalAmount'])} — ${e['payerName']} trả',
      '',
      'Số dư của bạn:',
      '- Bạn đang nợ: ${money(_debt['totalToPay'] ?? 0)}',
      '- Bạn được nhận: ${money(_debt['totalToReceive'] ?? 0)}',
    ];
    Clipboard.setData(ClipboardData(text: lines.join('\n')));
    ScaffoldMessenger.of(context).showSnackBar(
      const SnackBar(
        content: Text('Đã sao chép bảng tổng kết để dán vào Zalo/Messenger!'),
      ),
    );
  }

  Future<void> _leaveGroup() async {
    final confirm = await showAdaptiveDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog.adaptive(
        title: const Text('Rời khỏi nhóm?'),
        content: const Text('Bạn có chắc chắn muốn rời nhóm này?'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Huỷ'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text(
              'Rời nhóm',
              style: TextStyle(
                color: AppColors.error,
                fontWeight: FontWeight.bold,
              ),
            ),
          ),
        ],
      ),
    );

    if (confirm == true) {
      try {
        await ref.read(userGroupsProvider.notifier).leaveGroup(widget.group.id);
        if (mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(
              content: Text('Đã rời khỏi nhóm thành công'),
              backgroundColor: AppColors.success,
            ),
          );
          Navigator.of(context).pop();
        }
      } catch (e) {
        if (mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(
              content: Text('Lỗi: ${e.toString().replaceAll('Exception: ', '')}'),
              backgroundColor: AppColors.error,
            ),
          );
        }
      }
    }
  }

  Future<void> _changeMemberRole(GroupMemberModel member, String newRole) async {
    if (newRole == 'OWNER') {
      final ok = await showAdaptiveDialog<bool>(
        context: context,
        builder: (ctx) => AlertDialog.adaptive(
          title: const Text('Chuyển quyền Trưởng nhóm?'),
          content: Text(
            'Bạn có chắc muốn chuyển quyền Trưởng nhóm cho "${member.fullName}"? Bạn sẽ trở thành Quản trị viên.',
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(ctx, false),
              child: const Text('Huỷ'),
            ),
            TextButton(
              onPressed: () => Navigator.pop(ctx, true),
              child: const Text(
                'Chuyển quyền',
                style: TextStyle(fontWeight: FontWeight.bold),
              ),
            ),
          ],
        ),
      );
      if (ok != true) return;
    }

    try {
      await dioClient.put(
        '/groups/${widget.group.id}/members/${member.userId}/role',
        data: {'role': newRole},
      );
      ref.invalidate(groupMembersProvider(widget.group.id));
      ref.invalidate(userGroupsProvider);
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(
              newRole == 'OWNER'
                  ? 'Đã chuyển quyền Trưởng nhóm cho ${member.fullName}'
                  : 'Đã cập nhật vai trò của ${member.fullName}',
            ),
            backgroundColor: AppColors.success,
          ),
        );
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text('Lỗi: ${e.toString().replaceAll('Exception: ', '')}'),
            backgroundColor: AppColors.error,
          ),
        );
      }
    }
  }

  Future<void> _removeMember(GroupMemberModel member) async {
    final confirm = await showAdaptiveDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog.adaptive(
        title: const Text('Xoá thành viên?'),
        content: Text('Bạn có chắc muốn xoá "${member.fullName}" khỏi nhóm?'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(ctx, false),
            child: const Text('Huỷ'),
          ),
          TextButton(
            onPressed: () => Navigator.pop(ctx, true),
            child: const Text(
              'Xoá',
              style: TextStyle(
                color: AppColors.error,
                fontWeight: FontWeight.bold,
              ),
            ),
          ),
        ],
      ),
    );

    if (confirm == true) {
      try {
        await ref
            .read(userGroupsProvider.notifier)
            .removeMember(widget.group.id, member.userId);
        ref.invalidate(groupMembersProvider(widget.group.id));
        if (mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            const SnackBar(
              content: Text('Đã xoá thành viên khỏi nhóm'),
              backgroundColor: AppColors.success,
            ),
          );
        }
      } catch (e) {
        if (mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(
              content: Text('Lỗi: ${e.toString().replaceAll('Exception: ', '')}'),
              backgroundColor: AppColors.error,
            ),
          );
        }
      }
    }
  }

  void _showMoreActions() {
    showCupertinoModalPopup<void>(
      context: context,
      builder: (ctx) => CupertinoActionSheet(
        title: Text(widget.group.name),
        actions: [
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              _addGuestMember();
            },
            child: const Text('Thêm Khách (không cần tài khoản)'),
          ),
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              _copyGroupSummary();
            },
            child: const Text('Chia sẻ tổng kết nhóm'),
          ),
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              _open(
                RecurringExpenseScreen(
                  groupId: int.parse(widget.group.id),
                  groupName: widget.group.name,
                ),
              );
            },
            child: const Text('Khoản chi định kỳ'),
          ),
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              GroupInviteDialog.show(context, widget.group);
            },
            child: const Text('Mã QR & Link mời nhóm'),
          ),
          // Trợ lý cảnh báo: mọi thành viên xem được, chỉ OWNER/ADMIN sửa được.
          CupertinoActionSheetAction(
            onPressed: () {
              Navigator.pop(ctx);
              _open(GroupAlertSettingsScreen(
                groupId: int.parse(widget.group.id),
                groupName: widget.group.name,
              ));
            },
            child: const Text('Cảnh báo nhóm'),
          ),
          if (widget.group.isAdminOrOwner)
            CupertinoActionSheetAction(
              onPressed: () {
                Navigator.pop(ctx);
                _open(GroupSettingsScreen(group: widget.group));
              },
              child: const Text('Cài đặt nhóm'),
            ),
          CupertinoActionSheetAction(
            isDestructiveAction: true,
            onPressed: () {
              Navigator.pop(ctx);
              _leaveGroup();
            },
            child: const Text('Rời khỏi nhóm'),
          ),
        ],
        cancelButton: CupertinoActionSheetAction(
          onPressed: () => Navigator.pop(ctx),
          child: const Text('Huỷ'),
        ),
      ),
    );
  }

  /// Cuối danh sách: nút "Xem thêm" hoặc dòng "Đã hiện hết".
  Widget _buildExpensePager() {
    if (_expenses.isEmpty) return const SizedBox.shrink();
    if (_expenseHasMore) {
      final remaining = _expenseMatchCount - _expenses.length;
      return Padding(
        padding: const EdgeInsets.only(top: 4, bottom: 12),
        child: Center(
          child: OutlinedButton.icon(
            key: const ValueKey('expenses-load-more'),
            onPressed: _loadingMoreExpenses ? null : _loadMoreExpenses,
            icon: _loadingMoreExpenses
                ? const SizedBox(
                    width: 16,
                    height: 16,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.expand_more_rounded, size: 18),
            label: Text(
                remaining > 0 ? 'Xem thêm ($remaining khoản)' : 'Xem thêm'),
          ),
        ),
      );
    }
    return Padding(
      key: const ValueKey('expenses-all-loaded'),
      padding: const EdgeInsets.only(top: 4, bottom: 12),
      child: Center(
        child: Text(
          'Đã hiện hết ${_expenses.length} khoản',
          style: const TextStyle(fontSize: 12, color: AppColors.n500),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final members = ref.watch(groupMembersProvider(widget.group.id));
    final total = _groupTotalAmount;

    return Scaffold(
      backgroundColor: AppColors.n50,
      appBar: AppBar(
        title: Text(
          widget.group.name,
          style: const TextStyle(
            fontSize: 17,
            fontWeight: FontWeight.bold,
            color: Colors.white,
          ),
        ),
        backgroundColor: AppColors.navy900,
        foregroundColor: Colors.white,
        elevation: 0,
        scrolledUnderElevation: 0,
        actions: [
          IconButton(
            icon: Badge(
              isLabelVisible: widget.group.unreadMessageCount > 0,
              label: Text(
                widget.group.unreadMessageCount > 99
                    ? '99+'
                    : '${widget.group.unreadMessageCount}',
              ),
              backgroundColor: AppColors.error,
              child: const Icon(
                Icons.chat_bubble_outline_rounded,
                color: Colors.white,
              ),
            ),
            tooltip: 'Nhắn tin nhóm',
            onPressed: () async {
              await Navigator.push(
                context,
                MaterialPageRoute(
                  builder: (_) => GroupChatScreen(group: widget.group),
                ),
              );
              if (mounted) {
                _load();
                ref.invalidate(userGroupsProvider);
              }
            },
          ),
          IconButton(
            icon: const Icon(Icons.more_horiz_rounded, color: Colors.white),
            tooltip: 'Tuỳ chọn',
            onPressed: _showMoreActions,
          ),
          const SizedBox(width: 4),
        ],
      ),
      body: RefreshIndicator(
        onRefresh: _load,
        child: ListView(
          physics: const AlwaysScrollableScrollPhysics(
            parent: BouncingScrollPhysics(),
          ),
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
          children: [
            // Hero Financial Summary Card theo phong cách Midnight Navy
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
                    'TỔNG CHI TIÊU NHÓM',
                    style: TextStyle(
                      fontSize: 11,
                      color: AppColors.n300,
                      fontWeight: FontWeight.w700,
                      letterSpacing: 0.7,
                    ),
                  ),
                  const SizedBox(height: 6),
                  Text(
                    _loading ? '...' : money(total),
                    style: const TextStyle(
                      color: AppColors.n0,
                      fontSize: 28,
                      fontWeight: FontWeight.w800,
                      letterSpacing: -0.5,
                    ),
                  ),
                  const SizedBox(height: 14),
                  Divider(height: 1, color: Colors.white.withValues(alpha: 0.14)),
                  const SizedBox(height: 14),
                  Row(
                    children: [
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            const Text(
                              'Bạn đang nợ',
                              style: TextStyle(
                                color: AppColors.n300,
                                fontSize: 12,
                                fontWeight: FontWeight.w500,
                              ),
                            ),
                            const SizedBox(height: 4),
                            Text(
                              money(_debt['totalToPay'] ?? 0),
                              style: const TextStyle(
                                color: Color(0xFFFF8A80),
                                fontSize: 16,
                                fontWeight: FontWeight.w800,
                              ),
                            ),
                          ],
                        ),
                      ),
                      Container(
                        width: 1,
                        height: 36,
                        color: Colors.white.withValues(alpha: 0.14),
                      ),
                      const SizedBox(width: 16),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            const Text(
                              'Bạn được nhận',
                              style: TextStyle(
                                color: AppColors.n300,
                                fontSize: 12,
                                fontWeight: FontWeight.w500,
                              ),
                            ),
                            const SizedBox(height: 4),
                            Text(
                              money(_debt['totalToReceive'] ?? 0),
                              style: const TextStyle(
                                color: Color(0xFF4ADE80),
                                fontSize: 16,
                                fontWeight: FontWeight.w800,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 16),
                  Row(
                    children: [
                      Expanded(
                        child: FilledButton.icon(
                          onPressed: () => _open(
                            CreateExpenseScreen(
                              groupId: int.parse(widget.group.id),
                            ),
                          ),
                          icon: const Icon(Icons.add_rounded, size: 18),
                          label: const Text('Thêm chi tiêu'),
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
                          onPressed: () => _open(
                            GroupSettlementScreen(
                              groupId: int.parse(widget.group.id),
                            ),
                          ),
                          icon: const Icon(Icons.payments_outlined, size: 18),
                          label: const Text('Thanh toán'),
                          style: FilledButton.styleFrom(
                            backgroundColor: Colors.white.withValues(alpha: 0.14),
                            foregroundColor: AppColors.n0,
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
            const SizedBox(height: 12),
            Row(
              children: [
                _quickActionCard(
                  icon: Icons.delivery_dining_rounded,
                  label: 'Đặt đơn Grab',
                  onTap: () => _open(
                    GroupOrderScreen(
                      groupId: int.parse(widget.group.id),
                      groupName: widget.group.name,
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                _quickActionCard(
                  icon: Icons.account_balance_wallet_outlined,
                  label: 'Quỹ nhóm',
                  onTap: () => _open(
                    GroupFundScreen(
                      groupId: int.parse(widget.group.id),
                      groupName: widget.group.name,
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                _quickActionCard(
                  icon: Icons.repeat_rounded,
                  label: 'Chi định kỳ',
                  onTap: () => _open(
                    RecurringExpenseScreen(
                      groupId: int.parse(widget.group.id),
                      groupName: widget.group.name,
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            if (_boardHighlight != null) ...[
              InkWell(
                borderRadius: BorderRadius.circular(12),
                onTap: () => setState(() => _tab = 1),
                child: Container(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 12,
                    vertical: 10,
                  ),
                  decoration: BoxDecoration(
                    color: const Color(0xFFEEF2FF),
                    borderRadius: BorderRadius.circular(12),
                    border: Border.all(
                      color: const Color(0xFF4F46E5).withValues(alpha: 0.25),
                    ),
                  ),
                  child: Row(
                    children: [
                      Icon(
                        _boardHighlight!.isPoll
                            ? Icons.poll_rounded
                            : Icons.campaign_rounded,
                        size: 18,
                        color: const Color(0xFF4F46E5),
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: Text(
                          '${_boardHighlight!.pinned ? "Ghim · " : ""}${_boardHighlight!.title}',
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                            fontSize: 12.5,
                            fontWeight: FontWeight.w600,
                            color: AppColors.n900,
                          ),
                        ),
                      ),
                      const SizedBox(width: 6),
                      const Text(
                        'Bảng tin →',
                        style: TextStyle(
                          fontSize: 12,
                          fontWeight: FontWeight.w700,
                          color: Color(0xFF4F46E5),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
              const SizedBox(height: 12),
            ] else
              const SizedBox(height: 6),

            // Cupertino Segmented Control chuẩn Apple HIG
            SizedBox(
              width: double.infinity,
              child: CupertinoSlidingSegmentedControl<int>(
                groupValue: _tab,
                thumbColor: AppColors.n0,
                backgroundColor: AppColors.n200,
                padding: const EdgeInsets.all(3),
                children: const {
                  0: Padding(
                    padding: EdgeInsets.symmetric(horizontal: 4, vertical: 8),
                    child: Text(
                      'Chi tiêu',
                      maxLines: 1,
                      style: TextStyle(
                        fontSize: 12.5,
                        fontWeight: FontWeight.w600,
                        color: AppColors.n800,
                      ),
                    ),
                  ),
                  1: Padding(
                    padding: EdgeInsets.symmetric(horizontal: 4, vertical: 8),
                    child: Text(
                      'Bảng tin',
                      maxLines: 1,
                      style: TextStyle(
                        fontSize: 12.5,
                        fontWeight: FontWeight.w600,
                        color: AppColors.n800,
                      ),
                    ),
                  ),
                  2: Padding(
                    padding: EdgeInsets.symmetric(horizontal: 4, vertical: 8),
                    child: Text(
                      'Số dư',
                      maxLines: 1,
                      style: TextStyle(
                        fontSize: 12.5,
                        fontWeight: FontWeight.w600,
                        color: AppColors.n800,
                      ),
                    ),
                  ),
                  3: Padding(
                    padding: EdgeInsets.symmetric(horizontal: 4, vertical: 8),
                    child: Text(
                      'Thành viên',
                      maxLines: 1,
                      style: TextStyle(
                        fontSize: 12.5,
                        fontWeight: FontWeight.w600,
                        color: AppColors.n800,
                      ),
                    ),
                  ),
                },
                onValueChanged: (v) {
                  if (v != null) setState(() => _tab = v);
                },
              ),
            ),
            const SizedBox(height: 14),

            // Tab contents
            if (_loading)
              const Padding(
                padding: EdgeInsets.all(40),
                child: Center(child: CircularProgressIndicator.adaptive()),
              )
            else if (_error != null)
              Padding(
                padding: const EdgeInsets.all(24),
                child: Center(
                  child: Column(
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
                ),
              )
            else if (_tab == 0) ...[
              // Tab 0: Danh sách chi tiêu
              if (_groupExpenseCount == 0 && _expenses.isEmpty)
                Container(
                  padding: const EdgeInsets.all(32),
                  decoration: BoxDecoration(
                    color: AppColors.n0,
                    borderRadius: BorderRadius.circular(14),
                    boxShadow: AppDimensions.shadowSm,
                  ),
                  child: Column(
                    children: [
                      const Icon(
                        Icons.receipt_long_outlined,
                        size: 44,
                        color: AppColors.n400,
                      ),
                      const SizedBox(height: 12),
                      const Text(
                        'Chưa có khoản chi tiêu nào',
                        style: TextStyle(
                          fontSize: 15,
                          fontWeight: FontWeight.w600,
                          color: AppColors.n800,
                        ),
                      ),
                      const SizedBox(height: 4),
                      const Text(
                        'Nhấn "Thêm chi tiêu" để bắt đầu chia tiền cùng nhóm.',
                        textAlign: TextAlign.center,
                        style: TextStyle(fontSize: 13, color: AppColors.n500),
                      ),
                    ],
                  ),
                )
              else ...[
                SingleChildScrollView(
                  scrollDirection: Axis.horizontal,
                  padding: const EdgeInsets.only(bottom: 10),
                  child: Row(
                    children: [
                      for (final entry in const [
                        (0, 'Tất cả'),
                        (1, 'Chờ tôi duyệt'),
                        (2, 'Cần xem lại'),
                      ])
                        Padding(
                          padding: const EdgeInsets.only(right: 8),
                          child: ChoiceChip(
                            label: Text(entry.$2),
                            selected: _expenseFilter == entry.$1,
                            selectedColor: AppColors.p50,
                            onSelected: (_) {
                              if (_expenseFilter == entry.$1) return;
                              setState(() => _expenseFilter = entry.$1);
                              _reloadExpenses();
                            },
                          ),
                        ),
                    ],
                  ),
                ),
                // Bộ lọc (Tất cả / Chờ tôi duyệt / Cần xem lại) đã áp dụng trên server.
                ..._expenses.map((e) {
                  final myShare = (e['participants'] as List)
                      .where((p) => p['userId'] == _user)
                      .fold<num>(0, (sum, p) => sum + (p['amount'] as num));

                  return Container(
                    margin: const EdgeInsets.only(bottom: 8),
                    decoration: BoxDecoration(
                      color: AppColors.n0,
                      borderRadius: BorderRadius.circular(12),
                      boxShadow: AppDimensions.shadowSm,
                    ),
                    // Material riêng để hiệu ứng bấm của ListTile hiện trên nền trắng.
                    child: Material(
                      type: MaterialType.transparency,
                      child: ListTile(
                      contentPadding: const EdgeInsets.symmetric(
                        horizontal: 14,
                        vertical: 6,
                      ),
                      leading: Container(
                        width: 40,
                        height: 40,
                        decoration: BoxDecoration(
                          color: AppColors.p50,
                          borderRadius: BorderRadius.circular(10),
                        ),
                        child: const Icon(
                          Icons.receipt_outlined,
                          color: AppColors.p500,
                          size: 20,
                        ),
                      ),
                      title: Text(
                        e['title'] ?? 'Chi tiêu',
                        style: const TextStyle(
                          fontSize: 15,
                          fontWeight: FontWeight.w600,
                          color: AppColors.n800,
                        ),
                      ),
                      subtitle: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            '${e['payerName']} đã trả • ${e['expenseDate']}',
                            style: const TextStyle(
                              fontSize: 12,
                              color: AppColors.n500,
                            ),
                          ),
                          const SizedBox(height: 4),
                          Builder(builder: (_) {
                            final status = e['confirmationStatus']
                                    ?.toString()
                                    .toUpperCase() ??
                                'PENDING_CONFIRMATION';
                            final (label, bg, fg) = switch (status) {
                              'CONFIRMED' => (
                                  'Đã đồng thuận',
                                  AppColors.successTint,
                                  AppColors.success,
                                ),
                              'DISPUTED' => (
                                  'Cần xem lại',
                                  AppColors.errorTint,
                                  AppColors.error,
                                ),
                              _ => (
                                  'Chờ xác nhận',
                                  AppColors.warningTint,
                                  AppColors.warning,
                                ),
                            };
                            return Container(
                              padding: const EdgeInsets.symmetric(
                                  horizontal: 7, vertical: 2),
                              decoration: BoxDecoration(
                                color: bg,
                                borderRadius: BorderRadius.circular(999),
                              ),
                              child: Text(
                                label,
                                style: TextStyle(
                                  fontSize: 10,
                                  fontWeight: FontWeight.w700,
                                  color: fg,
                                ),
                              ),
                            );
                          }),
                        ],
                      ),
                      trailing: Column(
                        mainAxisAlignment: MainAxisAlignment.center,
                        crossAxisAlignment: CrossAxisAlignment.end,
                        children: [
                          Text(
                            money(e['totalAmount']),
                            style: const TextStyle(
                              fontSize: 14,
                              fontWeight: FontWeight.w700,
                              color: AppColors.n800,
                            ),
                          ),
                          const SizedBox(height: 2),
                          Text(
                            'Bạn: ${money(myShare)}',
                            style: const TextStyle(
                              fontSize: 11,
                              color: AppColors.p500,
                              fontWeight: FontWeight.w500,
                            ),
                          ),
                        ],
                      ),
                      onTap: () => _open(ExpenseReadScreen(expense: e)),
                    ),
                    ),
                  );
                }),
                if (_expenses.isEmpty)
                  const Padding(
                    padding: EdgeInsets.symmetric(vertical: 24),
                    child: Center(
                      child: Text(
                        'Không có khoản chi nào ở mục này',
                        style: TextStyle(fontSize: 13, color: AppColors.n500),
                      ),
                    ),
                  ),
                _buildExpensePager(),
              ],
            ] else if (_tab == 1) ...[
              // Tab 1: Bảng tin & Bình chọn nhóm
              GroupBoardTab(
                groupId: int.tryParse(widget.group.id) ?? 0,
                groupName: widget.group.name,
                onBoardChanged: _loadBoardHighlight,
                onCreateExpenseFromPost: (title) => _open(
                  CreateExpenseScreen(
                    groupId: int.tryParse(widget.group.id),
                    initialTitle: title,
                  ),
                ),
              ),
            ] else if (_tab == 3) ...[
              // Tab 3: Thành viên nhóm
              members.when(
                data: (list) => Column(
                  children: [
                    Container(
                      decoration: BoxDecoration(
                        color: AppColors.n0,
                        borderRadius: BorderRadius.circular(14),
                        boxShadow: AppDimensions.shadowSm,
                      ),
                      child: Column(
                        children: [
                          for (int i = 0; i < list.length; i++) ...[
                            ListTile(
                              leading: CircleAvatar(
                                radius: 20,
                                backgroundColor: AppColors.p50,
                                backgroundImage: (list[i].avatarUrl != null &&
                                        list[i].avatarUrl!.isNotEmpty)
                                    ? NetworkImage(list[i].avatarUrl!)
                                    : null,
                                child: (list[i].avatarUrl != null &&
                                        list[i].avatarUrl!.isNotEmpty)
                                    ? null
                                    : Text(
                                        list[i].fullName.isEmpty
                                            ? '?'
                                            : list[i].fullName.characters.first,
                                        style: const TextStyle(
                                          color: AppColors.p500,
                                          fontWeight: FontWeight.bold,
                                        ),
                                      ),
                              ),
                              title: Text(
                                '${list[i].fullName}${list[i].userId == _user.toString() ? ' (Bạn)' : ''}',
                                style: const TextStyle(
                                  fontSize: 15,
                                  fontWeight: FontWeight.w600,
                                  color: AppColors.n800,
                                ),
                              ),
                              subtitle: Text(
                                list[i].role == 'OWNER'
                                    ? 'Trưởng nhóm'
                                    : list[i].role == 'ADMIN'
                                        ? 'Quản trị viên'
                                        : 'Thành viên',
                                style: const TextStyle(
                                  fontSize: 12,
                                  color: AppColors.n500,
                                ),
                              ),
                              trailing: widget.group.isAdminOrOwner && !list[i].isOwner
                                  ? PopupMenuButton<String>(
                                      icon: const Icon(
                                        Icons.more_horiz_rounded,
                                        size: 20,
                                        color: AppColors.n600,
                                      ),
                                      onSelected: (action) {
                                        if (action == 'REMOVE') {
                                          _removeMember(list[i]);
                                        } else {
                                          _changeMemberRole(list[i], action);
                                        }
                                      },
                                      itemBuilder: (_) => [
                                        if (widget.group.isOwner && !list[i].guest) ...[
                                          PopupMenuItem(
                                            value: list[i].role == 'ADMIN' ? 'MEMBER' : 'ADMIN',
                                            child: Text(
                                              list[i].role == 'ADMIN'
                                                  ? 'Đặt làm Thành viên'
                                                  : 'Đặt làm Quản trị viên',
                                            ),
                                          ),
                                          const PopupMenuItem(
                                            value: 'OWNER',
                                            child: Text('Chuyển quyền Trưởng nhóm'),
                                          ),
                                        ],
                                        const PopupMenuItem(
                                          value: 'REMOVE',
                                          child: Text(
                                            'Xoá khỏi nhóm',
                                            style: TextStyle(color: AppColors.error),
                                          ),
                                        ),
                                      ],
                                    )
                                  : null,
                            ),
                            if (i < list.length - 1)
                              const Divider(
                                height: 1,
                                indent: 56,
                                color: AppColors.n200,
                              ),
                          ],
                        ],
                      ),
                    ),
                    const SizedBox(height: 16),
                    Row(
                      children: [
                        Expanded(
                          child: OutlinedButton.icon(
                            style: OutlinedButton.styleFrom(
                              padding: const EdgeInsets.symmetric(vertical: 12),
                              side: const BorderSide(color: AppColors.p500),
                              shape: RoundedRectangleBorder(
                                borderRadius: BorderRadius.circular(12),
                              ),
                            ),
                            onPressed: () =>
                                GroupInviteDialog.show(context, widget.group),
                            icon: const Icon(
                              Icons.qr_code_rounded,
                              size: 18,
                              color: AppColors.p500,
                            ),
                            label: const Text(
                              'Mã QR & Link',
                              style: TextStyle(
                                color: AppColors.p500,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                          ),
                        ),
                        if (widget.group.isAdminOrOwner) ...[
                          const SizedBox(width: 10),
                          Expanded(
                            child: ElevatedButton.icon(
                              style: ElevatedButton.styleFrom(
                                padding:
                                    const EdgeInsets.symmetric(vertical: 12),
                                backgroundColor: AppColors.p500,
                                foregroundColor: Colors.white,
                                elevation: 0,
                                shape: RoundedRectangleBorder(
                                  borderRadius: BorderRadius.circular(12),
                                ),
                              ),
                              onPressed: () async {
                                await showDialog(
                                  context: context,
                                  builder: (_) =>
                                      AddMemberDialog(groupId: widget.group.id),
                                );
                                ref.invalidate(
                                    groupMembersProvider(widget.group.id));
                              },
                              icon: const Icon(
                                Icons.person_add_outlined,
                                size: 18,
                                color: Colors.white,
                              ),
                              label: const Text(
                                'Thêm email',
                                style: TextStyle(
                                  color: Colors.white,
                                  fontWeight: FontWeight.w600,
                                ),
                              ),
                            ),
                          ),
                        ],
                      ],
                    ),
                    const SizedBox(height: 10),
                    SizedBox(
                      width: double.infinity,
                      child: OutlinedButton.icon(
                        style: OutlinedButton.styleFrom(
                          padding: const EdgeInsets.symmetric(vertical: 12),
                          backgroundColor: AppColors.n0,
                          side: const BorderSide(color: AppColors.n200),
                          shape: RoundedRectangleBorder(
                            borderRadius: BorderRadius.circular(12),
                          ),
                        ),
                        onPressed: _addGuestMember,
                        icon: const Icon(
                          Icons.person_outline_rounded,
                          size: 18,
                          color: AppColors.navy900,
                        ),
                        label: const Text(
                          'Thêm Khách (không cần tài khoản)',
                          style: TextStyle(
                            color: AppColors.navy900,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
                loading: () =>
                    const Center(child: CircularProgressIndicator.adaptive()),
                error: (e, _) => Text('$e'),
              ),
            ] else ...[
              // Tab 2: Số dư nợ & Tối ưu hoá
              if ((_debt['netBalances'] as List? ?? []).isEmpty)
                Container(
                  padding: const EdgeInsets.all(32),
                  decoration: BoxDecoration(
                    color: AppColors.n0,
                    borderRadius: BorderRadius.circular(14),
                    boxShadow: AppDimensions.shadowSm,
                  ),
                  child: const Center(
                    child: Text(
                      'Không có dữ liệu số dư nợ.',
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
                      for (int i = 0;
                          i < (_debt['netBalances'] as List? ?? []).length;
                          i++) ...[
                        Builder(
                          builder: (_) {
                            final b = (_debt['netBalances'] as List)[i];
                            final net = (b['netBalance'] as num?) ?? 0;
                            final isPositive = net > 0.01;
                            final isNegative = net < -0.01;

                            return ListTile(
                              leading: CircleAvatar(
                                radius: 20,
                                backgroundColor: AppColors.p50,
                                child: Text(
                                  b['fullName'] != null &&
                                          (b['fullName'] as String).isNotEmpty
                                      ? (b['fullName'] as String).characters.first
                                      : '?',
                                  style: const TextStyle(
                                    color: AppColors.p500,
                                    fontWeight: FontWeight.bold,
                                  ),
                                ),
                              ),
                              title: Text(
                                b['fullName'] ?? 'Thành viên',
                                style: const TextStyle(
                                  fontSize: 15,
                                  fontWeight: FontWeight.w600,
                                  color: AppColors.n800,
                                ),
                              ),
                              subtitle: Text(
                                isPositive
                                    ? 'Cần nhận lại'
                                    : isNegative
                                        ? 'Đang cần trả'
                                        : 'Đã cân bằng',
                                style: TextStyle(
                                  fontSize: 12,
                                  color: isPositive
                                      ? AppColors.success
                                      : isNegative
                                          ? AppColors.error
                                          : AppColors.n500,
                                ),
                              ),
                              trailing: Text(
                                '${isPositive ? '+' : ''}${money(net)}',
                                style: TextStyle(
                                  color: isPositive
                                      ? AppColors.success
                                      : isNegative
                                          ? AppColors.error
                                          : AppColors.n800,
                                  fontSize: 14,
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                            );
                          },
                        ),
                        if (i < (_debt['netBalances'] as List).length - 1)
                          const Divider(
                            height: 1,
                            indent: 56,
                            color: AppColors.n200,
                          ),
                      ],
                    ],
                  ),
                ),
              const SizedBox(height: 16),
              SizedBox(
                width: double.infinity,
                child: FilledButton.icon(
                  style: FilledButton.styleFrom(
                    backgroundColor: AppColors.p500,
                    padding: const EdgeInsets.symmetric(vertical: 13),
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(12),
                    ),
                  ),
                  onPressed: () => _open(
                    GroupSettlementScreen(
                      groupId: int.parse(widget.group.id),
                    ),
                  ),
                  icon: const Icon(Icons.auto_fix_high_rounded, size: 18),
                  label: const Text(
                    'Tối ưu công nợ (Xén nợ)',
                    style: TextStyle(fontWeight: FontWeight.bold),
                  ),
                ),
              ),
            ],
            const SizedBox(height: 24),
          ],
        ),
      ),
    );
  }
}
