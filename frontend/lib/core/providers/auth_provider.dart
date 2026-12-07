// Trách nhiệm file: Quản lý trạng thái đăng nhập và phát trạng thái đó cho giao diện.

import 'dart:async';
import 'package:firebase_auth/firebase_auth.dart';
import 'package:firebase_core/firebase_core.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:google_sign_in/google_sign_in.dart';

import '../app/app_keys.dart';
import '../storage/token_storage.dart';
import '../../data/repositories/auth_repository.dart';
import '../../features/legal/legal_texts.dart';
import '../../features/notifications/push_notification_service.dart';

enum AuthState { loading, authenticated, unauthenticated }

final authRepositoryProvider = Provider<AuthRepository>((ref) {
  return AuthRepository();
});

class AuthNotifier extends StateNotifier<AsyncValue<AuthState>> {
  final AuthRepository _authRepository;

  AuthNotifier(this._authRepository)
      : super(const AsyncValue.data(AuthState.loading)) {
    checkToken();
  }

  /// Kiểm tra token đã lưu trong máy
  Future<bool> checkToken() async {
    final token = await tokenStorage.getToken();
    if (token != null && token.isNotEmpty) {
      state = const AsyncValue.data(AuthState.authenticated);
      return true;
    } else {
      state = const AsyncValue.data(AuthState.unauthenticated);
      return false;
    }
  }

  /// Đăng nhập: Lưu JWT và nhảy màn hình ngay lập tức, FCM chạy ngầm
  Future<bool> login(String email, String password) async {
    state = const AsyncValue.loading();
    try {
      final token = await _authRepository.login(email, password);
      await tokenStorage.saveToken(token);
      state = const AsyncValue.data(AuthState.authenticated);

      // Kích hoạt FCM chạy ngầm ở background, không block UI
      unawaited(_initFcmInBackground());

      return true;
    } catch (e, st) {
      state = AsyncValue.error(e, st);
      return false;
    }
  }

  /// Đăng nhập bằng tài khoản Google qua Firebase Auth -> đổi lấy JWT của SplitDebt
  Future<bool> loginWithGoogle() async {
    state = const AsyncValue.loading();
    try {
      if (Firebase.apps.isEmpty) {
        throw Exception('Firebase chưa được cấu hình trên thiết bị này');
      }

      UserCredential userCred;
      if (kIsWeb) {
        userCred = await FirebaseAuth.instance
            .signInWithPopup(GoogleAuthProvider());
      } else {
        final isIos = defaultTargetPlatform == TargetPlatform.iOS;
        final iosClientId = isIos ? Firebase.app().options.iosClientId : null;
        if (isIos && (iosClientId == null || iosClientId.trim().isEmpty)) {
          throw Exception(
            'Thiếu FIREBASE_IOS_CLIENT_ID để đăng nhập Google trên iOS.',
          );
        }
        final googleSignIn = GoogleSignIn(
          clientId: isIos ? iosClientId?.trim() : null,
        );
        final googleUser = await googleSignIn.signIn();
        if (googleUser == null) {
          state = const AsyncValue.data(AuthState.unauthenticated);
          return false;
        }
        final googleAuth = await googleUser.authentication;
        final credential = GoogleAuthProvider.credential(
          accessToken: googleAuth.accessToken,
          idToken: googleAuth.idToken,
        );
        userCred = await FirebaseAuth.instance.signInWithCredential(credential);
      }

      final idToken = await userCred.user?.getIdToken();
      if (idToken == null || idToken.isEmpty) {
        throw Exception('Không lấy được token xác thực từ Google');
      }

      final jwt = await _authRepository.loginWithGoogle(idToken);
      await tokenStorage.saveToken(jwt);
      state = const AsyncValue.data(AuthState.authenticated);
      unawaited(_initFcmInBackground());
      return true;
    } on PlatformException catch (e, st) {
      state = AsyncValue.error(
        Exception(
          'Đăng nhập Google thất bại (${e.code}). Kiểm tra bật Google Sign-In & SHA-1 trên Firebase.',
        ),
        st,
      );
      return false;
    } catch (e, st) {
      state = AsyncValue.error(e, st);
      return false;
    }
  }

  /// Khởi tạo FCM và đăng ký nhận tin ở background (không chặn đăng nhập)
  Future<void> _initFcmInBackground() async {
    try {
      await PushNotificationService.instance.initialize();
      PushNotificationService.instance.bindMessenger(scaffoldMessengerKey);
      final int userId = await _authRepository.getCurrentUserId();
      await PushNotificationService.instance.subscribeToUser(userId);
      debugPrint(
          'FCM background init & subscribe successful for user: $userId');
    } catch (fcmError) {
      debugPrint('FCM background init warning (non-fatal): $fcmError');
    }
  }

  /// Đăng ký tài khoản
  Future<bool> register(
    String fullName,
    String email,
    String password, {
    String termsVersion = kTermsVersion,
    String privacyVersion = kPrivacyVersion,
    bool ageConfirmed = true,
  }) async {
    state = const AsyncValue.loading();
    try {
      await _authRepository.register(
        fullName,
        email,
        password,
        termsVersion: termsVersion,
        privacyVersion: privacyVersion,
        ageConfirmed: ageConfirmed,
      );
      state = const AsyncValue.data(AuthState.unauthenticated);
      return true;
    } catch (e, st) {
      state = AsyncValue.error(e, st);
      return false;
    }
  }

  /// Đăng xuất
  Future<void> logout() async {
    try {
      await PushNotificationService.instance.unsubscribeCurrentUser();
    } catch (_) {
      // Bỏ qua nếu FCM cleanup lỗi
    }
    await tokenStorage.deleteToken();
    AuthRepository.clearCache();
    state = const AsyncValue.data(AuthState.unauthenticated);
  }
}

final authProvider =
    StateNotifierProvider<AuthNotifier, AsyncValue<AuthState>>((ref) {
  final authRepository = ref.watch(authRepositoryProvider);
  return AuthNotifier(authRepository);
});
