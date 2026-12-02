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
      if (mounted) setState(() => _done = true);
    } catch (error) {
      if (mounted)
        ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(content: Text('Không thể cập nhật thanh toán: $error')));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final s = widget.settlement;
    final confirm = s.status == 'PAID' && s.creditorId == widget.currentUserId;
    final canPay = s.status == 'PENDING' && s.debtorId == widget.currentUserId;
    return PopScope(
        canPop: !_busy,
        child: Scaffold(
          appBar: AppBar(
              title: Text(_done
                  ? ''
                  : confirm
                      ? 'Xác nhận nhận tiền'
                      : 'Thanh toán')),
          body: ListView(
              padding: const EdgeInsets.all(20),
              children: _done
                  ? [
                      const SizedBox(height: 48),
                      const Center(
                          child: CircleAvatar(
                              radius: 46,
                              backgroundColor: AppColors.successTint,
                              child: CircleAvatar(
                                  radius: 31,
                                  backgroundColor: AppColors.success,
                                  child: Icon(Icons.check,
                                      color: Colors.white, size: 36)))),
                      const SizedBox(height: 30),
                      Text(
                          confirm
                              ? 'Thanh toán hoàn tất!'
                              : 'Đã ghi nhận thanh toán!',
                          textAlign: TextAlign.center,
                          style: const TextStyle(
                              fontSize: 25, fontWeight: FontWeight.w800)),
                      const SizedBox(height: 12),
                      Text(
                          confirm
                              ? 'Bạn đã xác nhận nhận ${money(s.amount)} từ ${s.debtorName}.'
                              : 'Đã báo thanh toán ${money(s.amount)} cho ${s.creditorName}. Đang chờ người nhận xác nhận.',
                          textAlign: TextAlign.center,
                          style: const TextStyle(color: pdfMuted)),
                      const SizedBox(height: 30),
                      Card(
                          child: Padding(
                              padding: const EdgeInsets.all(20),
                              child: Row(children: [
                                const Expanded(
                                    child: Text('Mã giao dịch',
                                        style: TextStyle(color: pdfMuted))),
                                Text('XN${s.id}',
                                    style: const TextStyle(
                                        fontWeight: FontWeight.bold))
                              ]))),
                    ]
                  : [
                      const SizedBox(height: 22),
                      Text(confirm ? 'Nhận tiền từ' : 'Thanh toán cho',
                          textAlign: TextAlign.center,
                          style: const TextStyle(color: pdfMuted)),
                      const SizedBox(height: 14),
                      Row(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            PersonBadge(confirm ? s.debtorName : s.creditorName,
                                color: pdfGreen),
                            const SizedBox(width: 12),
                            Flexible(
                                child: Text(
                                    confirm ? s.debtorName : s.creditorName,
                                    style: const TextStyle(
                                        fontSize: 20,
                                        fontWeight: FontWeight.w800)))
                          ]),
                      const SizedBox(height: 22),
                      Text(money(s.amount),
                          textAlign: TextAlign.center,
                          style: const TextStyle(
                              fontSize: 34,
                              fontWeight: FontWeight.w800,
                              color: pdfPurple)),
                      const SizedBox(height: 42),
                      if (canPay) ...[
                        _buildPaymentQrBox(s),
                        const Text('PHƯƠNG THỨC THANH TOÁN',
                            style: TextStyle(
                                color: pdfMuted,
                                fontWeight: FontWeight.w600,
                                fontSize: 13)),
                        const SizedBox(height: 12),
                        for (final e in const {
                          'CASH': 'Tiền mặt',
                          'BANK_TRANSFER': 'Chuyển khoản ngân hàng',
                          'MOMO': 'Ví MoMo',
                          'ZALOPAY': 'Ví ZaloPay',
                          'OTHER': 'Khác'
                        }.entries)
                          Card(
                              color: _method == e.key
                                  ? AppColors.p50
                                  : Colors.white,
                              shape: RoundedRectangleBorder(
                                  borderRadius: BorderRadius.circular(16),
                                  side: BorderSide(
                                      color: _method == e.key
                                          ? pdfPurple
                                          : AppColors.n200)),
                              child: RadioListTile<String>(
                                  secondary: const CircleAvatar(
                                      radius: 16,
                                      backgroundColor: AppColors.p50),
                                  value: e.key,
                                  groupValue: _method,
                                  controlAffinity:
                                      ListTileControlAffinity.trailing,
                                  activeColor: pdfPurple,
                                  onChanged: _busy
                                      ? null
                                      : (v) => setState(() => _method = v!),
                                  title: Text(e.value,
                                      style: const TextStyle(
                                          fontSize: 14,
                                          fontWeight: FontWeight.w600)))),
                        const SizedBox(height: 12),
                        const Text(
                            'Chọn “Đã thanh toán” sau khi bạn đã trả tiền mặt hoặc chuyển tiền bằng ứng dụng ngân hàng/ví.',
                            style: TextStyle(fontSize: 12, color: pdfMuted)),
                      ] else
                        Text(
                            confirm
                                ? 'Chỉ xác nhận khi bạn thực sự đã nhận tiền.'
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
