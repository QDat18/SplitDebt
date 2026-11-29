import 'dart:async';

import 'package:firebase_core/firebase_core.dart';
import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_dotenv/flutter_dotenv.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import 'core/app/app_keys.dart';
import 'core/app/mobile_app_frame.dart';
import 'core/localization/app_strings.dart';
import 'core/localization/locale_provider.dart';
import 'core/navigation/route_observer.dart';
import 'core/network/dio_client.dart';
import 'core/network/server_warmup.dart';
import 'core/theme/app_theme.dart';
import 'features/auth/splash_screen.dart';
import 'features/legal/reconsent_screen.dart';
import 'firebase_options.dart';

bool firebaseReady = false;

@pragma('vm:entry-point')
Future<void> firebaseMessagingBackgroundHandler(
  RemoteMessage message,
) async {
  try {
    await Firebase.initializeApp(
      options: DefaultFirebaseOptions.currentPlatform,
    );

    debugPrint(
      'FCM background message: ${message.messageId}',
    );
  } catch (e, stackTrace) {
    debugPrint('FCM background initialization error: $e');
    debugPrintStack(stackTrace: stackTrace);
  }
}

Future<void> initializeFirebase() async {
  try {
    if (Firebase.apps.isEmpty) {
      await Firebase.initializeApp(
        options: DefaultFirebaseOptions.currentPlatform,
      );
    }

    firebaseReady = true;

    debugPrint(
      'FIREBASE SUCCESS: '
      '${DefaultFirebaseOptions.currentPlatform.projectId}',
    );

    if (!kIsWeb) {
      FirebaseMessaging.onBackgroundMessage(
        firebaseMessagingBackgroundHandler,
      );
    }
  } catch (e, stackTrace) {
    firebaseReady = false;

    debugPrint('FIREBASE INITIALIZATION FAILED: $e');
    debugPrintStack(stackTrace: stackTrace);
  }
}

Future<void> initializeEnvironment() async {
  try {
    await dotenv.load(fileName: '.env');
    debugPrint('ENVIRONMENT LOADED SUCCESSFULLY');
  } catch (e, stackTrace) {
    debugPrint('ENVIRONMENT LOAD FAILED: $e');
    debugPrintStack(stackTrace: stackTrace);
  }
}

void configureErrorWidget() {
  ErrorWidget.builder = (FlutterErrorDetails details) {
    debugPrint('FLUTTER WIDGET ERROR: ${details.exception}');

    return Material(
      color: const Color(0xFFF2F2F7),
      child: SafeArea(
        child: Center(
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 24),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Container(
                  width: 56,
                  height: 56,
                  decoration: BoxDecoration(
                    color: const Color(0xFFFF9500).withValues(alpha: 0.15),
                    borderRadius: BorderRadius.circular(16),
                  ),
                  child: const Icon(
                    Icons.error_outline_rounded,
                    size: 32,
                    color: Color(0xFFFF9500),
                  ),
                ),
                const SizedBox(height: 16),
                const Text(
                  'Đã xảy ra lỗi',
                  style: TextStyle(
                    fontSize: 17,
                    fontWeight: FontWeight.w700,
                    color: Color(0xFF1C1C1E),
                  ),
                ),
                const SizedBox(height: 8),
                const Text(
                  'Vui lòng thử khởi động lại ứng dụng.',
                  textAlign: TextAlign.center,
                  style: TextStyle(
                    fontSize: 13,
                    color: Color(0xFF8E8E93),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  };
}

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();

  // Bắt lỗi Flutter.
  FlutterError.onError = (FlutterErrorDetails details) {
    FlutterError.presentError(details);
    debugPrint('FLUTTER ERROR: ${details.exception}');
    debugPrintStack(stackTrace: details.stack);
  };

  // Bắt lỗi bất đồng bộ ngoài Flutter.
  PlatformDispatcher.instance.onError = (error, stackTrace) {
    debugPrint('UNCAUGHT ASYNC ERROR: $error');
    debugPrintStack(stackTrace: stackTrace);
    return true;
  };

  configureErrorWidget();

  // Nạp biến môi trường.
  await initializeEnvironment();

  // Khởi tạo Firebase.
  await initializeFirebase();

  // Dựng giao diện trước.
  runApp(
    const ProviderScope(
      child: SplitDebtApp(),
    ),
  );

  // Khởi động kiểm tra server sau khi app đã chạy.
  WidgetsBinding.instance.addPostFrameCallback((_) {
    unawaited(
      warmUpServer(dioClient).catchError((Object error, StackTrace stackTrace) {
        debugPrint('SERVER WARMUP ERROR: $error');
        debugPrintStack(stackTrace: stackTrace);
      }),
    );
  });
}

class SplitDebtApp extends ConsumerWidget {
  const SplitDebtApp({
    super.key,
  });

  @override
  Widget build(
    BuildContext context,
    WidgetRef ref,
  ) {
    final locale = ref.watch(localeProvider);

    DioClient.onReconsentRequired ??= () {
      navigatorKey.currentState?.pushAndRemoveUntil(
        MaterialPageRoute(
          builder: (_) => const ReconsentScreen(),
        ),
        (route) => false,
      );
    };

    return AppLocaleScope(
      locale: locale,
      child: MaterialApp(
        title: 'SplitDebt',
        debugShowCheckedModeBanner: false,
        navigatorKey: navigatorKey,
        scaffoldMessengerKey: scaffoldMessengerKey,
        navigatorObservers: [appRouteObserver],
        theme: AppTheme.lightTheme,
        darkTheme: AppTheme.darkTheme,
        themeMode: ThemeMode.light,
        builder: (context, child) {
          return MobileAppFrame(
            child: child ?? const SizedBox.shrink(),
          );
        },
        home: const SplashScreen(),
      ),
    );
  }
}
