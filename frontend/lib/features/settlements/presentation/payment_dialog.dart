// Trách nhiệm file: Thực hiện phần payment dialog của nghiệp vụ công nợ và xác nhận thanh toán.

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:qr_flutter/qr_flutter.dart';
import 'package:url_launcher/url_launcher.dart';
import '../../../core/theme/app_colors.dart';
import '../../../core/theme/pdf_components.dart';
import '../data/settlement_api_service.dart';
import '../models/settlement_models.dart';
import '../utils/vietqr_builder.dart';

class PaymentDialog extends StatefulWidget {
  final int groupId, currentUserId;
  final SettlementRecord settlement;
  final VoidCallback onUpdated;
  const PaymentDialog(
      {super.key,
      required this.groupId,
      required this.currentUserId,
      required this.settlement,
      required this.onUpdated});
  @override
  State<PaymentDialog> createState() => _PaymentDialogState();
}

class _PaymentDialogState extends State<PaymentDialog> {
  String _method = 'BANK_TRANSFER';
  bool _busy = false, _done = false;
  DateTime? _refreshedExpiresAt;
  DateTime? _submittedAt;

  static const _methods = [
    (
      key: 'BANK_TRANSFER',
      label: 'Chuyển khoản ngân hàng (VietQR)',
      icon: Icons.account_balance_rounded,
      color: Color(0xFF1D4ED8),
    ),
    (
      key: 'MOMO',
      label: 'Ví MoMo',
      icon: Icons.account_balance_wallet_rounded,
      color: Color(0xFFA50064),
    ),
    (
      key: 'ZALOPAY',
      label: 'Ví ZaloPay',
      icon: Icons.qr_code_scanner_rounded,
      color: Color(0xFF0068FF),
    ),
    (
      key: 'CASH',
      label: 'Tiền mặt',
      icon: Icons.payments_rounded,
      color: Color(0xFF059669),
    ),
    (
      key: 'OTHER',
      label: 'Phương thức khác',
      icon: Icons.more_horiz_rounded,
      color: Color(0xFF64748B),
    ),
  ];

  String _methodLabel(String? code) {
    final target = code ?? _method;
    for (final m in _methods) {
      if (m.key == target) return m.label;
    }
    return target;
  }

  String _formatDateTime(DateTime dt) {
    final l = dt.toLocal();
    return '${l.hour.toString().padLeft(2, '0')}:${l.minute.toString().padLeft(2, '0')} · '
        '${l.day.toString().padLeft(2, '0')}/${l.month.toString().padLeft(2, '0')}/${l.year}';
  }

  void _copy(String label, String value) {
    Clipboard.setData(ClipboardData(text: value));
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text('Đã sao chép $label: $value')),
    );
  }

  Future<void> _openExternalWallet(SettlementRecord s) async {
    final Uri uri;
    if (_method == 'MOMO') {
      uri = Uri.parse('momo://');
    } else if (_method == 'ZALOPAY') {
      uri = Uri.parse('zalopay://');
    } else {
      final hasBank = (s.creditorBankBin?.isNotEmpty ?? false) &&
          (s.creditorBankAccountNumber?.isNotEmpty ?? false);
      if (hasBank) {
        final info = Uri.encodeComponent('SPLITDEBT S${s.id}');
        uri = Uri.parse(
          'https://img.vietqr.io/image/${s.creditorBankBin}-${s.creditorBankAccountNumber}-compact2.png?amount=${s.amount.round()}&addInfo=$info',
        );
      } else {
        uri = Uri.parse('https://vietqr.net/');
      }
    }
    if (await canLaunchUrl(uri)) {
      await launchUrl(uri, mode: LaunchMode.externalApplication);
    } else if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Không mở được app ví trên thiết bị này. Hãy quét mã QR trực tiếp.'),
        ),
      );
    }
  }

  Widget _buildPaymentQrBox(SettlementRecord s) {
    final hasBank = (s.creditorBankBin?.isNotEmpty ?? false) &&
        (s.creditorBankAccountNumber?.isNotEmpty ?? false);
    final hasMomo = s.creditorMomoPhone?.isNotEmpty ?? false;

    if (_method == 'MOMO') {
      return Container(
        margin: const EdgeInsets.only(bottom: 16),
        padding: const EdgeInsets.all(16),
        decoration: BoxDecoration(
          color: AppColors.n0,
          borderRadius: BorderRadius.circular(18),
          border: Border.all(color: AppColors.n200),
        ),
        child: hasMomo
            ? Row(
                children: [
                  const Icon(Icons.account_balance_wallet_outlined,
                      color: Color(0xFFA50064)),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        const Text('Số ví MoMo người nhận',
                            style: TextStyle(fontSize: 12, color: AppColors.n500)),
                        Text(
                          s.creditorMomoPhone!,
                          style: const TextStyle(
                              fontSize: 16, fontWeight: FontWeight.w800),
                        ),
                      ],
                    ),
                  ),
                  TextButton(
                    onPressed: () => _copy('số MoMo', s.creditorMomoPhone!),
                    child: const Text('Sao chép'),
                  ),
                ],
              )
            : const Text(
                'Người nhận chưa lưu số ví MoMo trong Hồ sơ.',
                style: TextStyle(fontSize: 12, color: AppColors.n500),
              ),
      );
    }

    if (_method != 'BANK_TRANSFER') return const SizedBox.shrink();
    if (!hasBank) {
      return Container(
        margin: const EdgeInsets.only(bottom: 16),
        padding: const EdgeInsets.all(14),
        decoration: BoxDecoration(
          color: AppColors.n100,
          borderRadius: BorderRadius.circular(14),
        ),
        child: const Text(
          'Người nhận chưa cập nhật STK ngân hàng trong Hồ sơ nên chưa thể sinh mã VietQR tự động.',
          style: TextStyle(fontSize: 12, color: AppColors.n600),
        ),
      );
    }

    final expiresAt = _refreshedExpiresAt ?? s.qrExpiresAt;
    final active = VietQrBuilder.isQrActive(
      status: s.status,
      expiresAt: expiresAt,
    );
    final purpose = 'SPLITDEBT S${s.id}';
    final qrData = VietQrBuilder.build(
      bankBin: s.creditorBankBin!,
      accountNumber: s.creditorBankAccountNumber!,
      amountVnd: s.amount.round(),
      purpose: purpose,
    );

    return Container(
      margin: const EdgeInsets.only(bottom: 16),
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: AppColors.n0,
        borderRadius: BorderRadius.circular(18),
        border: Border.all(color: AppColors.p500.withValues(alpha: 0.3)),
      ),
      child: Column(
        children: [
          const Text(
            'QUÉT MÃ VIETQR ĐỂ THANH TOÁN',
            style: TextStyle(
              fontSize: 12,
              fontWeight: FontWeight.w800,
              color: AppColors.navy900,
              letterSpacing: 0.5,
            ),
          ),
          const SizedBox(height: 12),
          if (active)
            QrImageView(
              data: qrData,
              version: QrVersions.auto,
              size: 190,
              backgroundColor: Colors.white,
            )
          else
            Container(
              height: 160,
              alignment: Alignment.center,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Icon(Icons.timer_off_outlined,
                      size: 36, color: AppColors.warning),
                  const SizedBox(height: 8),
                  const Text(
                    'Mã QR đã hết hiệu lực (quá 15 phút)',
                    style: TextStyle(fontSize: 13, fontWeight: FontWeight.w600),
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: () => setState(() {
                      _refreshedExpiresAt =
                          DateTime.now().add(const Duration(minutes: 15));
                    }),
                    child: const Text('Tạo lại QR mới'),
                  ),
                ],
              ),
            ),
          const SizedBox(height: 10),
          Text(
            '${s.creditorBankAccountName ?? s.creditorName} • ${s.creditorBankAccountNumber}',
            style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 13),
          ),
          const SizedBox(height: 4),
          Text(
            'Nội dung: $purpose (QR tự hủy sau khi tất toán)',
            style: const TextStyle(fontSize: 11, color: AppColors.n500),
          ),
          const SizedBox(height: 10),
          Row(
            children: [
              Expanded(
                child: OutlinedButton(
                  onPressed: () =>
                      _copy('số tài khoản', s.creditorBankAccountNumber!),
                  child: const Text('Copy STK', style: TextStyle(fontSize: 12)),
                ),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: OutlinedButton(
                  onPressed: () =>
                      _copy('số tiền', s.amount.round().toString()),
                  child: const Text('Copy tiền', style: TextStyle(fontSize: 12)),
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          SizedBox(
            width: double.infinity,
            child: OutlinedButton.icon(
              onPressed: () => _openExternalWallet(s),
              icon: const Icon(Icons.open_in_new_rounded, size: 16),
              label: const Text('Mở ảnh VietQR / App Ngân hàng'),
            ),
          ),
        ],
      ),
    );
  }
  Future<void> _submit(bool confirm) async {
    setState(() => _busy = true);
    try {
      final api = SettlementApiService();
      if (confirm) {
        await api.confirm(
            groupId: widget.groupId, settlementId: widget.settlement.id);
      } else {
        await api.markPaid(
            groupId: widget.groupId,
            settlementId: widget.settlement.id,
            paymentMethod: _method);
      }
      widget.onUpdated();
      if (mounted) {
        setState(() {
          _done = true;
          _submittedAt = DateTime.now();
        });
      }
    } catch (error) {
      if (mounted)
        ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(content: Text('Không thể cập nhật thanh toán: $error')));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Widget _buildStepHeader(SettlementRecord s) {
    final step = (_done && s.status == 'PAID') || s.status == 'CONFIRMED'
        ? 2
        : (_done || s.status == 'PAID')
            ? 1
            : 0;
    const labels = ['Chuyển tiền', 'Xác nhận', 'Hoàn tất'];
    return Container(
      margin: const EdgeInsets.only(bottom: 16),
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 10),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: AppColors.n200),
      ),
      child: Row(
        children: [
          for (int i = 0; i < labels.length; i++) ...[
            Expanded(
              child: Row(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  CircleAvatar(
                    radius: 10,
                    backgroundColor: i <= step ? AppColors.primary : AppColors.n200,
                    child: i < step
                        ? const Icon(Icons.check, size: 12, color: Colors.white)
                        : Text(
                            '${i + 1}',
                            style: TextStyle(
                              fontSize: 10,
                              fontWeight: FontWeight.w700,
                              color: i <= step ? Colors.white : AppColors.n500,
                            ),
                          ),
                  ),
                  const SizedBox(width: 5),
                  Flexible(
                    child: Text(
                      labels[i],
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        fontSize: 11.5,
                        fontWeight:
                            i <= step ? FontWeight.w700 : FontWeight.w500,
                        color: i <= step ? AppColors.n900 : AppColors.n500,
                      ),
                    ),
                  ),
                ],
              ),
            ),
            if (i < labels.length - 1)
              Container(
                width: 14,
                height: 1.5,
                color: i < step ? AppColors.primary : AppColors.n200,
              ),
          ],
        ],
      ),
    );
  }

  Widget _billRow(String label, String value, {bool bold = false, String? copyLabel}) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 6),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(
            flex: 4,
            child: Text(
              label,
              style: const TextStyle(fontSize: 13, color: AppColors.n500),
            ),
          ),
          Expanded(
            flex: 6,
            child: Row(
              mainAxisAlignment: MainAxisAlignment.end,
              children: [
                Flexible(
                  child: Text(
                    value,
                    textAlign: TextAlign.right,
                    style: TextStyle(
                      fontSize: 13,
                      fontWeight: bold ? FontWeight.w700 : FontWeight.w600,
                      color: AppColors.n900,
                    ),
                  ),
                ),
                if (copyLabel != null) ...[
                  const SizedBox(width: 6),
                  GestureDetector(
                    onTap: () => _copy(copyLabel, value),
                    child: const Icon(
                      Icons.copy_rounded,
                      size: 14,
                      color: AppColors.primary,
                    ),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildFullBillReceiptCard(
    SettlementRecord s, {
    required String statusText,
    required Color statusColor,
    required String methodLabel,
  }) {
    final reference = 'SPLITDEBT S${s.id}';
    final hasBank = (s.creditorBankAccountNumber?.isNotEmpty ?? false);
    final hasMomo = (s.creditorMomoPhone?.isNotEmpty ?? false);
    final receiptText = [
      'BIÊN LAI THANH TOÁN SPLITDEBT',
      'Mã đối soát: $reference',
      'Từ: ${s.debtorName} → ${s.creditorName}',
      'Số tiền: ${money(s.amount)}',
      'Phương thức: $methodLabel',
      if (hasBank)
        'Tài khoản nhận: ${s.creditorBankAccountName ?? s.creditorName} (${s.creditorBankAccountNumber})',
      if (hasMomo) 'Ví MoMo nhận: ${s.creditorMomoPhone}',
      'Trạng thái: $statusText',
      if (_submittedAt != null) 'Thời gian: ${_formatDateTime(_submittedAt!)}',
    ].join('\n');

    return Container(
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: Colors.white,
        borderRadius: BorderRadius.circular(18),
        border: Border.all(color: AppColors.n200),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              const Text(
                'CHI TIẾT BIÊN LAI',
                style: TextStyle(
                  fontSize: 11.5,
                  fontWeight: FontWeight.w800,
                  color: AppColors.n500,
                  letterSpacing: 0.6,
                ),
              ),
              Container(
                padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
                decoration: BoxDecoration(
                  color: statusColor.withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(999),
                ),
                child: Text(
                  statusText,
                  style: TextStyle(
                    fontSize: 11,
                    fontWeight: FontWeight.w700,
                    color: statusColor,
                  ),
                ),
              ),
            ],
          ),
          const Divider(height: 18, color: AppColors.n100),
          _billRow('Mã đối soát CK', reference,
              bold: true, copyLabel: 'mã đối soát'),
          _billRow('Người chuyển', s.debtorName),
          _billRow('Người nhận', s.creditorName),
          _billRow('Số tiền thanh toán', money(s.amount), bold: true),
          _billRow('Phương thức', methodLabel),
          if (hasBank)
            _billRow(
              'STK thụ hưởng',
              '${s.creditorBankAccountNumber} (${s.creditorBankAccountName ?? s.creditorName})',
              copyLabel: 'STK',
            ),
          if (hasMomo)
            _billRow('Ví MoMo nhận', s.creditorMomoPhone!, copyLabel: 'số MoMo'),
          if (_submittedAt != null)
            _billRow('Thời gian ghi nhận', _formatDateTime(_submittedAt!)),
          const SizedBox(height: 10),
          OutlinedButton.icon(
            onPressed: () {
              Clipboard.setData(ClipboardData(text: receiptText));
              ScaffoldMessenger.of(context).showSnackBar(
                const SnackBar(
                  content: Text('Đã sao chép toàn bộ biên lai để chia sẻ'),
                ),
              );
            },
            icon: const Icon(Icons.receipt_long_rounded, size: 16),
            label: const Text('Sao chép toàn bộ biên lai'),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final s = widget.settlement;
    final confirm = s.status == 'PAID' && s.creditorId == widget.currentUserId;
    final canPay = s.status == 'PENDING' && s.debtorId == widget.currentUserId;
    final activeMethodLabel =
        _methodLabel(canPay ? _method : (s.paymentMethod ?? _method));
    final (statusText, statusColor) = _done
        ? (confirm
            ? ('Đã hoàn tất', AppColors.success)
            : ('Chờ người nhận xác nhận', AppColors.warning))
        : switch (s.status) {
            'CONFIRMED' => ('Đã hoàn tất', AppColors.success),
            'PAID' => ('Chờ người nhận xác nhận', AppColors.warning),
            _ => ('Chờ thanh toán', AppColors.primary),
          };

    return PopScope(
        canPop: !_busy,
        child: Scaffold(
          backgroundColor: const Color(0xFFF6F7FB),
          appBar: AppBar(
              title: Text(_done
                  ? 'Biên lai thanh toán'
                  : confirm
                      ? 'Xác nhận nhận tiền'
                      : 'Thanh toán công nợ')),
          body: ListView(
              padding: const EdgeInsets.all(20),
              children: _done
                  ? [
                      _buildStepHeader(s),
                      const SizedBox(height: 16),
                      const Center(
                          child: CircleAvatar(
                              radius: 40,
                              backgroundColor: AppColors.successTint,
                              child: CircleAvatar(
                                  radius: 28,
                                  backgroundColor: AppColors.success,
                                  child: Icon(Icons.check_rounded,
                                      color: Colors.white, size: 32)))),
                      const SizedBox(height: 18),
                      Text(
                          confirm
                              ? 'Thanh toán hoàn tất!'
                              : 'Đã ghi nhận thanh toán!',
                          textAlign: TextAlign.center,
                          style: const TextStyle(
                              fontSize: 22, fontWeight: FontWeight.w800)),
                      const SizedBox(height: 8),
                      Text(
                          confirm
                              ? 'Bạn đã xác nhận nhận ${money(s.amount)} từ ${s.debtorName}.'
                              : 'Đã báo thanh toán ${money(s.amount)} cho ${s.creditorName}. Đang chờ người nhận xác nhận.',
                          textAlign: TextAlign.center,
                          style: const TextStyle(color: pdfMuted, height: 1.4)),
                      const SizedBox(height: 20),
                      _buildFullBillReceiptCard(
                        s,
                        statusText: statusText,
                        statusColor: statusColor,
                        methodLabel: activeMethodLabel,
                      ),
                    ]
                  : [
                      _buildStepHeader(s),
                      Container(
                        padding: const EdgeInsets.all(18),
                        decoration: BoxDecoration(
                          color: Colors.white,
                          borderRadius: BorderRadius.circular(18),
                          border: Border.all(color: AppColors.n200),
                        ),
                        child: Column(
                          children: [
                            Text(
                              confirm ? 'Nhận tiền từ' : 'Thanh toán cho',
                              style: const TextStyle(
                                color: AppColors.n500,
                                fontSize: 12.5,
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                            const SizedBox(height: 10),
                            Row(
                              mainAxisAlignment: MainAxisAlignment.center,
                              children: [
                                PersonBadge(
                                  confirm ? s.debtorName : s.creditorName,
                                  color: pdfGreen,
                                ),
                                const SizedBox(width: 10),
                                Flexible(
                                  child: Text(
                                    confirm ? s.debtorName : s.creditorName,
                                    style: const TextStyle(
                                      fontSize: 18,
                                      fontWeight: FontWeight.w800,
                                    ),
                                  ),
                                ),
                              ],
                            ),
                            const SizedBox(height: 12),
                            Text(
                              money(s.amount),
                              textAlign: TextAlign.center,
                              style: const TextStyle(
                                fontSize: 32,
                                fontWeight: FontWeight.w800,
                                color: pdfPurple,
                              ),
                            ),
                          ],
                        ),
                      ),
                      const SizedBox(height: 14),
                      _buildFullBillReceiptCard(
                        s,
                        statusText: statusText,
                        statusColor: statusColor,
                        methodLabel: activeMethodLabel,
                      ),
                      const SizedBox(height: 16),
                      if (canPay) ...[
                        _buildPaymentQrBox(s),
                        const Text('CHỌN PHƯƠNG THỨC THANH TOÁN',
                            style: TextStyle(
                                color: pdfMuted,
                                fontWeight: FontWeight.w700,
                                fontSize: 12,
                                letterSpacing: 0.4)),
                        const SizedBox(height: 10),
                        for (final m in _methods)
                          Padding(
                            padding: const EdgeInsets.only(bottom: 8),
                            child: InkWell(
                              borderRadius: BorderRadius.circular(14),
                              onTap: _busy
                                  ? null
                                  : () => setState(() => _method = m.key),
                              child: Container(
                                padding: const EdgeInsets.symmetric(
                                    horizontal: 14, vertical: 12),
                                decoration: BoxDecoration(
                                  color: _method == m.key
                                      ? m.color.withValues(alpha: 0.08)
                                      : Colors.white,
                                  borderRadius: BorderRadius.circular(14),
                                  border: Border.all(
                                    color: _method == m.key
                                        ? m.color
                                        : AppColors.n200,
                                    width: _method == m.key ? 1.5 : 1,
                                  ),
                                ),
                                child: Row(
                                  children: [
                                    CircleAvatar(
                                      radius: 17,
                                      backgroundColor:
                                          m.color.withValues(alpha: 0.12),
                                      child:
                                          Icon(m.icon, size: 18, color: m.color),
                                    ),
                                    const SizedBox(width: 12),
                                    Expanded(
                                      child: Text(
                                        m.label,
                                        style: TextStyle(
                                          fontSize: 14,
                                          fontWeight: _method == m.key
                                              ? FontWeight.w700
                                              : FontWeight.w500,
                                          color: AppColors.n900,
                                        ),
                                      ),
                                    ),
                                    Icon(
                                      _method == m.key
                                          ? Icons.check_circle_rounded
                                          : Icons.radio_button_unchecked_rounded,
                                      color: _method == m.key
                                          ? m.color
                                          : AppColors.n400,
                                      size: 20,
                                    ),
                                  ],
                                ),
                              ),
                            ),
                          ),
                        const SizedBox(height: 6),
                        const Text(
                            'Bấm “Đã thanh toán” sau khi bạn đã trả tiền mặt hoặc chuyển khoản xong.',
                            style: TextStyle(fontSize: 12, color: pdfMuted)),
                      ] else
                        Text(
                            confirm
                                ? 'Kiểm tra kỹ biên lai / tài khoản ngân hàng trước khi xác nhận đã nhận tiền.'
                                : 'Giao dịch đang chờ tài khoản còn lại thực hiện bước tiếp theo.',
                            textAlign: TextAlign.center,
                            style: const TextStyle(color: pdfMuted)),
                    ]),
          bottomNavigationBar: SafeArea(
              child: Padding(
                  padding: const EdgeInsets.all(20),
                  child: FilledButton(
                      onPressed: _busy
                          ? null
                          : _done
                              ? () => Navigator.pop(context)
                              : canPay || confirm
                                  ? () => _submit(confirm)
                                  : () => Navigator.pop(context),
                      child: Text(_busy
                          ? 'Đang xử lý...'
                          : _done
                              ? 'Về quyết toán'
                              : confirm
                                  ? 'Xác nhận đã nhận tiền'
                                  : canPay
                                      ? 'Đã thanh toán'
                                      : 'Đóng')))),
        ));
  }
}
