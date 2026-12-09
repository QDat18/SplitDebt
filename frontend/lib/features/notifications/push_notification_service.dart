// Trách nhiệm file: Xử lý phần push notification service của luồng thông báo và Firebase Messaging.

import 'dart:async';
import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import '../../core/app/app_keys.dart';
import '../../core/constants/app_constants.dart';
import '../../core/network/dio_client.dart';
import '../../core/theme/app_colors.dart';
import '../alerts/alert_links.dart';
import '../chat/active_chat.dart';
import '../chat/group_chat_screen.dart';
import '../groups/models/group_model.dart';
import '../groups/screens/group_detail_screen.dart';
import '../groups/screens/group_order_screen.dart';
import '../settlements/live_settlement_screen.dart';
import 'notification_rationale_sheet.dart';
import 'notification_repository.dart';

class PushNotificationService {
  PushNotificationService._();
  static final instance = PushNotificationService._();
  static String get _webVapidKey => AppConstants.fcmWebVapidKey;
  final _repository = NotificationRepository();
  StreamSubscription<RemoteMessage>? _messageSubscription;
  StreamSubscription<RemoteMessage>? _openedAppSubscription;
  StreamSubscription<String>? _tokenSubscription;
  int? _subscribedUserId;
  String? _registeredToken;
  ScaffoldMessengerState? Function()? scaffoldMessengerResolver;

  Future<void> initialize() async {
    if (!await FirebaseMessaging.instance.isSupported()) return;
    _messageSubscription ??=
        FirebaseMessaging.onMessage.listen(_handleForegroundMessage);
    _openedAppSubscription ??=
        FirebaseMessaging.onMessageOpenedApp.listen(_handleNotificationOpen);
    _tokenSubscription ??=
        FirebaseMessaging.instance.onTokenRefresh.listen((token) async {
      try {
        await _register(token);
      } catch (error) {
        debugPrint('Không cập nhật được FCM token: $error');
      }
    }, onError: (Object error) => debugPrint('FCM token refresh: $error'));
  }

  Future<AuthorizationStatus> currentStatus() async {
    try {
      if (!await FirebaseMessaging.instance.isSupported()) {
        return AuthorizationStatus.notDetermined;
      }
      final settings =
          await FirebaseMessaging.instance.getNotificationSettings();
      return settings.authorizationStatus;
    } catch (_) {
      return AuthorizationStatus.notDetermined;
    }
  }

  Future<bool> requestPermissionWithRationale(BuildContext context) async {
    try {
      if (!await FirebaseMessaging.instance.isSupported()) return false;
      final status = await currentStatus();
      if (status == AuthorizationStatus.authorized) return true;
      if (!context.mounted) return false;
      final accepted = await NotificationRationaleSheet.show(context);
      if (!accepted) return false;
      final settings = await FirebaseMessaging.instance
          .requestPermission(alert: true, badge: true, sound: true);
      return settings.authorizationStatus == AuthorizationStatus.authorized ||
          settings.authorizationStatus == AuthorizationStatus.provisional;
    } catch (error) {
      debugPrint('Không xin được quyền thông báo: $error');
      return false;
    }
  }

  Future<String?> getToken() async {
    try {
      if (!await FirebaseMessaging.instance.isSupported()) return null;
      final settings =
          await FirebaseMessaging.instance.getNotificationSettings();
      if (settings.authorizationStatus == AuthorizationStatus.denied)
        return null;
      return await FirebaseMessaging.instance
          .getToken(vapidKey: kIsWeb ? _webVapidKey : null);
    } catch (error) {
      debugPrint('Không lấy được FCM token: $error');
      return null;
    }
  }

  Future<void> _register(String token) async {
    final userId = _subscribedUserId;
    if (userId == null || token.isEmpty) return;
    await _repository.registerFcmToken(
        userId: userId,
        token: token,
        platform: kIsWeb ? 'WEB' : defaultTargetPlatform.name.toUpperCase());
    _registeredToken = token;
  }

  Future<void> subscribeToUser(int userId) async {
    _subscribedUserId = userId;
    // Remove subscriptions left by older clients to avoid duplicate delivery.
    if (!kIsWeb) {
      try {
        await FirebaseMessaging.instance.unsubscribeFromTopic('user_$userId');
      } catch (error) {
        debugPrint('Không gỡ được topic FCM cũ: $error');
      }
    }
    final token = await getToken();
    if (token == null) {
      throw Exception(
          'Hãy cho phép Notifications của trang và dùng hồ sơ trình duyệt thường, sau đó thử lại.');
    }
    await _register(token);
  }

  Future<void> unsubscribeCurrentUser() async {
    _subscribedUserId = null;
    final token = _registeredToken;
    _registeredToken = null;
    try {
      if (token != null) await _repository.removeFcmToken(token: token);
    } finally {
      await FirebaseMessaging.instance.deleteToken();
    }
  }

  void bindMessenger(GlobalKey<ScaffoldMessengerState> key) {
    scaffoldMessengerResolver = () => key.currentState;
  }

  Future<void> dispose() async {
    await _messageSubscription?.cancel();
    await _openedAppSubscription?.cancel();
    await _tokenSubscription?.cancel();
    _messageSubscription = null;
    _openedAppSubscription = null;
    _tokenSubscription = null;
  }

  Future<void> handleInitialMessage() async {
    try {
      if (!await FirebaseMessaging.instance.isSupported()) return;
      final initial = await FirebaseMessaging.instance.getInitialMessage();
      if (initial != null) {
        await _handleNotificationOpen(initial);
      }
    } catch (_) {
      // Bỏ qua nếu Firebase chưa khởi tạo trong môi trường test
    }
  }

  Future<void> _handleNotificationOpen(RemoteMessage message) async {
    final nav = navigatorKey.currentState;
    if (nav == null) return;

    final type = message.data['type']?.toString();
    final groupId = int.tryParse(message.data['groupId']?.toString() ?? '');
    if (groupId == null) return;

    try {
      // Trợ lý cảnh báo tự động: GROUP_ALERT_* mở đúng màn hình liên quan.
      if (isAlertNotificationType(type)) {
        final link = alertLinkFromPush(Map<String, dynamic>.from(message.data));
        if (link != null) await openAppLink(nav, link);
        return;
      }
      switch (type) {
        case 'GROUP_ORDER_OPENED':
          final group = await _fetchGroupModel(groupId);
          nav.push(
            MaterialPageRoute(
              builder: (_) => GroupOrderScreen(
                groupId: groupId,
                groupName: group?.name ?? 'Đặt đơn nhóm',
              ),
            ),
          );
          break;
        case 'SETTLEMENT_NUDGE':
        case 'SETTLEMENT_REQUEST':
        case 'SETTLEMENT_PAID':
        case 'SETTLEMENT_CONFIRMED':
          nav.push(
            MaterialPageRoute(
              builder: (_) => GroupSettlementScreen(groupId: groupId),
            ),
          );
          break;
        case 'GROUP_MESSAGE':
          final group = await _fetchGroupModel(groupId);
          if (group != null) {
            nav.push(
              MaterialPageRoute(
                builder: (_) => GroupChatScreen(group: group),
              ),
            );
          }
          break;
        case 'GROUP_BOARD_POST':
          final group = await _fetchGroupModel(groupId);
          if (group != null) {
            nav.push(
              MaterialPageRoute(
                builder: (_) => GroupDetailScreen(
                  group: group,
                  initialTab: 1,
                ),
              ),
            );
          }
          break;
        case 'GROUP_MEMBER_JOINED':
        case 'RECURRING_EXPENSE_CREATED':
          final group = await _fetchGroupModel(groupId);
          if (group != null) {
            nav.push(
              MaterialPageRoute(
                builder: (_) => GroupDetailScreen(group: group),
              ),
            );
          }
          break;
      }
    } catch (e) {
      debugPrint('Deep-link notification warning: $e');
    }
  }

  Future<GroupModel?> _fetchGroupModel(int groupId) async {
    try {
      final res = await dioClient.get('/groups/$groupId');
      final raw = res.data;
      final data = raw is Map && raw['data'] is Map ? raw['data'] : raw;
      if (data is Map) {
        return GroupModel.fromJson(Map<String, dynamic>.from(data));
      }
    } catch (_) {}
    return null;
  }

  void _handleForegroundMessage(
    RemoteMessage message,
  ) {
    if (message.notification == null && message.data['title'] == null) {
      return;
    }

    final String title = message.notification?.title ??
        message.data['title']?.toString() ??
        'SplitDebt';

    final String body = message.notification?.body ??
        message.data['body']?.toString() ??
        'Bạn có thông báo mới';

    debugPrint(
      'FCM foreground: $title - $body',
    );

    debugPrint(
      'FCM messageId: ${message.messageId}',
    );

    debugPrint(
      'FCM data: ${message.data}',
    );

    final String? type = message.data['type']?.toString();

    if (type == 'GROUP_MESSAGE' &&
        ActiveChat.groupId != null &&
        message.data['groupId']?.toString() == '${ActiveChat.groupId}') {
      return;
    }

    final Color bgColor = switch (type) {
      'GROUP_MESSAGE' => AppColors.primary,
      'SETTLEMENT_CONFIRMED' => AppColors.success, // xanh lá đậm
      'SETTLEMENT_PAID' => AppColors.warning, // cam
      'SETTLEMENT_REQUEST' => AppColors.p500, // tím
      'GROUP_ALERT_ANOMALOUS_EXPENSE' => AppColors.error,
      'GROUP_ALERT_BUDGET' => AppColors.warning,
      'GROUP_ALERT_FUND_LOW' => AppColors.warning,
      _ => AppColors.p700, // tím đậm mặc định
    };

    final IconData icon = switch (type) {
      'GROUP_MESSAGE' => Icons.chat_bubble_outline_rounded,
      'SETTLEMENT_CONFIRMED' => Icons.check_circle_rounded,
      'SETTLEMENT_PAID' => Icons.move_to_inbox_rounded,
      'SETTLEMENT_REQUEST' => Icons.payment_rounded,
      'GROUP_ALERT_ANOMALOUS_EXPENSE' => Icons.report_rounded,
      'GROUP_ALERT_BUDGET' => Icons.account_balance_wallet_outlined,
      'GROUP_ALERT_FUND_LOW' => Icons.savings_outlined,
      'GROUP_ALERT_WEEKLY_SUMMARY' => Icons.insights_rounded,
      'GROUP_ALERT_OVERDUE_DEBT' => Icons.schedule_rounded,
      'GROUP_ALERT_PENDING_CONFIRMATION' => Icons.hourglass_bottom_rounded,
      _ => Icons.notifications_active_rounded,
    };

    final ScaffoldMessengerState? messenger = scaffoldMessengerResolver?.call();

    if (messenger == null) {
      debugPrint('FCM: ScaffoldMessenger chưa sẵn sàng.');
      return;
    }

    messenger
      ..hideCurrentSnackBar()
      ..showSnackBar(
        SnackBar(
          content: Row(
            children: [
              Icon(icon, color: Colors.white, size: 20),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      title,
                      style: const TextStyle(
                        color: Colors.white,
                        fontWeight: FontWeight.w700,
                        fontSize: 14,
                      ),
                    ),
                    Text(
                      body,
                      style: const TextStyle(
                        color: Colors.white70,
                        fontSize: 12,
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
          backgroundColor: bgColor,
          behavior: SnackBarBehavior.floating,
          margin: const EdgeInsets.only(bottom: 100, left: 16, right: 16),
          duration: const Duration(seconds: 6),
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(16),
          ),
        ),
      );
  }
}
