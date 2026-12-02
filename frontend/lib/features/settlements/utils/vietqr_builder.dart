// Trách nhiệm file: Sinh chuỗi VietQR chuẩn EMVCo NAPAS 247 và kiểm tra vòng đời hiệu lực mã QR.

class VietBankOption {
  final String bin;
  final String shortName;

  const VietBankOption(this.bin, this.shortName);
}

const List<VietBankOption> kVietBankOptions = [
  VietBankOption('970422', 'MB Bank'),
  VietBankOption('970436', 'Vietcombank'),
  VietBankOption('970415', 'VietinBank'),
  VietBankOption('970418', 'BIDV'),
  VietBankOption('970407', 'Techcombank'),
  VietBankOption('970416', 'ACB'),
  VietBankOption('970423', 'TPBank'),
  VietBankOption('970432', 'VPBank'),
  VietBankOption('970405', 'Agribank'),
  VietBankOption('970403', 'Sacombank'),
];

class VietQrBuilder {
  static String _tlv(String id, String value) {
    final len = value.length.toString().padLeft(2, '0');
    return '$id$len$value';
  }

  /// Tính mã kiểm tra CRC16-CCITT (0xFFFF, đa thức 0x1021) theo chuẩn EMVCo.
  static String crc16Ccitt(String input) {
    var crc = 0xFFFF;
    for (final codeUnit in input.codeUnits) {
      crc ^= (codeUnit << 8);
      for (var i = 0; i < 8; i++) {
        if ((crc & 0x8000) != 0) {
          crc = ((crc << 1) ^ 0x1021) & 0xFFFF;
        } else {
          crc = (crc << 1) & 0xFFFF;
        }
      }
    }
    return crc.toRadixString(16).toUpperCase().padLeft(4, '0');
  }

  /// Tạo chuỗi VietQR động cho chuyển khoản nhanh NAPAS 247.
  static String build({
    required String bankBin,
    required String accountNumber,
    required int amountVnd,
    required String purpose,
  }) {
    final cleanBin = bankBin.trim();
    final cleanAccount = accountNumber.trim();
    final cleanPurpose =
        purpose.replaceAll(RegExp(r'[^A-Za-z0-9 ]'), '').trim();
    final boundedPurpose =
        cleanPurpose.length > 25 ? cleanPurpose.substring(0, 25) : cleanPurpose;

    final beneficiaryInfo = _tlv('00', cleanBin) + _tlv('01', cleanAccount);
    final consumerAccountInfo = _tlv('00', 'A000000727') +
        _tlv('01', beneficiaryInfo) +
        _tlv('02', 'QRIBFTTA');

    final additionalData =
        boundedPurpose.isNotEmpty ? _tlv('08', boundedPurpose) : '';

    final payloadWithoutCrc = _tlv('00', '01') +
        _tlv('01', amountVnd > 0 ? '12' : '11') +
        _tlv('38', consumerAccountInfo) +
        _tlv('53', '704') +
        (amountVnd > 0 ? _tlv('54', amountVnd.toString()) : '') +
        _tlv('58', 'VN') +
        (additionalData.isNotEmpty ? _tlv('62', additionalData) : '') +
        '6304';

    return payloadWithoutCrc + crc16Ccitt(payloadWithoutCrc);
  }

  /// Mã QR chỉ còn hiệu lực khi giao dịch đang PENDING và chưa quá hạn TTL.
  static bool isQrActive({
    required String status,
    DateTime? expiresAt,
    DateTime? now,
  }) {
    if (status.toUpperCase() != 'PENDING') return false;
    if (expiresAt == null) return true;
    return (now ?? DateTime.now()).isBefore(expiresAt);
  }
}

