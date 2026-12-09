// Trách nhiệm file: Màn hình "Cảnh báo tự động" của nhóm.
// Mọi thành viên xem được; chỉ trưởng nhóm / quản trị viên (canEdit) bật tắt và chỉnh ngưỡng.

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../core/localization/app_strings.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_dimensions.dart';
import '../../core/widgets/grouped_list.dart';
import 'alert_history_screen.dart';
import 'alert_models.dart';
import 'alert_repository.dart';

class GroupAlertSettingsScreen extends ConsumerStatefulWidget {
  final int groupId;
  final String groupName;

  const GroupAlertSettingsScreen({
    super.key,
    required this.groupId,
    required this.groupName,
  });

  @override
  ConsumerState<GroupAlertSettingsScreen> createState() =>
      _GroupAlertSettingsScreenState();
}

class _GroupAlertSettingsScreenState
    extends ConsumerState<GroupAlertSettingsScreen> {
  final _money = NumberFormat.decimalPattern('vi_VN');
  GroupAlertSettings? _settings;
  Object? _error;
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    setState(() => _error = null);
    try {
      final s = await ref.read(alertRepositoryProvider).fetchSettings(widget.groupId);
      if (mounted) setState(() => _settings = s);
    } catch (e) {
      if (mounted) setState(() => _error = e);
    }
  }

  Future<void> _save(GroupAlertSettings updated) async {
    final old = _settings;
    if (old == null || _saving) return;
    setState(() {
      _settings = updated;
      _saving = true;
    });
    try {
      final saved =
          await ref.read(alertRepositoryProvider).saveSettings(widget.groupId, updated);
      if (mounted) setState(() => _settings = saved);
    } catch (e) {
      if (!mounted) return;
      setState(() => _settings = old);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text(alertErrorMessage(e))),
      );
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Future<num?> _askNumber({
    required String title,
    required num current,
    required num min,
    required num max,
    bool decimal = false,
    String? suffix,
  }) async {
    final controller = TextEditingController(
      text: decimal ? current.toString() : current.toInt().toString(),
    );
    final result = await showDialog<num>(
      context: context,
      builder: (ctx) {
        String? errorText;
        return StatefulBuilder(
          builder: (ctx, setLocal) => AlertDialog(
            title: Text(title),
            content: TextField(
              key: const ValueKey('alert-number-field'),
              controller: controller,
              autofocus: true,
              keyboardType: TextInputType.numberWithOptions(decimal: decimal),
              inputFormatters: [
                FilteringTextInputFormatter.allow(
                    RegExp(decimal ? r'[0-9.]' : r'[0-9]')),
              ],
              decoration: InputDecoration(
                suffixText: suffix,
                errorText: errorText,
                helperText: '${context.tr('Từ', 'From')} $min ${context.tr('đến', 'to')} $max',
              ),
            ),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(ctx),
                child: Text(context.tr('Huỷ', 'Cancel')),
              ),
              FilledButton(
                onPressed: () {
                  final v = num.tryParse(controller.text.trim());
                  if (v == null || v < min || v > max) {
                    setLocal(() => errorText =
                        context.tr('Giá trị không hợp lệ', 'Invalid value'));
                    return;
                  }
                  Navigator.pop(ctx, v);
                },
                child: Text(context.tr('Lưu', 'Save')),
              ),
            ],
          ),
        );
      },
    );
    controller.dispose();
    return result;
  }

  String _vnd(num v) => '${_money.format(v)} đ';

  Widget _switch({
    required String keyName,
    required IconData icon,
    required String title,
    required String subtitle,
    required bool value,
    required bool enabled,
    required GroupAlertSettings Function(bool v) apply,
  }) {
    return GroupedSwitchTile(
      key: ValueKey('alert-switch-$keyName'),
      icon: icon,
      title: title,
      subtitle: subtitle,
      value: value,
      onChanged: enabled ? (v) => _save(apply(v)) : null,
    );
  }

  Widget _numberTile({
    required String keyName,
    required String title,
    required String value,
    required bool enabled,
    required Future<void> Function() onEdit,
  }) {
    return GroupedTile(
      key: ValueKey('alert-number-$keyName'),
      title: title,
      value: value,
      onTap: enabled ? onEdit : null,
    );
  }

  @override
  Widget build(BuildContext context) {
    final s = _settings;
    return Scaffold(
      backgroundColor: AppColors.n100,
      appBar: AppBar(
        title: Text(context.tr('Cảnh báo tự động', 'Automatic alerts')),
        backgroundColor: AppColors.n100,
        elevation: 0,
        scrolledUnderElevation: 0,
        actions: [
          IconButton(
            tooltip: context.tr('Lịch sử cảnh báo', 'Alert history'),
            icon: const Icon(Icons.history_rounded),
            onPressed: () => Navigator.of(context).push(MaterialPageRoute(
              builder: (_) => GroupAlertHistoryScreen(
                groupId: widget.groupId,
                groupName: widget.groupName,
              ),
            )),
          ),
        ],
      ),
      body: s == null
          ? Center(
              child: _error == null
                  ? const CircularProgressIndicator.adaptive()
                  : Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Text(alertErrorMessage(_error!)),
                        TextButton(
                          onPressed: _load,
                          child: Text(context.tr('Thử lại', 'Retry')),
                        ),
                      ],
                    ),
            )
          : _buildBody(context, s),
    );
  }

  Widget _buildBody(BuildContext context, GroupAlertSettings s) {
    final canEdit = s.canEdit && !_saving;
    final ruleEnabled = canEdit && s.alertsEnabled;
    return ListView(
      physics: const BouncingScrollPhysics(),
      padding: const EdgeInsets.symmetric(vertical: AppDimensions.s24),
      children: [
        GroupedSection(
          footer: s.canEdit
              ? context.tr(
                  'Trợ lý kiểm tra lúc 20:00 mỗi ngày và gửi thẻ vào chat nhóm. Nhắc nợ chỉ gửi riêng cho người liên quan.',
                  'The assistant checks at 20:00 daily and posts cards to the group chat. Debt reminders are sent privately.')
              : context.tr(
                  'Chỉ trưởng nhóm hoặc quản trị viên mới sửa được. Bạn có thể tắt thông báo đẩy của mình trong Cài đặt › Thông báo.',
                  'Only the owner or admins can change this. You can mute your own pushes in Settings › Notifications.'),
          children: [
            _switch(
              keyName: 'master',
              icon: Icons.notifications_active_outlined,
              title: context.tr('Bật trợ lý cảnh báo', 'Enable alert assistant'),
              subtitle: widget.groupName,
              value: s.alertsEnabled,
              enabled: canEdit,
              apply: (v) => s.copyWith(alertsEnabled: v),
            ),
          ],
        ),
        const SizedBox(height: AppDimensions.s24),
        GroupedSection(
          header: context.tr('Loại cảnh báo', 'Alert types'),
          children: [
            _switch(
              keyName: 'overdue',
              icon: Icons.schedule_rounded,
              title: context.tr('Nợ quá hạn', 'Overdue debts'),
              subtitle: context.tr('Nhắc riêng người nợ sau ${s.overdueDays} ngày',
                  'Remind the debtor after ${s.overdueDays} days'),
              value: s.overdueEnabled,
              enabled: ruleEnabled,
              apply: (v) => s.copyWith(overdueEnabled: v),
            ),
            _switch(
              keyName: 'pending',
              icon: Icons.hourglass_bottom_rounded,
              title: context.tr('Chờ xác nhận đã nhận tiền', 'Awaiting confirmation'),
              subtitle: context.tr('Nhắc người nhận sau ${s.pendingConfirmDays} ngày',
                  'Remind the receiver after ${s.pendingConfirmDays} days'),
              value: s.pendingConfirmEnabled,
              enabled: ruleEnabled,
              apply: (v) => s.copyWith(pendingConfirmEnabled: v),
            ),
            _switch(
              keyName: 'budget',
              icon: Icons.account_balance_wallet_outlined,
              title: context.tr('Ngân sách tháng', 'Monthly budget'),
              subtitle: s.monthlyBudgetLimit != null
                  ? context.tr('Báo ở mức 80% và 100% của ${_vnd(s.monthlyBudgetLimit!)}',
                      'Alert at 80% and 100% of ${_vnd(s.monthlyBudgetLimit!)}')
                  : context.tr('Nhóm chưa đặt hạn mức chi tháng', 'No monthly budget set'),
              value: s.budgetEnabled,
              enabled: ruleEnabled,
              apply: (v) => s.copyWith(budgetEnabled: v),
            ),
            _switch(
              keyName: 'anomaly',
              icon: Icons.trending_up_rounded,
              title: context.tr('Khoản chi bất thường', 'Unusual expenses'),
              subtitle: context.tr(
                  'Lớn hơn ${s.anomalyMultiplier} lần trung bình và từ ${_vnd(s.anomalyMinAmount)}',
                  'Over ${s.anomalyMultiplier}× average and at least ${_vnd(s.anomalyMinAmount)}'),
              value: s.anomalyEnabled,
              enabled: ruleEnabled,
              apply: (v) => s.copyWith(anomalyEnabled: v),
            ),
            _switch(
              keyName: 'fund',
              icon: Icons.savings_outlined,
              title: context.tr('Quỹ sắp cạn', 'Low group fund'),
              subtitle: context.tr('Khi quỹ dưới ${_vnd(s.fundLowThreshold)}',
                  'When the fund drops below ${_vnd(s.fundLowThreshold)}'),
              value: s.fundLowEnabled,
              enabled: ruleEnabled,
              apply: (v) => s.copyWith(fundLowEnabled: v),
            ),
            _switch(
              keyName: 'weekly',
              icon: Icons.insights_rounded,
              title: context.tr('Tổng kết tuần', 'Weekly summary'),
              subtitle: context.tr('Tối Chủ nhật, sau 20:00', 'Sunday evening, after 20:00'),
              value: s.weeklySummaryEnabled,
              enabled: ruleEnabled,
              apply: (v) => s.copyWith(weeklySummaryEnabled: v),
            ),
          ],
        ),
        const SizedBox(height: AppDimensions.s24),
        GroupedSection(
          header: context.tr('Ngưỡng', 'Thresholds'),
          children: [
            _numberTile(
              keyName: 'overdueDays',
              title: context.tr('Số ngày coi là quá hạn', 'Days until overdue'),
              value: '${s.overdueDays}',
              enabled: ruleEnabled,
              onEdit: () async {
                final v = await _askNumber(
                    title: context.tr('Số ngày quá hạn', 'Overdue days'),
                    current: s.overdueDays, min: 1, max: 90);
                if (v != null) await _save(s.copyWith(overdueDays: v.toInt()));
              },
            ),
            _numberTile(
              keyName: 'pendingDays',
              title: context.tr('Số ngày chờ xác nhận', 'Days awaiting confirmation'),
              value: '${s.pendingConfirmDays}',
              enabled: ruleEnabled,
              onEdit: () async {
                final v = await _askNumber(
                    title: context.tr('Số ngày chờ xác nhận', 'Days awaiting confirmation'),
                    current: s.pendingConfirmDays, min: 1, max: 30);
                if (v != null) await _save(s.copyWith(pendingConfirmDays: v.toInt()));
              },
            ),
            _numberTile(
              keyName: 'multiplier',
              title: context.tr('Hệ số chi bất thường', 'Unusual multiplier'),
              value: '× ${s.anomalyMultiplier}',
              enabled: ruleEnabled,
              onEdit: () async {
                final v = await _askNumber(
                    title: context.tr('Hệ số so với trung bình', 'Multiplier vs average'),
                    current: s.anomalyMultiplier, min: 1.5, max: 20, decimal: true);
                if (v != null) await _save(s.copyWith(anomalyMultiplier: v.toDouble()));
              },
            ),
            _numberTile(
              keyName: 'minAmount',
              title: context.tr('Chỉ xét khoản từ', 'Minimum amount'),
              value: _vnd(s.anomalyMinAmount),
              enabled: ruleEnabled,
              onEdit: () async {
                final v = await _askNumber(
                    title: context.tr('Số tiền tối thiểu', 'Minimum amount'),
                    current: s.anomalyMinAmount, min: 0, max: 1000000000, suffix: 'đ');
                if (v != null) await _save(s.copyWith(anomalyMinAmount: v));
              },
            ),
            _numberTile(
              keyName: 'fundThreshold',
              title: context.tr('Ngưỡng quỹ thấp', 'Low fund threshold'),
              value: _vnd(s.fundLowThreshold),
              enabled: ruleEnabled,
              onEdit: () async {
                final v = await _askNumber(
                    title: context.tr('Ngưỡng quỹ thấp', 'Low fund threshold'),
                    current: s.fundLowThreshold, min: 0, max: 1000000000, suffix: 'đ');
                if (v != null) await _save(s.copyWith(fundLowThreshold: v));
              },
            ),
          ],
        ),
      ],
    );
  }
}
