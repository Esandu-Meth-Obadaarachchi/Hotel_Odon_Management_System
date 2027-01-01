import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:odon_booking/core/api/api_service.dart';
import 'package:odon_booking/features/receipts/receipt_alerts.dart';
import 'package:odon_booking/features/receipts/receipt_center.dart';

Map<String, dynamic> _item(String id, int time) =>
    {'id': id, 'sender': 'Guest $id', 'type': 'photo', 'time': time};

class _FakeApi extends ApiService {
  Map<String, dynamic>? receipts;
  final cleared = <String>[];
  @override
  Future<Map<String, dynamic>?> fetchReceipts() async => receipts;
  @override
  Future<void> clearReceipts(List<String> ids) async => cleared.addAll(ids);
  @override
  Future<String> linkReceiptDevice() async => 'key';
}

void main() {
  testWidgets('web and iPhone show and clear the server list', (tester) async {
    debugDefaultTargetPlatformOverride = TargetPlatform.iOS;
    final api = _FakeApi()..receipts = {'pending': [_item('a', 1), _item('b', 2)], 'history': []};
    final center = ReceiptCenter(api: api);
    await center.refresh();
    expect(center.pending.length, 2);
    api.receipts = {'pending': [_item('b', 2)], 'history': []};
    await center.clear([center.pending.firstWhere((i) => i.id == 'a')]);
    expect(api.cleared, ['a']);
    expect(center.pending.single.id, 'b');
    debugDefaultTargetPlatformOverride = null;
  });

  testWidgets('the phone keeps working when the server has no such route', (tester) async {
    final calls = <String>[];
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(ReceiptAlerts.channel, (call) async {
      calls.add(call.method);
      if (call.method != 'getState') return null;
      return {
        'access': true, 'running': true, 'linked': false,
        'pending': '[{"id":"p","sender":"Guest","type":"document","time":5}]',
        // Cleared here, but the server has not heard yet.
        'history': '[{"id":"q","sender":"Guest","type":"photo","time":4,"clearedAt":6}]',
        'raw': '[]',
      };
    });
    final api = _FakeApi();
    final center = ReceiptCenter(api: api);
    await center.refresh();
    expect(center.pending.single.id, 'p');
    expect(center.problem, contains('server needs its update'));
    expect(calls, isNot(contains('link')));

    api.receipts = {'pending': [_item('p', 5), _item('q', 4), _item('other', 9)], 'history': []};
    final later = ReceiptCenter(api: api);
    await later.refresh();
    expect(later.pending.map((i) => i.id), ['other', 'p']);
    expect(calls, contains('link'));
  });

  testWidgets('a phone that does not read WhatsApp links itself so it can ring', (tester) async {
    final calls = <String>[];
    var linked = false;
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(ReceiptAlerts.channel, (call) async {
      calls.add(call.method);
      if (call.method == 'link') linked = true;
      if (call.method != 'getState') return null;
      return {'access': false, 'linked': linked, 'pending': '[]', 'history': '[]', 'raw': '[]'};
    });
    final api = _FakeApi()..receipts = {'pending': [], 'history': []};
    await ReceiptCenter(api: api).refresh();
    expect(calls, contains('link'));
    calls.clear();
    await ReceiptCenter(api: api).refresh();
    expect(calls, contains('sync')); // asks the server for anything it missed
    expect(calls, isNot(contains('link')));
  });
}
