// Trách nhiệm file: Màn hình nhắn tin nhóm (GroupChatScreen) chuẩn Apple HIG / iOS Design.

import 'dart:async';
import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/localization/app_strings.dart';
import '../../core/theme/app_colors.dart';
import '../alerts/alert_card.dart';
import '../alerts/alert_links.dart';
import '../alerts/alert_models.dart';
import '../groups/models/group_model.dart';
import 'active_chat.dart';
import 'bot_action_repository.dart';
import 'bot_command_catalog.dart';
import 'bot_command_palette.dart';
import 'bot_command_sheets.dart';
import 'chat_logic.dart';
import 'chat_models.dart';
import 'chat_notifier.dart';
import 'chat_poll_policy.dart';

class GroupChatScreen extends ConsumerStatefulWidget {
  final GroupModel group;
  final DateTime Function()? nowProvider;

  const GroupChatScreen({
    super.key,
    required this.group,
    this.nowProvider,
  });

  @override
  ConsumerState<GroupChatScreen> createState() => _GroupChatScreenState();
}

class _GroupChatScreenState extends ConsumerState<GroupChatScreen>
    with WidgetsBindingObserver {
  late final int _groupId;
  final TextEditingController _textController = TextEditingController();
  final FocusNode _inputFocus = FocusNode();
  final ScrollController _scrollController = ScrollController();

  Timer? _pollTimer;
  Timer? _markReadDebounce;
  StreamSubscription<RemoteMessage>? _fcmSubscription;
  int? _lastMarkedReadId;
  DateTime? _lastActivity;
  bool _lastPollFailed = false;
  bool _isAppInBackground = false;
  int _currentUserId = 0;

  /// Id các hành động đang gửi request, để khoá nút tránh bấm 2 lần.
  final Set<int> _busyActions = {};

  DateTime _now() => (widget.nowProvider ?? DateTime.now)();

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _groupId = int.tryParse(widget.group.id) ?? 0;
    ActiveChat.groupId = _groupId;

    _scrollController.addListener(_onScroll);

    // Initial load
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) {
        ref.read(chatNotifierProvider(_groupId).notifier).loadInitial();
        _markActivity();
        _listenToFcm();
      }
    });
  }

  void _listenToFcm() {
    try {
      _fcmSubscription =
          FirebaseMessaging.onMessage.listen((RemoteMessage message) {
        if (!mounted) return;
        final type = message.data['type']?.toString();
        final gId = message.data['groupId']?.toString();
        if (type == 'GROUP_MESSAGE' && gId == '$_groupId') {
          _markActivity();
          ref.read(chatNotifierProvider(_groupId).notifier).refreshNewer();
        }
      });
    } catch (_) {
      // Firebase messaging might not be initialized in test or desktop environment
    }
  }

  void _markActivity() {
    _lastActivity = _now();
    _lastPollFailed = false;
    _scheduleNextPoll();
  }

  void _scheduleNextPoll() {
    _pollTimer?.cancel();
    _pollTimer = null;
    if (!mounted ||
        _isAppInBackground ||
        ref.read(chatNotifierProvider(_groupId)).removed) {
      return;
    }
    final delay = nextChatPollDelay(
      now: _now(),
      lastActivity: _lastActivity,
      lastPollFailed: _lastPollFailed,
    );
    _pollTimer = Timer(delay, _onPollTick);
  }

  Future<void> _onPollTick() async {
    if (!mounted ||
        _isAppInBackground ||
        ref.read(chatNotifierProvider(_groupId)).removed) {
      _stopPolling();
      return;
    }
    final res =
        await ref.read(chatNotifierProvider(_groupId).notifier).refreshNewer();
    if (!mounted ||
        _isAppInBackground ||
        ref.read(chatNotifierProvider(_groupId)).removed) {
      _stopPolling();
      return;
    }
    if (res.newCount > 0) {
      _lastActivity = _now();
    }
    _lastPollFailed = res.failed;
    _scheduleNextPoll();
  }

  void _stopPolling() {
    _pollTimer?.cancel();
    _pollTimer = null;
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _isAppInBackground = false;
      ActiveChat.groupId = _groupId;
      _markActivity();
      ref.read(chatNotifierProvider(_groupId).notifier).refreshNewer();
    } else {
      _isAppInBackground = true;
      _stopPolling();
    }
  }

  void _onScroll() {
    if (!_scrollController.hasClients) return;
    if (_scrollController.position.pixels >=
        _scrollController.position.maxScrollExtent - 200) {
      ref.read(chatNotifierProvider(_groupId).notifier).loadOlder();
    }
  }

  void _scheduleMarkRead(int newestId) {
    if (_lastMarkedReadId != null && newestId <= _lastMarkedReadId!) return;
    _markReadDebounce?.cancel();
    _markReadDebounce = Timer(const Duration(seconds: 1), () {
      if (mounted) {
        _lastMarkedReadId = newestId;
        ref.read(chatNotifierProvider(_groupId).notifier).markRead(newestId);
      }
    });
  }

  Future<void> _handleSend() async {
    final text = _textController.text.trim();
    if (text.isEmpty) return;

    _textController.clear();
    setState(() {});

    final notifier = ref.read(chatNotifierProvider(_groupId).notifier);
    final sent = await notifier.send(text);
    if (sent && mounted) {
      _markActivity();
      if (text.startsWith('/') || text.toLowerCase().startsWith('@bot')) {
        Future<void>.delayed(const Duration(milliseconds: 350), () {
          if (mounted) {
            ref.read(chatNotifierProvider(_groupId).notifier).refreshNewer();
          }
        });
        if (text.toLowerCase().startsWith('@bot')) {
          Future<void>.delayed(const Duration(milliseconds: 1400), () {
            if (mounted) {
              ref.read(chatNotifierProvider(_groupId).notifier).refreshNewer();
            }
          });
        }
      }
    }

    if (_scrollController.hasClients) {
      _scrollController.animateTo(
        0,
        duration: const Duration(milliseconds: 250),
        curve: Curves.easeOut,
      );
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    if (ActiveChat.groupId == _groupId) {
      ActiveChat.groupId = null;
    }
    _stopPolling();
    _markReadDebounce?.cancel();
    _fcmSubscription?.cancel();
    _scrollController.dispose();
    _textController.dispose();
    _inputFocus.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    ref.listen<ChatState>(chatNotifierProvider(_groupId), (_, next) {
      if (next.removed) {
        _stopPolling();
      }
    });
    final chatState = ref.watch(chatNotifierProvider(_groupId));
    final currentUserIdAsync = ref.watch(chatCurrentUserIdProvider);
    final currentUserId = currentUserIdAsync.valueOrNull ?? 0;
    _currentUserId = currentUserId;

    // Trigger mark read if new server messages arrived
    if (chatState.newestServerId != null) {
      _scheduleMarkRead(chatState.newestServerId!);
    }

    final rows =
        buildChatRows(chatState.messages, DateTime.now(), currentUserId);
    final displayRows = rows.reversed.toList();

    return Scaffold(
      backgroundColor: const Color(0xFFF2F2F7), // iOS System Gray 6
      appBar: AppBar(
        backgroundColor: Colors.white,
        elevation: 0,
        scrolledUnderElevation: 1,
        titleSpacing: 0,
        title: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              widget.group.name,
              style: const TextStyle(
                fontSize: 16,
                fontWeight: FontWeight.w600,
                color: AppColors.n900,
              ),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
            ),
            Text(
              '${widget.group.memberCount} ${context.tr('thành viên', 'members')}',
              style: const TextStyle(
                fontSize: 12,
                color: AppColors.n500,
                fontWeight: FontWeight.normal,
              ),
            ),
          ],
        ),
      ),
      body: SafeArea(
        child: Column(
          children: [
            Expanded(
              child: chatState.loadingInitial
                  ? const Center(
                      child: CircularProgressIndicator.adaptive(),
                    )
                  : displayRows.isEmpty
                      ? Center(
                          child: Text(
                            context.tr(
                              'Chưa có tin nhắn nào.\nHãy gửi lời chào đến cả nhóm!',
                              'No messages yet.\nSay hello to the group!',
                            ),
                            textAlign: TextAlign.center,
                            style: TextStyle(
                              fontSize: 14,
                              color: AppColors.n500,
                              height: 1.4,
                            ),
                          ),
                        )
                      : ListView.builder(
                          controller: _scrollController,
                          reverse: true,
                          padding: const EdgeInsets.symmetric(
                            horizontal: 16,
                            vertical: 12,
                          ),
                          itemCount: displayRows.length +
                              (chatState.loadingOlder ? 1 : 0),
                          itemBuilder: (context, index) {
                            if (chatState.loadingOlder &&
                                index == displayRows.length) {
                              return const Padding(
                                padding: EdgeInsets.all(8.0),
                                child: Center(
                                  child: SizedBox(
                                    width: 18,
                                    height: 18,
                                    child: CircularProgressIndicator.adaptive(
                                      strokeWidth: 2,
                                    ),
                                  ),
                                ),
                              );
                            }

                            final row = displayRows[index];
                            if (row is DayDividerRow) {
                              return _buildDayDivider(row.label);
                            } else if (row is MessageRow) {
                              return _buildMessageBubble(
                                context,
                                row.message,
                                row.isMine,
                                row.showSender,
                              );
                            }
                            return const SizedBox.shrink();
                          },
                        ),
            ),
            chatState.removed
                ? _buildRemovedBanner(context)
                : Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      ..._buildCommandAssist(),
                      _buildInputBar(),
                    ],
                  ),
          ],
        ),
      ),
    );
  }

  Widget _buildRemovedBanner(BuildContext context) {
    return Container(
      width: double.infinity,
      decoration: BoxDecoration(
        color: Colors.white,
        border: Border(
          top: BorderSide(
            color: Colors.black.withValues(alpha: 0.08),
            width: 0.5,
          ),
        ),
      ),
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
      child: Text(
        context.tr(
          'Bạn không còn là thành viên của nhóm này.',
          'You are no longer a member of this group.',
        ),
        textAlign: TextAlign.center,
        style: const TextStyle(
          fontSize: 13,
          color: AppColors.n500,
        ),
      ),
    );
  }

  Widget _buildDayDivider(String label) {
    return Container(
      padding: const EdgeInsets.symmetric(vertical: 12),
      alignment: Alignment.center,
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
        decoration: BoxDecoration(
          color: Colors.black.withValues(alpha: 0.06),
          borderRadius: BorderRadius.circular(12),
        ),
        child: Text(
          label,
          style: const TextStyle(
            fontSize: 12,
            color: AppColors.n600,
            fontWeight: FontWeight.w500,
          ),
        ),
      ),
    );
  }

  Widget _buildMessageBubble(
    BuildContext context,
    ChatMessage message,
    bool isMine,
    bool showSender,
  ) {
    final localCreatedAt = message.createdAt.toLocal();
    final timeStr =
        '${localCreatedAt.hour.toString().padLeft(2, '0')}:${localCreatedAt.minute.toString().padLeft(2, '0')}';
    final isBot = !isMine &&
        (message.type == 'BOT_CARD' ||
            message.senderName.contains('Bot') ||
            message.content.startsWith('🤖 [SplitDebt'));

    final bubbleColumn = Padding(
      padding: const EdgeInsets.symmetric(vertical: 3),
      child: Column(
        crossAxisAlignment:
            isMine ? CrossAxisAlignment.end : CrossAxisAlignment.start,
        children: [
          if (!isMine && showSender)
            Padding(
              padding: const EdgeInsets.only(left: 4, bottom: 4),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  if (isBot) ...[
                    Container(
                      width: 18,
                      height: 18,
                      decoration: BoxDecoration(
                        gradient: const LinearGradient(
                          colors: [Color(0xFF4F46E5), Color(0xFF0EA5E9)],
                          begin: Alignment.topLeft,
                          end: Alignment.bottomRight,
                        ),
                        borderRadius: BorderRadius.circular(6),
                      ),
                      child: const Icon(
                        Icons.auto_awesome_rounded,
                        size: 11,
                        color: Colors.white,
                      ),
                    ),
                    const SizedBox(width: 6),
                  ],
                  Text(
                    isBot ? 'SplitDebt Assistant' : message.senderName,
                    style: TextStyle(
                      fontSize: 12,
                      fontWeight: FontWeight.w600,
                      color: isBot ? AppColors.n800 : AppColors.n600,
                    ),
                  ),
                  if (isBot) ...[
                    const SizedBox(width: 6),
                    Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 6,
                        vertical: 1.5,
                      ),
                      decoration: BoxDecoration(
                        color: const Color(0xFFEEF2FF),
                        borderRadius: BorderRadius.circular(6),
                      ),
                      child: const Text(
                        'BOT',
                        style: TextStyle(
                          fontSize: 9.5,
                          fontWeight: FontWeight.w700,
                          color: Color(0xFF4338CA),
                          letterSpacing: 0.4,
                        ),
                      ),
                    ),
                    if (message.botCard?.viaAi == true) ...[
                      const SizedBox(width: 4),
                      Container(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 6,
                          vertical: 1.5,
                        ),
                        decoration: BoxDecoration(
                          color: const Color(0xFFF0FDF4),
                          borderRadius: BorderRadius.circular(6),
                          border: Border.all(
                            color: const Color(0xFF86EFAC),
                            width: 0.6,
                          ),
                        ),
                        child: const Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Icon(
                              Icons.auto_awesome,
                              size: 10,
                              color: Color(0xFF15803D),
                            ),
                            SizedBox(width: 3),
                            Text(
                              'AI',
                              style: TextStyle(
                                fontSize: 9.5,
                                fontWeight: FontWeight.w700,
                                color: Color(0xFF15803D),
                                letterSpacing: 0.3,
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
          Row(
            mainAxisAlignment:
                isMine ? MainAxisAlignment.end : MainAxisAlignment.start,
            crossAxisAlignment: CrossAxisAlignment.end,
            children: [
              if (isBot)
                _buildBotMessageCard(context, message, timeStr)
              else
                Container(
                  constraints: BoxConstraints(
                    maxWidth: MediaQuery.of(context).size.width * 0.72,
                  ),
                  padding: const EdgeInsets.symmetric(
                    horizontal: 14,
                    vertical: 9,
                  ),
                  decoration: BoxDecoration(
                    color: isMine ? AppColors.primary : Colors.white,
                    borderRadius: BorderRadius.only(
                      topLeft: const Radius.circular(16),
                      topRight: const Radius.circular(16),
                      bottomLeft: Radius.circular(isMine ? 16 : 4),
                      bottomRight: Radius.circular(isMine ? 4 : 16),
                    ),
                    boxShadow: isMine
                        ? null
                        : [
                            BoxShadow(
                              color: Colors.black.withValues(alpha: 0.04),
                              blurRadius: 4,
                              offset: const Offset(0, 1),
                            ),
                          ],
                  ),
                  child: Column(
                    crossAxisAlignment: isMine
                        ? CrossAxisAlignment.end
                        : CrossAxisAlignment.start,
                    children: [
                      Builder(builder: (_) {
                        // Tin gọi lệnh ("/chi 240k ...", "@bot ...") hiện gọn: icon + tên lệnh + nội dung.
                        final summary = summarizeBotCommand(message.content);
                        if (summary != null) {
                          return BotCommandBubbleContent(
                            summary: summary,
                            isMine: isMine,
                          );
                        }
                        return Text(
                          message.content,
                          style: TextStyle(
                            fontSize: 15,
                            height: 1.35,
                            color: isMine ? Colors.white : AppColors.n900,
                          ),
                        );
                      }),
                      const SizedBox(height: 4),
                      Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Text(
                            timeStr,
                            style: TextStyle(
                              fontSize: 11,
                              color: isMine ? Colors.white70 : AppColors.n400,
                            ),
                          ),
                          if (isMine &&
                              message.status == ChatStatus.pending) ...[
                            const SizedBox(width: 4),
                            const SizedBox(
                              width: 10,
                              height: 10,
                              child: CircularProgressIndicator(
                                strokeWidth: 1.5,
                                color: Colors.white70,
                              ),
                            ),
                            const SizedBox(width: 4),
                            Text(
                              context.tr('Đang gửi', 'Sending'),
                              style: const TextStyle(
                                fontSize: 10,
                                color: Colors.white70,
                              ),
                            ),
                          ],
                        ],
                      ),
                    ],
                  ),
                ),
            ],
          ),
          if (isMine && message.status == ChatStatus.failed)
            Padding(
              padding: const EdgeInsets.only(top: 2, right: 4),
              child: GestureDetector(
                onTap: () {
                  ref
                      .read(chatNotifierProvider(_groupId).notifier)
                      .retry(message.clientMessageId);
                },
                child: Text(
                  context.tr(
                    'Chưa gửi được · Chạm để thử lại',
                    'Failed to send · Tap to retry',
                  ),
                  style: const TextStyle(
                    fontSize: 11,
                    color: AppColors.error,
                    fontWeight: FontWeight.w500,
                  ),
                ),
              ),
            ),
          if (isMine && message.status == ChatStatus.rejected)
            Padding(
              padding: const EdgeInsets.only(top: 2, right: 4),
              child: Text(
                message.errorMessage ??
                    context.tr('Tin nhắn không hợp lệ', 'Invalid message'),
                style: const TextStyle(
                  fontSize: 11,
                  color: AppColors.error,
                  fontWeight: FontWeight.w500,
                ),
              ),
            ),
        ],
      ),
    );

    if (isMine && message.status == ChatStatus.rejected) {
      return Dismissible(
        key: ValueKey('msg-${message.clientMessageId}'),
        direction: DismissDirection.endToStart,
        onDismissed: (_) {
          ref
              .read(chatNotifierProvider(_groupId).notifier)
              .removeLocalMessage(message.clientMessageId);
        },
        child: GestureDetector(
          onLongPress: () {
            ref
                .read(chatNotifierProvider(_groupId).notifier)
                .removeLocalMessage(message.clientMessageId);
          },
          child: bubbleColumn,
        ),
      );
    }

    return bubbleColumn;
  }

  ({Color accent, Color headerBg, IconData icon, String title}) _botCardMeta(
    String content,
  ) {
    final lower = content.toLowerCase();
    if (content.contains('⚠️') ||
        lower.contains('không hiểu') ||
        lower.contains('chưa tìm thấy') ||
        lower.contains('cần nhập') ||
        lower.contains('không đủ')) {
      return (
        accent: const Color(0xFFE11D48),
        headerBg: const Color(0xFFFFF1F2),
        icon: Icons.error_outline_rounded,
        title: 'Cần kiểm tra lại',
      );
    }
    if (lower.contains('đã tạo khoản chi') || content.contains('✅')) {
      return (
        accent: const Color(0xFF059669),
        headerBg: const Color(0xFFECFDF5),
        icon: Icons.check_circle_rounded,
        title: 'Đã ghi khoản chi',
      );
    }
    if (lower.contains('quỹ') ||
        lower.contains('góp') ||
        content.contains('🏦')) {
      return (
        accent: const Color(0xFF0284C7),
        headerBg: const Color(0xFFF0F9FF),
        icon: Icons.account_balance_wallet_rounded,
        title: 'Quỹ nhóm',
      );
    }
    if (lower.contains('nhắc nợ') || content.contains('💸')) {
      return (
        accent: const Color(0xFFD97706),
        headerBg: const Color(0xFFFFFBEB),
        icon: Icons.notifications_active_rounded,
        title: 'Nhắc thanh toán',
      );
    }
    if (lower.contains('xén nợ') ||
        lower.contains('số dư') ||
        lower.contains('chốt') ||
        content.contains('🧾')) {
      return (
        accent: const Color(0xFF4F46E5),
        headerBg: const Color(0xFFEEF2FF),
        icon: Icons.auto_fix_high_rounded,
        title: 'Tổng kết công nợ',
      );
    }
    return (
      accent: const Color(0xFF4F46E5),
      headerBg: const Color(0xFFEEF2FF),
      icon: Icons.auto_awesome_rounded,
      title: 'Hướng dẫn lệnh Bot',
    );
  }

  /// Màu và nhãn của thẻ theo loại do backend gửi (payload.kind).
  ({Color accent, Color headerBg, IconData icon, String title}) _botKindMeta(
    BotCardData card,
  ) {
    // Thẻ của Trợ lý cảnh báo tự động: ALERT_INFO / ALERT_WARN / ALERT_DANGER
    final alertMeta = alertKindMeta(card.kind);
    if (alertMeta != null) return alertMeta;
    switch (card.kind) {
      case 'CONFIRM':
        return (
          accent: const Color(0xFFD97706),
          headerBg: const Color(0xFFFFFBEB),
          icon: Icons.help_outline_rounded,
          title: 'Cần xác nhận',
        );
      case 'RESULT':
        return (
          accent: const Color(0xFF059669),
          headerBg: const Color(0xFFECFDF5),
          icon: Icons.check_circle_rounded,
          title: 'Đã thực hiện',
        );
      case 'ERROR':
        return (
          accent: const Color(0xFFE11D48),
          headerBg: const Color(0xFFFFF1F2),
          icon: Icons.error_outline_rounded,
          title: 'Cần kiểm tra lại',
        );
      case 'CHOICE':
        return (
          accent: const Color(0xFF0284C7),
          headerBg: const Color(0xFFF0F9FF),
          icon: Icons.people_alt_rounded,
          title: 'Chọn đúng người',
        );
      case 'HELP':
        return (
          accent: const Color(0xFF4F46E5),
          headerBg: const Color(0xFFEEF2FF),
          icon: Icons.auto_awesome_rounded,
          title: 'Hướng dẫn lệnh Bot',
        );
      default:
        return (
          accent: const Color(0xFF4F46E5),
          headerBg: const Color(0xFFEEF2FF),
          icon: Icons.auto_fix_high_rounded,
          title: 'SplitDebt Bot',
        );
    }
  }

  /// Thẻ xác nhận đã được xử lý thì đổi tiêu đề/màu theo trạng thái,
  /// để không còn hiện "Cần xác nhận" sau khi đã bấm.
  ({Color accent, Color headerBg, IconData icon, String title})?
      _botResolvedMeta(BotCardData card, BotAction? action) {
    if (card.kind != 'CONFIRM' || action == null) return null;
    switch (action.effectiveStatus(_now())) {
      case 'CONFIRMED':
        return (
          accent: const Color(0xFF059669),
          headerBg: const Color(0xFFECFDF5),
          icon: Icons.check_circle_rounded,
          title: 'Đã xác nhận',
        );
      case 'FAILED':
        return (
          accent: const Color(0xFFE11D48),
          headerBg: const Color(0xFFFFF1F2),
          icon: Icons.error_outline_rounded,
          title: 'Không thực hiện được',
        );
      case 'CANCELLED':
      case 'EXPIRED':
      case 'UNDONE':
        return (
          accent: AppColors.n600,
          headerBg: const Color(0xFFF4F4F5),
          icon: Icons.block_rounded,
          title: action.effectiveStatus(_now()) == 'UNDONE'
              ? 'Đã hoàn tác'
              : action.effectiveStatus(_now()) == 'CANCELLED'
                  ? 'Đã hủy'
                  : 'Đã hết hạn',
        );
      default:
        return null;
    }
  }

  Future<void> _runBotAction(
    ChatMessage message,
    int actionId,
    BotActionVerb verb,
  ) async {
    if (_busyActions.contains(actionId) || message.id == null) return;
    _markActivity();
    setState(() => _busyActions.add(actionId));
    try {
      final action = await ref
          .read(botActionRepositoryProvider)
          .run(_groupId, actionId, verb);
      if (!mounted) return;
      ref
          .read(chatNotifierProvider(_groupId).notifier)
          .applyBotAction(message.id!, action);
      // Bot gửi thêm thẻ kết quả → lấy về ngay
      unawaited(
          ref.read(chatNotifierProvider(_groupId).notifier).refreshNewer());
    } catch (e) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(botActionErrorMessage(e))),
      );
      unawaited(
          ref.read(chatNotifierProvider(_groupId).notifier).refreshNewer());
    } finally {
      if (mounted) setState(() => _busyActions.remove(actionId));
    }
  }

  /// Hàng nút / trạng thái ở cuối thẻ bot.
  Widget? _buildBotCardActions(
    ChatMessage message,
    BotCardData card,
    Color accent,
  ) {
    final now = _now();
    if (isAlertKind(card.kind) && card.options.isNotEmpty) {
      // Nút trên thẻ cảnh báo mở màn hình trong app (app://...), không gửi lệnh bot.
      return AlertCardButtons(
        card: card,
        accent: accent,
        onOpen: (command) {
          if (isAppLink(command)) {
            openAppLink(Navigator.of(context), command);
          } else {
            _sendBotCommand(command);
          }
        },
      );
    }
    if (card.kind == 'CHOICE' && card.options.isNotEmpty) {
      return Wrap(
        spacing: 6,
        runSpacing: 6,
        children: [
          for (final o in card.options)
            OutlinedButton(
              key: ValueKey('bot-option-${o.label}'),
              style: OutlinedButton.styleFrom(
                foregroundColor: accent,
                side: BorderSide(color: accent.withValues(alpha: 0.5)),
                visualDensity: VisualDensity.compact,
              ),
              onPressed: () => _sendBotCommand(o.command),
              child: Text(o.label),
            ),
        ],
      );
    }

    final action = message.botAction;
    if (action == null) return null;
    final busy = _busyActions.contains(action.id);

    if (action.isPendingFor(_currentUserId, now)) {
      return Row(
        children: [
          Expanded(
            child: FilledButton(
              key: const ValueKey('bot-confirm'),
              style: FilledButton.styleFrom(
                backgroundColor: accent,
                visualDensity: VisualDensity.compact,
              ),
              onPressed: busy
                  ? null
                  : () =>
                      _runBotAction(message, action.id, BotActionVerb.confirm),
              child: busy
                  ? const SizedBox(
                      width: 16,
                      height: 16,
                      child: CircularProgressIndicator(
                          strokeWidth: 2, color: Colors.white),
                    )
                  : const Text('Xác nhận'),
            ),
          ),
          const SizedBox(width: 8),
          Expanded(
            child: OutlinedButton(
              key: const ValueKey('bot-cancel'),
              style: OutlinedButton.styleFrom(
                foregroundColor: AppColors.n600,
                visualDensity: VisualDensity.compact,
              ),
              onPressed: busy
                  ? null
                  : () =>
                      _runBotAction(message, action.id, BotActionVerb.cancel),
              child: const Text('Hủy'),
            ),
          ),
        ],
      );
    }

    if (action.canUndoFor(_currentUserId, now)) {
      // Tiêu đề thẻ đã ghi "Đã xác nhận", ở đây chỉ cần nút Hoàn tác.
      return Align(
        alignment: Alignment.centerRight,
        child: TextButton.icon(
          key: const ValueKey('bot-undo'),
          onPressed: busy
              ? null
              : () => _runBotAction(message, action.id, BotActionVerb.undo),
          icon: const Icon(Icons.undo_rounded, size: 16),
          label: const Text('Hoàn tác'),
        ),
      );
    }

    // Các trạng thái đã xử lý xong đã hiện ở tiêu đề thẻ (_botResolvedMeta).
    if (action.effectiveStatus(now) != 'PENDING') {
      final err = action.errorMessage;
      if (action.effectiveStatus(now) == 'FAILED' &&
          err != null &&
          err.isNotEmpty) {
        return Text(
          err,
          style: const TextStyle(fontSize: 12.5, color: Color(0xFFE11D48)),
        );
      }
      return null;
    }
    return Align(
      alignment: Alignment.centerLeft,
      child: _botStatusChip(
          'Đang chờ người gõ lệnh xác nhận', const Color(0xFFD97706)),
    );
  }

  Widget _botStatusChip(String label, Color color) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.1),
        borderRadius: BorderRadius.circular(999),
      ),
      child: Text(
        label,
        style: TextStyle(
          fontSize: 11.5,
          fontWeight: FontWeight.w600,
          color: color,
        ),
      ),
    );
  }

  List<String> _cleanBotLines(String rawContent) {
    final lines = rawContent.split('\n');
    if (lines.isEmpty) return const [];
    final first = lines.first.trim();
    final startIdx =
        (first.startsWith('🤖') || first.startsWith('[SplitDebt')) ? 1 : 0;
    final trimmed = lines.sublist(startIdx);
    while (trimmed.isNotEmpty && trimmed.first.trim().isEmpty) {
      trimmed.removeAt(0);
    }
    while (trimmed.isNotEmpty && trimmed.last.trim().isEmpty) {
      trimmed.removeLast();
    }
    return trimmed;
  }

  Widget _buildBotLine(String line, Color accent) {
    final trimmed = line.trim();
    if (trimmed.isEmpty) {
      return const SizedBox(height: 6);
    }

    final isBullet = trimmed.startsWith('•') || trimmed.startsWith('- ');
    final textBody =
        isBullet ? trimmed.replaceFirst(RegExp(r'^[•\-]\s*'), '') : trimmed;

    Widget contentWidget;
    final colonIdx = textBody.indexOf(':');
    if (textBody.startsWith('/')) {
      final spaceIdx = textBody.indexOf(' ');
      if (spaceIdx > 0) {
        final cmdPart = textBody.substring(0, spaceIdx);
        final restPart = textBody.substring(spaceIdx);
        contentWidget = RichText(
          text: TextSpan(
            style: const TextStyle(
              fontSize: 13.5,
              height: 1.4,
              color: AppColors.n800,
            ),
            children: [
              TextSpan(
                text: cmdPart,
                style: TextStyle(
                  fontWeight: FontWeight.w700,
                  color: accent,
                ),
              ),
              TextSpan(text: restPart),
            ],
          ),
        );
      } else {
        contentWidget = Text(
          textBody,
          style: TextStyle(
            fontSize: 13.5,
            height: 1.4,
            fontWeight: FontWeight.w700,
            color: accent,
          ),
        );
      }
    } else if (colonIdx > 0 && colonIdx < 28 && !textBody.startsWith('http')) {
      final label = textBody.substring(0, colonIdx + 1);
      final value = textBody.substring(colonIdx + 1).trimLeft();
      contentWidget = RichText(
        text: TextSpan(
          style: const TextStyle(
            fontSize: 13.5,
            height: 1.4,
            color: AppColors.n600,
          ),
          children: [
            TextSpan(text: '$label '),
            TextSpan(
              text: value,
              style: const TextStyle(
                fontWeight: FontWeight.w600,
                color: AppColors.n900,
              ),
            ),
          ],
        ),
      );
    } else {
      contentWidget = Text(
        textBody,
        style: TextStyle(
          fontSize: 13.5,
          height: 1.4,
          fontWeight: isBullet ? FontWeight.w400 : FontWeight.w500,
          color: AppColors.n900,
        ),
      );
    }

    if (!isBullet) {
      return Padding(
        padding: const EdgeInsets.only(bottom: 3),
        child: contentWidget,
      );
    }

    return Padding(
      padding: const EdgeInsets.only(bottom: 4),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(
            width: 5,
            height: 5,
            margin: const EdgeInsets.only(top: 7, right: 8),
            decoration: BoxDecoration(
              color: accent.withValues(alpha: 0.75),
              shape: BoxShape.circle,
            ),
          ),
          Expanded(child: contentWidget),
        ],
      ),
    );
  }

  Widget _buildBotMessageCard(
    BuildContext context,
    ChatMessage message,
    String timeStr,
  ) {
    final card = message.botCard;
    final meta = card != null
        ? _botResolvedMeta(card, message.botAction) ?? _botKindMeta(card)
        : _botCardMeta(message.content);
    // Thẻ mới: dòng đầu là tiêu đề của thẻ; tin bot kiểu cũ: tách từ nội dung chữ.
    final bodyLines = card != null
        ? <String>[card.title, ...card.lines]
        : _cleanBotLines(message.content);
    final actions =
        card != null ? _buildBotCardActions(message, card, meta.accent) : null;

    return Container(
      constraints: BoxConstraints(
        maxWidth: MediaQuery.of(context).size.width * 0.80,
      ),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: const BorderRadius.only(
          topLeft: Radius.circular(18),
          topRight: Radius.circular(18),
          bottomLeft: Radius.circular(4),
          bottomRight: Radius.circular(18),
        ),
        border: Border.all(
          color: meta.accent.withValues(alpha: 0.22),
          width: 1,
        ),
        boxShadow: [
          BoxShadow(
            color: meta.accent.withValues(alpha: 0.06),
            blurRadius: 10,
            offset: const Offset(0, 3),
          ),
        ],
      ),
      clipBehavior: Clip.antiAlias,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(
            width: double.infinity,
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
            decoration: BoxDecoration(
              color: meta.headerBg,
              border: Border(
                bottom: BorderSide(
                  color: meta.accent.withValues(alpha: 0.12),
                  width: 0.75,
                ),
              ),
            ),
            child: Row(
              children: [
                Icon(meta.icon, size: 16, color: meta.accent),
                const SizedBox(width: 7),
                Expanded(
                  child: Text(
                    meta.title,
                    style: TextStyle(
                      fontSize: 12.5,
                      fontWeight: FontWeight.w700,
                      color: meta.accent,
                      letterSpacing: 0.1,
                    ),
                  ),
                ),
              ],
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(12, 10, 12, 8),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                if (bodyLines.isEmpty)
                  Text(
                    message.content,
                    style: const TextStyle(
                      fontSize: 13.5,
                      height: 1.4,
                      color: AppColors.n900,
                    ),
                  )
                else
                  for (final line in bodyLines)
                    _buildBotLine(line, meta.accent),
                if (actions != null) ...[
                  const SizedBox(height: 8),
                  actions,
                ],
                const SizedBox(height: 4),
                Align(
                  alignment: Alignment.centerRight,
                  child: Text(
                    timeStr,
                    style: const TextStyle(
                      fontSize: 10.5,
                      color: AppColors.n400,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Future<void> _sendBotCommand(String command) async {
    _markActivity();
    await ref.read(chatNotifierProvider(_groupId).notifier).send(command);
    Future<void>.delayed(const Duration(milliseconds: 350), () {
      if (mounted) {
        ref.read(chatNotifierProvider(_groupId).notifier).refreshNewer();
      }
    });
    if (command.toLowerCase().startsWith('@bot')) {
      Future<void>.delayed(const Duration(milliseconds: 1400), () {
        if (mounted) {
          ref.read(chatNotifierProvider(_groupId).notifier).refreshNewer();
        }
      });
    }
  }

  Future<void> _openBotSheet(Future<String?> Function(BuildContext) opener) async {
    final cmd = await opener(context);
    if (cmd != null && cmd.trim().isNotEmpty && mounted) {
      await _sendBotCommand(cmd.trim());
    }
  }

  /// Mở form có sẵn hoặc gửi/điền lệnh tuỳ loại lệnh.
  Future<void> _runCommandSpec(BotCommandSpec spec) async {
    final sheet = spec.sheet;
    if (sheet != null) {
      _textController.clear();
      setState(() {});
      final opener = switch (sheet) {
        BotSheet.expense => showBotExpenseSheet,
        BotSheet.order => showBotOrderSheet,
        BotSheet.fund => showBotFundSheet,
        BotSheet.vote => showBotVoteSheet,
        BotSheet.ai => showBotAiAssistantSheet,
      };
      await _openBotSheet(opener);
      return;
    }
    if (spec.sendDirectly) {
      _textController.clear();
      setState(() {});
      await _sendBotCommand(spec.name);
      return;
    }
    // Lệnh cần gõ thêm nội dung nhưng chưa có form: điền sẵn tên lệnh.
    final text = '${spec.name} ';
    _textController.value = TextEditingValue(
      text: text,
      selection: TextSelection.collapsed(offset: text.length),
    );
    setState(() {});
    _inputFocus.requestFocus();
  }

  Future<void> _openCommandPalette() async {
    final spec = await showBotCommandPalette(context);
    if (spec != null && mounted) await _runCommandSpec(spec);
  }

  /// Phần nằm ngay trên ô nhập: gợi ý lệnh khi gõ "/", dòng mẫu cú pháp,
  /// hoặc dải nút lệnh hay dùng khi ô nhập trống.
  List<Widget> _buildCommandAssist() {
    final text = _textController.text;
    final suggestions = suggestBotCommands(text);
    if (suggestions.isNotEmpty) {
      return [
        BotCommandSuggestions(
          commands: suggestions,
          onSelected: _runCommandSpec,
        ),
      ];
    }
    final typing = typingBotCommand(text);
    if (typing != null) {
      return [BotCommandSyntaxHint(spec: typing)];
    }
    return [_buildBotQuickCommands()];
  }

  Widget _buildBotQuickCommands() {
    final commands = <(String label, IconData icon, bool isPrimary, VoidCallback onTap)>[
      ('Hỏi AI', Icons.auto_awesome, true, () => _runCommandSpec(botAiCommand)),
      ('Chia tiền', Icons.receipt_long_rounded, true, () => _openBotSheet(showBotExpenseSheet)),
      ('Số dư', Icons.pie_chart_outline_rounded, false, () => _sendBotCommand('/sodu')),
      ('Xén nợ', Icons.auto_fix_high_rounded, false, () => _sendBotCommand('/chot')),
      ('Tất cả lệnh', Icons.grid_view_rounded, false, _openCommandPalette),
    ];
    return Container(
      width: double.infinity,
      decoration: BoxDecoration(
        color: Colors.white,
        border: Border(
          top: BorderSide(
            color: Colors.black.withValues(alpha: 0.06),
            width: 0.5,
          ),
        ),
      ),
      padding: const EdgeInsets.fromLTRB(10, 8, 10, 4),
      child: SingleChildScrollView(
        scrollDirection: Axis.horizontal,
        child: Row(
          children: [
            for (final (label, icon, isPrimary, onTap) in commands)
              Padding(
                padding: const EdgeInsets.only(right: 8),
                child: Material(
                  color: isPrimary
                      ? AppColors.primary.withValues(alpha: 0.09)
                      : const Color(0xFFF3F4F6),
                  borderRadius: BorderRadius.circular(18),
                  child: InkWell(
                    borderRadius: BorderRadius.circular(18),
                    onTap: onTap,
                    child: Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 11,
                        vertical: 6,
                      ),
                      decoration: BoxDecoration(
                        borderRadius: BorderRadius.circular(18),
                        border: Border.all(
                          color: isPrimary
                              ? AppColors.primary.withValues(alpha: 0.28)
                              : Colors.black.withValues(alpha: 0.06),
                          width: 0.8,
                        ),
                      ),
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Icon(
                            icon,
                            size: 14,
                            color:
                                isPrimary ? AppColors.primary : AppColors.n600,
                          ),
                          const SizedBox(width: 5),
                          Text(
                            label,
                            style: TextStyle(
                              fontSize: 12,
                              fontWeight: FontWeight.w600,
                              color: isPrimary
                                  ? AppColors.primary
                                  : AppColors.n800,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
          ],
        ),
      ),
    );
  }

  Widget _buildInputBar() {
    final canSend = _textController.text.trim().isNotEmpty;

    return Container(
      decoration: BoxDecoration(
        color: Colors.white,
        border: Border(
          top: BorderSide(
            color: Colors.black.withValues(alpha: 0.08),
            width: 0.5,
          ),
        ),
      ),
      padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          Container(
            width: 36,
            height: 36,
            margin: const EdgeInsets.only(right: 8),
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              color: AppColors.primary.withValues(alpha: 0.09),
            ),
            child: IconButton(
              key: const ValueKey('bot-palette-button'),
              tooltip: context.tr('Lệnh của bot', 'Bot commands'),
              padding: EdgeInsets.zero,
              icon: const Icon(
                Icons.bolt_rounded,
                size: 20,
                color: AppColors.primary,
              ),
              onPressed: _openCommandPalette,
            ),
          ),
          Expanded(
            child: Container(
              constraints: const BoxConstraints(maxHeight: 120),
              decoration: BoxDecoration(
                color: const Color(0xFFE9E9EB), // iOS search / input gray
                borderRadius: BorderRadius.circular(20),
              ),
              padding: const EdgeInsets.symmetric(horizontal: 14),
              child: TextField(
                controller: _textController,
                focusNode: _inputFocus,
                minLines: 1,
                maxLines: 5,
                maxLength: 2000,
                buildCounter: (
                  context, {
                  required currentLength,
                  required isFocused,
                  required maxLength,
                }) {
                  if (maxLength == null) return null;
                  final remaining = maxLength - currentLength;
                  if (remaining >= 200) return null;
                  return Text(
                    '$currentLength/$maxLength',
                    style: TextStyle(
                      fontSize: 11,
                      color: remaining <= 20 ? AppColors.error : AppColors.n500,
                    ),
                  );
                },
                textCapitalization: TextCapitalization.sentences,
                onChanged: (_) => setState(() {}),
                decoration: InputDecoration(
                  hintText: context.tr(
                    'Nhắn tin hoặc gõ / để gọi bot',
                    'Message, or type / for bot commands',
                  ),
                  hintStyle: const TextStyle(
                    fontSize: 15,
                    color: AppColors.n500,
                  ),
                  border: InputBorder.none,
                  isDense: true,
                  contentPadding: EdgeInsets.symmetric(vertical: 8),
                ),
              ),
            ),
          ),
          const SizedBox(width: 8),
          Container(
            width: 36,
            height: 36,
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              color: canSend ? AppColors.primary : AppColors.n200,
            ),
            child: IconButton(
              padding: EdgeInsets.zero,
              icon: Icon(
                Icons.send_rounded,
                size: 18,
                color: canSend ? Colors.white : AppColors.n400,
              ),
              onPressed: canSend ? _handleSend : null,
            ),
          ),
        ],
      ),
    );
  }
}
