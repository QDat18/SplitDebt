// Trách nhiệm file: Xây dựng màn hình profile screen theo chuẩn HIG với grouped list.

import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:qr_flutter/qr_flutter.dart';
import 'package:url_launcher/url_launcher.dart';

import '../../core/api/api_client.dart';
import '../../core/localization/app_strings.dart';
import '../../core/localization/locale_provider.dart';
import '../../core/network/dio_client.dart';
import '../../core/providers/auth_provider.dart';
import '../../core/theme/app_colors.dart';
import '../../core/theme/app_dimensions.dart';
import '../../core/widgets/fintech_components.dart';
import '../../core/widgets/grouped_list.dart';
import '../../core/widgets/premium_shell.dart';
import '../auth/login_screen.dart';
import '../expenses/receipt/receipt_ocr_lab_screen.dart';
import '../privacy/privacy_center_screen.dart';
import '../settlements/quick_iou_screen.dart';
import '../settlements/utils/vietqr_builder.dart';
import '../statistics/personal_budget_screen.dart';
import 'about_screen.dart';
import 'currency_settings_screen.dart';
import 'help_screen.dart';
import 'language_settings_screen.dart';
import 'notification_settings_screen.dart';
import 'personal_info_screen.dart';

class ProfileScreen extends ConsumerStatefulWidget {
  const ProfileScreen({super.key});

  @override
  ConsumerState<ProfileScreen> createState() => _ProfileScreenState();
}

class _ProfileScreenState extends ConsumerState<ProfileScreen>
    with AutomaticKeepAliveClientMixin {
  @override
  bool get wantKeepAlive => true;

  static Map<String, dynamic>? _cachedProfile;
  bool _loading = true;

  String _name = 'Người dùng';
  String _email = '';
  String? _avatarUrl;
  List<Map<String, dynamic>> _badges = [];

  @override
  void initState() {
    super.initState();
    if (_cachedProfile != null) {
      _name = _cachedProfile!['fullName']?.toString() ?? 'Người dùng';
      _email = _cachedProfile!['email']?.toString() ?? '';
      _avatarUrl = _cachedProfile!['avatarUrl']?.toString();
      _loading = false;
    }
    _loadProfile();
    _loadBadges();
  }

  Future<void> _loadBadges() async {
    try {
      final response = await dioClient.get('/users/me/badges');
      final raw = response.data;
      final data = raw is Map && raw['data'] is Map ? raw['data'] : raw;
      final list = data is Map ? data['badges'] : null;
      if (list is List && mounted) {
        setState(() {
          _badges = list
              .whereType<Map>()
              .map((e) => Map<String, dynamic>.from(e))
              .toList();
        });
      }
    } catch (_) {
      // Giữ UI gọn nếu chưa tải được huy hiệu.
    }
  }

  Future<void> _loadProfile() async {
    try {
      final response = await dioClient.get('/users/me');

      final raw = response.data;
      final data = raw is Map && raw['data'] is Map ? raw['data'] : raw;

      if (data is Map<String, dynamic> && mounted) {
        _cachedProfile = data;
        setState(() {
          _name = data['fullName']?.toString() ?? 'Người dùng';
          _email = data['email']?.toString() ?? '';
          _avatarUrl = data['avatarUrl']?.toString();
        });
      }
    } catch (_) {
      // Không chặn giao diện nếu endpoint profile lỗi.
    } finally {
      if (mounted) {
        setState(() {
          _loading = false;
        });
      }
    }
  }

  Future<void> _openPaymentSettings() async {
    final profile = _cachedProfile ?? <String, dynamic>{};
    var selectedBin = profile['bankBin']?.toString() ?? '';
    if (selectedBin.isEmpty ||
        !kVietBankOptions.any((b) => b.bin == selectedBin)) {
      selectedBin = kVietBankOptions.first.bin;
    }
    final stkCtrl = TextEditingController(
      text: profile['bankAccountNumber']?.toString() ?? '',
    );
    final accNameCtrl = TextEditingController(
      text: profile['bankAccountName']?.toString() ?? _name,
    );
    final momoCtrl = TextEditingController(
      text: profile['momoPhone']?.toString() ?? '',
    );

    final saved = await showModalBottomSheet<bool>(
      context: context,
      isScrollControlled: true,
      backgroundColor: AppColors.n0,
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
      ),
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setDialogState) => Padding(
          padding: EdgeInsets.fromLTRB(
            20,
            20,
            20,
            MediaQuery.of(ctx).viewInsets.bottom + 20,
          ),
          child: SingleChildScrollView(
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const Text(
                  'Tài khoản & Ví nhận tiền',
                  style: TextStyle(fontSize: 18, fontWeight: FontWeight.w800),
                ),
                const SizedBox(height: 14),
                DropdownButtonFormField<String>(
                  value: selectedBin,
                  decoration:
                      const InputDecoration(labelText: 'Ngân hàng (VietQR)'),
                  items: kVietBankOptions
                      .map((b) => DropdownMenuItem(
                            value: b.bin,
                            child: Text(b.shortName),
                          ))
                      .toList(),
                  onChanged: (v) {
                    if (v != null) setDialogState(() => selectedBin = v);
                  },
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: stkCtrl,
                  keyboardType: TextInputType.number,
                  onChanged: (_) => setDialogState(() {}),
                  decoration: const InputDecoration(labelText: 'Số tài khoản'),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: accNameCtrl,
                  decoration:
                      const InputDecoration(labelText: 'Tên chủ tài khoản'),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: momoCtrl,
                  keyboardType: TextInputType.phone,
                  decoration: const InputDecoration(
                      labelText: 'Số ví MoMo (tuỳ chọn)'),
                ),
                if (stkCtrl.text.trim().length >= 4) ...[
                  const SizedBox(height: 14),
                  Container(
                    padding: const EdgeInsets.all(12),
                    decoration: BoxDecoration(
                      color: AppColors.n50,
                      borderRadius: BorderRadius.circular(14),
                      border: Border.all(color: AppColors.n200),
                    ),
                    child: Column(
                      children: [
                        const Text(
                          'QR nhận tiền cá nhân của bạn',
                          style: TextStyle(
                            fontSize: 12,
                            fontWeight: FontWeight.w700,
                            color: AppColors.navy900,
                          ),
                        ),
                        const SizedBox(height: 8),
                        SizedBox(
                          width: 150,
                          height: 150,
                          child: QrImageView(
                            data: VietQrBuilder.build(
                              bankBin: selectedBin,
                              accountNumber: stkCtrl.text.trim(),
                              amountVnd: 0,
                              purpose: '',
                            ),
                            version: QrVersions.auto,
                            size: 150,
                            backgroundColor: Colors.white,
                          ),
                        ),
                        const SizedBox(height: 6),
                        TextButton.icon(
                          onPressed: () async {
                            final name = Uri.encodeComponent(
                                accNameCtrl.text.trim());
                            final uri = Uri.parse(
                              'https://img.vietqr.io/image/$selectedBin-${stkCtrl.text.trim()}-compact2.png?accountName=$name',
                            );
                            if (await canLaunchUrl(uri)) {
                              await launchUrl(uri,
                                  mode: LaunchMode.externalApplication);
                            }
                          },
                          icon: const Icon(Icons.open_in_new_rounded, size: 15),
                          label: const Text('Mở link ảnh VietQR',
                              style: TextStyle(fontSize: 12)),
                        ),
                      ],
                    ),
                  ),
                ],
                const SizedBox(height: 16),
                Row(
                  children: [
                    Expanded(
                      child: OutlinedButton(
                        onPressed: () => Navigator.pop(ctx, false),
                        child: const Text('Hủy'),
                      ),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: FilledButton(
                        onPressed: () => Navigator.pop(ctx, true),
                        child: const Text('Lưu'),
                      ),
                    ),
                  ],
                ),
              ],
            ),
          ),
        ),
      ),
    );

    final stk = stkCtrl.text.trim();
    final accName = accNameCtrl.text.trim();
    final momo = momoCtrl.text.trim();
    await Future<void>.delayed(const Duration(milliseconds: 250));
    stkCtrl.dispose();
    accNameCtrl.dispose();
    momoCtrl.dispose();

    if (saved != true || !mounted) return;
    try {
      final updated = await ApiClient.put('/users/me', {
        'fullName': _name,
        'phone': _cachedProfile?['phone'],
        'bankBin': selectedBin,
        'bankAccountNumber': stk,
        'bankAccountName': accName,
        'momoPhone': momo,
      });
      if (mounted && updated is Map) {
        setState(() => _cachedProfile = Map<String, dynamic>.from(updated));
        ScaffoldMessenger.of(context).showSnackBar(
          const SnackBar(content: Text('Đã lưu thông tin nhận tiền VietQR.')),
        );
      }
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Không lưu được thông tin nhận tiền: $e')),
        );
      }
    }
  }

  Future<void> _logout() async {
    _cachedProfile = null;
    await ref.read(authProvider.notifier).logout();

    if (!mounted) return;

    Navigator.of(context).pushAndRemoveUntil(
      MaterialPageRoute(
        builder: (_) => const LoginScreen(),
      ),
      (route) => false,
    );
  }

  Future<void> _confirmLogout() async {
    final confirmed = await showAdaptiveDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog.adaptive(
        title: Text(context.tr('Đăng xuất?', 'Sign out?')),
        content: Text(context.tr(
          'Bạn sẽ cần đăng nhập lại để dùng ứng dụng.',
          'You will need to sign in again to use the app.',
        )),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext, false),
            child: Text(context.tr('Huỷ', 'Cancel')),
          ),
          TextButton(
            onPressed: () => Navigator.pop(dialogContext, true),
            child: Text(
              context.tr('Đăng xuất', 'Sign out'),
              style: const TextStyle(
                color: AppColors.error,
                fontWeight: FontWeight.bold,
              ),
            ),
          ),
        ],
      ),
    );

    if (confirmed == true) {
      await _logout();
    }
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    final theme = Theme.of(context);
    final locale = ref.watch(localeProvider);

    return Scaffold(
      backgroundColor: Colors.transparent,
      body: PremiumBackground(
        child: _loading
            ? const Center(child: CircularProgressIndicator.adaptive())
            : ListView(
                padding: const EdgeInsets.only(bottom: 96),
                children: [
                  NavyHeroHeader(
                    headerContent: Column(
                      children: [
                        CircleAvatar(
                          radius: 34,
                          backgroundColor: AppColors.p500,
                          backgroundImage:
                              _avatarUrl != null && _avatarUrl!.isNotEmpty
                                  ? NetworkImage(_avatarUrl!)
                                  : null,
                          onBackgroundImageError:
                              _avatarUrl != null && _avatarUrl!.isNotEmpty
                                  ? (_, __) {}
                                  : null,
                          child: _avatarUrl != null && _avatarUrl!.isNotEmpty
                              ? null
                              : Text(
                                  _name.isEmpty ? '?' : _name.characters.first,
                                  style: theme.textTheme.headlineMedium?.copyWith(
                                    color: Colors.white,
                                    fontWeight: FontWeight.bold,
                                  ),
                                ),
                        ),
                        const SizedBox(height: AppDimensions.s12),
                        Text(
                          _name,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          textAlign: TextAlign.center,
                          style: theme.textTheme.titleLarge?.copyWith(
                            color: Colors.white,
                            fontWeight: FontWeight.bold,
                          ),
                        ),
                        const SizedBox(height: AppDimensions.s4),
                        Text(
                          _email,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          textAlign: TextAlign.center,
                          style: theme.textTheme.bodyMedium?.copyWith(
                            color: Colors.white.withValues(alpha: 0.72),
                          ),
                        ),
                        if (_badges.isNotEmpty) ...[
                          const SizedBox(height: AppDimensions.s12),
                          Wrap(
                            spacing: 6,
                            runSpacing: 6,
                            alignment: WrapAlignment.center,
                            children: _badges.map((b) {
                              final iconKey = b['icon']?.toString() ?? '';
                              final iconData = switch (iconKey) {
                                'bolt' => Icons.bolt_rounded,
                                'verified' => Icons.verified_rounded,
                                'wallet' => Icons.account_balance_wallet_rounded,
                                _ => Icons.workspace_premium_rounded,
                              };
                              return Tooltip(
                                message: b['description']?.toString() ?? '',
                                child: Container(
                                  padding: const EdgeInsets.symmetric(
                                    horizontal: 10,
                                    vertical: 5,
                                  ),
                                  decoration: BoxDecoration(
                                    color: Colors.white.withValues(alpha: 0.14),
                                    borderRadius: BorderRadius.circular(999),
                                    border: Border.all(
                                      color: const Color(0xFF4ADE80)
                                          .withValues(alpha: 0.45),
                                    ),
                                  ),
                                  child: Row(
                                    mainAxisSize: MainAxisSize.min,
                                    children: [
                                      Icon(
                                        iconData,
                                        size: 13,
                                        color: const Color(0xFF4ADE80),
                                      ),
                                      const SizedBox(width: 4),
                                      Text(
                                        b['title']?.toString() ?? '',
                                        style: const TextStyle(
                                          fontSize: 11,
                                          fontWeight: FontWeight.w600,
                                          color: Colors.white,
                                        ),
                                      ),
                                    ],
                                  ),
                                ),
                              );
                            }).toList(),
                          ),
                        ],
                      ],
                    ),
                  ),
                  const SizedBox(height: AppDimensions.s16),
                  GroupedSection(
                    header: context.tr('Tài khoản', 'Account'),
                    children: [
                      GroupedTile(
                        icon: Icons.person_outline,
                        title: context.tr('Thông tin cá nhân', 'Personal info'),
                        onTap: () => Navigator.push(
                          context,
                          MaterialPageRoute(
                            builder: (_) => PersonalInfoScreen(
                              name: _name,
                              email: _email,
                              phone: _cachedProfile?['phone']?.toString(),
                              avatarUrl: _avatarUrl,
                              onAvatarChanged: (newUrl) {
                                setState(() {
                                  _avatarUrl = newUrl;
                                  if (_cachedProfile != null) {
                                    _cachedProfile!['avatarUrl'] = newUrl;
                                  }
                                });
                              },
                              onProfileUpdated: (newName, newPhone) {
                                setState(() {
                                  _name = newName;
                                  if (_cachedProfile != null) {
                                    _cachedProfile!['fullName'] = newName;
                                    _cachedProfile!['phone'] = newPhone;
                                  }
                                });
                              },
                            ),
                          ),
                        ),
                      ),
                      GroupedTile(
                        icon: Icons.pie_chart_outline_rounded,
                        title: context.tr('Ngân sách cá nhân', 'Personal budget'),
                        onTap: () => Navigator.push(
                          context,
                          MaterialPageRoute(
                            builder: (_) => const PersonalBudgetScreen(),
                          ),
                        ),
                      ),
                      GroupedTile(
                        icon: Icons.handshake_outlined,
                        title: context.tr('Sổ nợ nhanh 1–1', 'Quick IOU'),
                        onTap: () => Navigator.push(
                          context,
                          MaterialPageRoute(
                            builder: (_) => const QuickIouScreen(),
                          ),
                        ),
                      ),
                      Builder(
                        builder: (context) {
                          final stk = _cachedProfile?['bankAccountNumber']
                                  ?.toString()
                                  .trim() ??
                              '';
                          final bin =
                              _cachedProfile?['bankBin']?.toString().trim() ??
                                  kVietBankOptions.first.bin;
                          final bankName = kVietBankOptions
                                  .where((b) => b.bin == bin)
                                  .firstOrNull
                                  ?.shortName ??
                              'VietQR';
                          final hasStk = stk.length >= 4;
                          final masked = hasStk
                              ? '$bankName ••••${stk.substring(stk.length - 4)}'
                              : context.tr('Chưa cài đặt', 'Not set');
                          return GroupedTile(
                            icon: Icons.qr_code_2_outlined,
                            title: context.tr(
                                'VietQR nhận tiền', 'Payment VietQR'),
                            subtitle: masked,
                            trailing: hasStk
                                ? Row(
                                    mainAxisSize: MainAxisSize.min,
                                    children: [
                                      Container(
                                        padding: const EdgeInsets.all(3),
                                        decoration: BoxDecoration(
                                          color: Colors.white,
                                          borderRadius:
                                              BorderRadius.circular(8),
                                          border:
                                              Border.all(color: AppColors.n200),
                                        ),
                                        child: QrImageView(
                                          data: VietQrBuilder.build(
                                            bankBin: bin,
                                            accountNumber: stk,
                                            amountVnd: 0,
                                            purpose: '',
                                          ),
                                          version: QrVersions.auto,
                                          size: 36,
                                          padding: EdgeInsets.zero,
                                          backgroundColor: Colors.white,
                                        ),
                                      ),
                                      const SizedBox(width: 6),
                                      const Icon(
                                        Icons.chevron_right_rounded,
                                        color: AppColors.n400,
                                      ),
                                    ],
                                  )
                                : null,
                            onTap: _openPaymentSettings,
                          );
                        },
                      ),
                      GroupedTile(
                        icon: Icons.privacy_tip_outlined,
                        title: context.tr('Quyền riêng tư', 'Privacy'),
                        onTap: () => Navigator.push(
                          context,
                          MaterialPageRoute(
                            builder: (_) => const PrivacyCenterScreen(),
                          ),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: AppDimensions.s32),
                  GroupedSection(
                    header: context.tr('Ứng dụng', 'App'),
                    children: [
                      GroupedTile(
                        icon: Icons.notifications_none,
                        title: context.tr('Thông báo', 'Notifications'),
                        onTap: () => Navigator.push(
                          context,
                          MaterialPageRoute(
                            builder: (_) =>
                                const NotificationSettingsScreen(),
                          ),
                        ),
                      ),
                      GroupedTile(
                        icon: Icons.attach_money,
                        title: context.tr('Tiền tệ', 'Currency'),
                        value: 'VND',
                        onTap: () => Navigator.push(
                          context,
                          MaterialPageRoute(
                            builder: (_) => const CurrencySettingsScreen(),
                          ),
                        ),
                      ),
                      GroupedTile(
                        icon: Icons.language,
                        title: context.tr('Ngôn ngữ', 'Language'),
                        value: AppStrings.languageName(locale),
                        onTap: () => Navigator.push(
                          context,
                          MaterialPageRoute(
                            builder: (_) => const LanguageSettingsScreen(),
                          ),
                        ),
                      ),
                      if (kDebugMode)
                        GroupedTile(
                          icon: Icons.document_scanner_outlined,
                          title: 'OCR Lab (Debug)',
                          onTap: () => Navigator.push(
                            context,
                            MaterialPageRoute(
                              builder: (_) => const ReceiptOcrLabScreen(),
                            ),
                          ),
                        ),
                    ],
                  ),
                  const SizedBox(height: AppDimensions.s32),
                  GroupedSection(
                    header: context.tr('Hỗ trợ', 'Support'),
                    children: [
                      GroupedTile(
                        icon: Icons.help_outline,
                        title: context.tr('Trợ giúp', 'Help'),
                        onTap: () => Navigator.push(
                          context,
                          MaterialPageRoute(
                            builder: (_) => const HelpScreen(),
                          ),
                        ),
                      ),
                      GroupedTile(
                        icon: Icons.info_outline,
                        title: context.tr('Giới thiệu', 'About'),
                        onTap: () => Navigator.push(
                          context,
                          MaterialPageRoute(
                            builder: (_) => const AboutScreen(),
                          ),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: AppDimensions.s32),
                  GroupedSection(
                    children: [
                      GroupedTile(
                        title: context.tr('Đăng xuất', 'Sign out'),
                        destructive: true,
                        onTap: _confirmLogout,
                      ),
                    ],
                  ),
                  const SizedBox(height: AppDimensions.s24),
                ],
              ),
      ),
    );
  }
}
