import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/network/dio_client.dart';

class UserPreferences {
  final bool notifyOnDebtReminder;
  final bool notifyOnSettlement;
  final bool notifyOnGroupMessage;

  /// Trợ lý cảnh báo tự động: ngân sách, chi bất thường, quỹ thấp, tổng kết tuần.
  final bool notifyOnGroupAlerts;

  const UserPreferences({
    this.notifyOnDebtReminder = true,
    this.notifyOnSettlement = true,
    this.notifyOnGroupMessage = true,
    this.notifyOnGroupAlerts = true,
  });

  UserPreferences copyWith({
    bool? notifyOnDebtReminder,
    bool? notifyOnSettlement,
    bool? notifyOnGroupMessage,
    bool? notifyOnGroupAlerts,
  }) {
    return UserPreferences(
      notifyOnDebtReminder: notifyOnDebtReminder ?? this.notifyOnDebtReminder,
      notifyOnSettlement: notifyOnSettlement ?? this.notifyOnSettlement,
      notifyOnGroupMessage: notifyOnGroupMessage ?? this.notifyOnGroupMessage,
      notifyOnGroupAlerts: notifyOnGroupAlerts ?? this.notifyOnGroupAlerts,
    );
  }

  factory UserPreferences.fromJson(Map<String, dynamic> json) {
    return UserPreferences(
      notifyOnDebtReminder: json['notifyOnDebtReminder'] as bool? ?? true,
      notifyOnSettlement: json['notifyOnSettlement'] as bool? ?? true,
      notifyOnGroupMessage: json['notifyOnGroupMessage'] as bool? ?? true,
      notifyOnGroupAlerts: json['notifyOnGroupAlerts'] as bool? ?? true,
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'notifyOnDebtReminder': notifyOnDebtReminder,
      'notifyOnSettlement': notifyOnSettlement,
      'notifyOnGroupMessage': notifyOnGroupMessage,
      'notifyOnGroupAlerts': notifyOnGroupAlerts,
    };
  }
}

abstract class UserPreferencesRepository {
  Future<UserPreferences> fetch();
  Future<UserPreferences> save(UserPreferences p);
}

class DioUserPreferencesRepository implements UserPreferencesRepository {
  final Dio dio;

  DioUserPreferencesRepository(this.dio);

  @override
  Future<UserPreferences> fetch() async {
    final response = await dio.get('/settings/user/me');
    return UserPreferences.fromJson(
        Map<String, dynamic>.from(response.data as Map));
  }

  @override
  Future<UserPreferences> save(UserPreferences p) async {
    final response = await dio.put('/settings/user/me', data: p.toJson());
    return UserPreferences.fromJson(
        Map<String, dynamic>.from(response.data as Map));
  }
}

class UserPreferencesNotifier
    extends StateNotifier<AsyncValue<UserPreferences>> {
  final UserPreferencesRepository repository;
  bool _saving = false;

  bool get isSaving => _saving;

  UserPreferencesNotifier(this.repository)
      : super(const AsyncValue.loading()) {
    load();
  }

  Future<void> load() async {
    state = const AsyncValue.loading();
    try {
      final prefs = await repository.fetch();
      if (!mounted) return;
      state = AsyncValue.data(prefs);
    } catch (e, st) {
      if (!mounted) return;
      state = AsyncValue.error(e, st);
    }
  }

  Future<bool?> setNotifyOnDebtReminder(bool v) async {
    final current = state.valueOrNull;
    if (_saving || current == null) return null;
    _saving = true;
    final oldState = state;
    final updated = current.copyWith(notifyOnDebtReminder: v);
    state = AsyncValue.data(updated);

    try {
      final saved = await repository.save(updated);
      if (!mounted) return true;
      state = AsyncValue.data(saved);
      return true;
    } catch (e) {
      if (!mounted) return false;
      state = oldState;
      return false;
    } finally {
      _saving = false;
    }
  }

  Future<bool?> setNotifyOnSettlement(bool v) async {
    final current = state.valueOrNull;
    if (_saving || current == null) return null;
    _saving = true;
    final oldState = state;
    final updated = current.copyWith(notifyOnSettlement: v);
    state = AsyncValue.data(updated);

    try {
      final saved = await repository.save(updated);
      if (!mounted) return true;
      state = AsyncValue.data(saved);
      return true;
    } catch (e) {
      if (!mounted) return false;
      state = oldState;
      return false;
    } finally {
      _saving = false;
    }
  }

  Future<bool?> setNotifyOnGroupMessage(bool v) async {
    final current = state.valueOrNull;
    if (_saving || current == null) return null;
    _saving = true;
    final oldState = state;
    final updated = current.copyWith(notifyOnGroupMessage: v);
    state = AsyncValue.data(updated);

    try {
      final saved = await repository.save(updated);
      if (!mounted) return true;
      state = AsyncValue.data(saved);
      return true;
    } catch (e) {
      if (!mounted) return false;
      state = oldState;
      return false;
    } finally {
      _saving = false;
    }
  }

  Future<bool?> setNotifyOnGroupAlerts(bool v) async {
    final current = state.valueOrNull;
    if (_saving || current == null) return null;
    _saving = true;
    final oldState = state;
    final updated = current.copyWith(notifyOnGroupAlerts: v);
    state = AsyncValue.data(updated);

    try {
      final saved = await repository.save(updated);
      if (!mounted) return true;
      state = AsyncValue.data(saved);
      return true;
    } catch (e) {
      if (!mounted) return false;
      state = oldState;
      return false;
    } finally {
      _saving = false;
    }
  }
}

final userPreferencesRepositoryProvider =
    Provider<UserPreferencesRepository>((ref) {
  return DioUserPreferencesRepository(dioClient);
});

final userPreferencesProvider = StateNotifierProvider.autoDispose<
    UserPreferencesNotifier, AsyncValue<UserPreferences>>((ref) {
  final repo = ref.watch(userPreferencesRepositoryProvider);
  return UserPreferencesNotifier(repo);
});

