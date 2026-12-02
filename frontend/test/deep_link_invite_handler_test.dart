import 'package:flutter_test/flutter_test.dart';
import 'package:split_debt/core/navigation/deep_link_invite_handler.dart';

void main() {
  group('extractInviteCodeFromUri', () {
    test('extracts invite code from splitdebt://join/<code>', () {
      final uri = Uri.parse('splitdebt://join/GR-9A8B2C');
      expect(extractInviteCodeFromUri(uri), 'GR-9A8B2C');
    });

    test('extracts invite code from https join url with query', () {
      final uri = Uri.parse('https://splitdebt.app/join/ABC123?ref=qr');
      expect(extractInviteCodeFromUri(uri), 'ABC123');
    });

    test('returns null for unrelated uri or empty code', () {
      expect(extractInviteCodeFromUri(Uri.parse('splitdebt://join')), isNull);
      expect(extractInviteCodeFromUri(Uri.parse('splitdebt://join/')), isNull);
      expect(extractInviteCodeFromUri(Uri.parse('https://google.com')), isNull);
    });
  });
}

