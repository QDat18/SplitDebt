import 'dart:async';

import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:flutter/foundation.dart';

import '../../core/network/dio_client.dart';
import '../../data/repositories/auth_repository.dart';

class NotificationBadgeCounts {
  final int total;
  final int home;
  final int groups;
  final int history;
  final int profile;

  const NotificationBadgeCounts({
    this.total = 0,
    this.home = 0,
    this.groups = 0,
    this.history = 0,
    this.profile = 0,
  });

  static const empty = NotificationBadgeCounts();

  List<int> toNavList() => [home, groups, history, profile];

  static NotificationBadgeCounts fromNotifications(
    List<Map<String, dynamic>> items,
  ) {
    int total = 0;
    int home = 0;
    int groups = 0;
    int history = 0;

    for (final item in items) {
      if (item['isRead'] == true) continue;
      total++;
      final type = item['type']?.toString().toUpperCase() ?? '';
      if (_groupTypes.contains(type)) {
        groups++;
      } else if (_historyTypes.contains(type)) {
        history++;
      } else {
        home++;
      }
    }

    return NotificationBadgeCounts(
      total: total,
      home: home,
      groups: groups,
      history: history,
    );
  }

  static const _groupTypes = {
    'GROUP_BOARD_POST',
    'GROUP_MESSAGE',
    'GROUP_MEMBER_JOINED',
    'GROUP_ORDER_CREATED',
    'RECURRING_EXPENSE_CREATED',
    'EXPENSE_CREATED',
    'EXPENSE_UPDATED',
  };

  static const _historyTypes = {
    'SETTLEMENT_REQUEST',
    'SETTLEMENT_PAID',
    'SETTLEMENT_CONFIRMED',
    'SETTLEMENT_NUDGE',
  };
}

class NotificationBadgeStore {
  NotificationBadgeStore._();

  static final NotificationBadgeStore instance = NotificationBadgeStore._();

  final ValueNotifier<NotificationBadgeCounts> counts =
      ValueNotifier<NotificationBadgeCounts>(NotificationBadgeCounts.empty);

  StreamSubscription<RemoteMessage>? _fcmSub;
  bool _started = false;

  void startListening() {
    if (_started) return;
    _started = true;
    try {
      _fcmSub = FirebaseMessaging.onMessage.listen((_) => refresh());
    } catch (_) {
      // Ignore in test/headless environments without Firebase initialized
    }
    refresh();
  }

  void updateFromItems(List<Map<String, dynamic>> items) {
    counts.value = NotificationBadgeCounts.fromNotifications(items);
  }

  Future<void> refresh() async {
    try {
      final userId = await AuthRepository().getCurrentUserId();
      final res = await dioClient
          .get('/notifications', queryParameters: {'userId': userId});
      final raw = res.data['data'] as List? ?? const [];
      final items = raw.map((e) => Map<String, dynamic>.from(e)).toList();
      updateFromItems(items);
    } catch (_) {
      // Keep last known badge counts on transient network errors
    }
  }

  void stop() {
    _fcmSub?.cancel();
    _fcmSub = null;
    _started = false;
  }
}

