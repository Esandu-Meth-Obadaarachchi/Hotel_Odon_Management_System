import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:odon_booking/features/receipts/receipt_alerts.dart';
import 'package:odon_booking/features/receipts/receipt_bell.dart';

void main() {
  testWidgets('the bell shows how many payments are waiting', (tester) async {
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(ReceiptAlerts.channel, (call) async {
      if (call.method != 'getState') return null;
      return {
        'access': true, 'running': true, 'history': '[]', 'raw': '[]',
        'pending': '[{"id":"a","sender":"A","type":"photo","time":1},'
            '{"id":"b","sender":"B","type":"document","time":2}]',
      };
    });
    await tester.pumpWidget(const MaterialApp(home: Scaffold(body: ReceiptBell())));
    await tester.pump(const Duration(milliseconds: 500));
    await tester.pump(const Duration(milliseconds: 500));
    expect(find.descendant(of: find.byType(Badge), matching: find.text('2')), findsOneWidget);
    expect(find.byTooltip('Payments to check: 2 waiting'), findsOneWidget);
    await tester.pumpWidget(const SizedBox());
  });
}
