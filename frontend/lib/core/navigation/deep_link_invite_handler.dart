// Trách nhiệm file: Lắng nghe deep link mời vào nhóm (splitdebt://join/<mã>) và điều hướng thẳng vào nhóm.

import 'dart:async';

import 'package:app_links/app_links.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../features/groups/models/group_model.dart';
import '../../features/groups/providers/group_provider.dart';
import '../../features/groups/screens/group_detail_screen.dart';
import '../app/app_keys.dart';
import '../theme/app_colors.dart';
import '../utils/invite_code_parser.dart';
import '../widgets/motion_kit.dart';

/// Trích xuất mã mời từ URI deep link nếu hợp lệ (`splitdebt://join/<code>`
/// hoặc `https://splitdebt.app/join/<code>`), ngược lại trả về null.
String? extractInviteCodeFromUri(Uri uri) {
  final isCustomScheme = uri.scheme == 'splitdebt' && uri.host == 'join';
  final isWebJoin =
      (uri.scheme == 'https' || uri.scheme == 'http') &&
      uri.pathSegments.contains('join');
  if (!isCustomScheme && !isWebJoin) return null;

  final code = InviteCodeParser.parse(uri.toString());
  if (code.isEmpty || code == 'join') return null;
  return code;
}

class DeepLinkInviteHandler {
  DeepLinkInviteHandler._();

  static final DeepLinkInviteHandler instance = DeepLinkInviteHandler._();

  final AppLinks _appLinks = AppLinks();
  StreamSubscription<Uri>? _sub;
  WidgetRef? _ref;
  String? _pendingCode;
  bool _initialized = false;
  bool _processing = false;

  /// Bắt đầu lắng nghe deep link khi app khởi động (an toàn khi gọi nhiều lần).
  Future<void> initialize() async {
    if (_initialized || kIsWeb) return;
    _initialized = true;

    try {
      final initialUri = await _appLinks.getInitialLink();
      if (initialUri != null) {
        _handleUri(initialUri);
      }
    } catch (e) {
      debugPrint('DeepLink getInitialLink skipped: $e');
    }

    _sub = _appLinks.uriLinkStream.listen(
      _handleUri,
      onError: (Object e) => debugPrint('DeepLink stream error: $e'),
    );
  }

  /// Gắn ref sau khi người dùng đã vào MainLayoutScreen (đã đăng nhập).
  void attach(WidgetRef ref) {
    _ref = ref;
    unawaited(_consumePendingIfReady());
  }

  void detach() {
    _ref = null;
  }

  void _handleUri(Uri uri) {
    final code = extractInviteCodeFromUri(uri);
    if (code == null) return;
    _pendingCode = code;
    unawaited(_consumePendingIfReady());
  }

  Future<void> _consumePendingIfReady() async {
    final ref = _ref;
    final code = _pendingCode;
    if (ref == null || code == null || _processing) return;

    _processing = true;
    _pendingCode = null;
    try {
      final existingGroups = ref.read(userGroupsProvider).valueOrNull ?? [];
      GroupModel? targetGroup;
      for (final g in existingGroups) {
        if ((g.inviteCode != null && g.inviteCode == code) || g.id == code) {
          targetGroup = g;
          break;
        }
      }

      if (targetGroup == null) {
        targetGroup = await ref
            .read(userGroupsProvider.notifier)
            .joinGroup(code);
        scaffoldMessengerKey.currentState?.showSnackBar(
          SnackBar(
            content: Text('Đã tham gia nhóm "${targetGroup.name}" thành công!'),
            backgroundColor: AppColors.success,
          ),
        );
      }

      final nav = navigatorKey.currentState;
      if (nav != null) {
        await nav.push(fintechRoute(GroupDetailScreen(group: targetGroup)));
      }
    } catch (e) {
      final msg = e
          .toString()
          .replaceAll('Exception: ', '')
          .replaceAll('DioException [bad response]: ', '');
      scaffoldMessengerKey.currentState?.showSnackBar(
        SnackBar(
          content: Text('Không thể vào nhóm: $msg'),
          backgroundColor: AppColors.error,
        ),
      );
    } finally {
      _processing = false;
    }
  }

  Future<void> dispose() async {
    await _sub?.cancel();
    _sub = null;
    _initialized = false;
  }
}

