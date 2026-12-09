// Trách nhiệm file: Mô hình dữ liệu của "Trợ lý cảnh báo tự động" (cấu hình nhóm, một dòng lịch sử cảnh báo)
// và bảng màu/biểu tượng dùng chung cho thẻ cảnh báo ALERT_INFO / ALERT_WARN / ALERT_DANGER.

import 'package:flutter/material.dart';

import '../chat/chat_models.dart';

/// Màu, biểu tượng và nhãn của thẻ cảnh báo theo mức độ.
typedef AlertKindMeta = ({
  Color accent,
  Color headerBg,
  IconData icon,
  String title
});

bool isAlertKind(String? kind) => kind != null && kind.startsWith('ALERT_');

AlertKindMeta? alertKindMeta(String? kind) {
  switch (kind) {
    case 'ALERT_INFO':
      return (
        accent: const Color(0xFF0284C7),
        headerBg: const Color(0xFFF0F9FF),
        icon: Icons.insights_rounded,
        title: 'Trợ lý SplitDebt',
      );
    case 'ALERT_WARN':
      return (
        accent: const Color(0xFFD97706),
        headerBg: const Color(0xFFFFFBEB),
        icon: Icons.warning_amber_rounded,
        title: 'Cảnh báo',
      );
    case 'ALERT_DANGER':
      return (
        accent: const Color(0xFFE11D48),
        headerBg: const Color(0xFFFFF1F2),
        icon: Icons.report_rounded,
        title: 'Cảnh báo quan trọng',
      );
    default:
      return null;
  }
}

class GroupAlertSettings {
  final bool alertsEnabled;
  final bool overdueEnabled;
  final bool pendingConfirmEnabled;
  final bool budgetEnabled;
  final bool anomalyEnabled;
  final bool fundLowEnabled;
  final bool weeklySummaryEnabled;
  final int overdueDays;
  final int pendingConfirmDays;
  final double anomalyMultiplier;
  final num anomalyMinAmount;
  final num fundLowThreshold;
  final num? monthlyBudgetLimit;
  final bool canEdit;

  const GroupAlertSettings({
    this.alertsEnabled = true,
    this.overdueEnabled = true,
    this.pendingConfirmEnabled = true,
    this.budgetEnabled = true,
    this.anomalyEnabled = true,
    this.fundLowEnabled = true,
    this.weeklySummaryEnabled = true,
    this.overdueDays = 7,
    this.pendingConfirmDays = 3,
    this.anomalyMultiplier = 3.0,
    this.anomalyMinAmount = 500000,
    this.fundLowThreshold = 100000,
    this.monthlyBudgetLimit,
    this.canEdit = false,
  });

  factory GroupAlertSettings.fromJson(Map<String, dynamic> j) {
    bool b(String k) => j[k] is bool ? j[k] as bool : true;
    num n(String k, num d) => j[k] is num ? j[k] as num : (num.tryParse('${j[k]}') ?? d);
    return GroupAlertSettings(
      alertsEnabled: b('alertsEnabled'),
      overdueEnabled: b('overdueEnabled'),
      pendingConfirmEnabled: b('pendingConfirmEnabled'),
      budgetEnabled: b('budgetEnabled'),
      anomalyEnabled: b('anomalyEnabled'),
      fundLowEnabled: b('fundLowEnabled'),
      weeklySummaryEnabled: b('weeklySummaryEnabled'),
      overdueDays: n('overdueDays', 7).toInt(),
      pendingConfirmDays: n('pendingConfirmDays', 3).toInt(),
      anomalyMultiplier: n('anomalyMultiplier', 3).toDouble(),
      anomalyMinAmount: n('anomalyMinAmount', 500000),
      fundLowThreshold: n('fundLowThreshold', 100000),
      monthlyBudgetLimit: j['monthlyBudgetLimit'] is num
          ? j['monthlyBudgetLimit'] as num
          : num.tryParse('${j['monthlyBudgetLimit']}'),
      canEdit: j['canEdit'] == true,
    );
  }

  Map<String, dynamic> toJson() => {
        'alertsEnabled': alertsEnabled,
        'overdueEnabled': overdueEnabled,
        'pendingConfirmEnabled': pendingConfirmEnabled,
        'budgetEnabled': budgetEnabled,
        'anomalyEnabled': anomalyEnabled,
        'fundLowEnabled': fundLowEnabled,
        'weeklySummaryEnabled': weeklySummaryEnabled,
        'overdueDays': overdueDays,
        'pendingConfirmDays': pendingConfirmDays,
        'anomalyMultiplier': anomalyMultiplier,
        'anomalyMinAmount': anomalyMinAmount,
        'fundLowThreshold': fundLowThreshold,
      };

  GroupAlertSettings copyWith({
    bool? alertsEnabled,
    bool? overdueEnabled,
    bool? pendingConfirmEnabled,
    bool? budgetEnabled,
    bool? anomalyEnabled,
    bool? fundLowEnabled,
    bool? weeklySummaryEnabled,
    int? overdueDays,
    int? pendingConfirmDays,
    double? anomalyMultiplier,
    num? anomalyMinAmount,
    num? fundLowThreshold,
  }) {
    return GroupAlertSettings(
      alertsEnabled: alertsEnabled ?? this.alertsEnabled,
      overdueEnabled: overdueEnabled ?? this.overdueEnabled,
      pendingConfirmEnabled: pendingConfirmEnabled ?? this.pendingConfirmEnabled,
      budgetEnabled: budgetEnabled ?? this.budgetEnabled,
      anomalyEnabled: anomalyEnabled ?? this.anomalyEnabled,
      fundLowEnabled: fundLowEnabled ?? this.fundLowEnabled,
      weeklySummaryEnabled: weeklySummaryEnabled ?? this.weeklySummaryEnabled,
      overdueDays: overdueDays ?? this.overdueDays,
      pendingConfirmDays: pendingConfirmDays ?? this.pendingConfirmDays,
      anomalyMultiplier: anomalyMultiplier ?? this.anomalyMultiplier,
      anomalyMinAmount: anomalyMinAmount ?? this.anomalyMinAmount,
      fundLowThreshold: fundLowThreshold ?? this.fundLowThreshold,
      monthlyBudgetLimit: monthlyBudgetLimit,
      canEdit: canEdit,
    );
  }
}

class GroupAlertItem {
  final int id;
  final String type;
  final String title;
  final bool groupWide;
  final BotCardData? card;
  final DateTime? createdAt;

  const GroupAlertItem({
    required this.id,
    required this.type,
    required this.title,
    this.groupWide = true,
    this.card,
    this.createdAt,
  });

  factory GroupAlertItem.fromJson(Map<String, dynamic> j) {
    return GroupAlertItem(
      id: (j['id'] as num?)?.toInt() ?? 0,
      type: '${j['type'] ?? ''}',
      title: '${j['title'] ?? ''}',
      groupWide: j['groupWide'] != false,
      card: BotCardData.tryParse(j['card']),
      createdAt: DateTime.tryParse('${j['createdAt'] ?? ''}'),
    );
  }
}
