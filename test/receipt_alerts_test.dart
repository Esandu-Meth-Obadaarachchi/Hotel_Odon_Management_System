import 'package:flutter/services.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:odon_booking/features/receipts/receipt_alerts.dart';
import 'package:odon_booking/features/receipts/receipts_screen.dart';

void main() {
  testWidgets('an item stays listed until Clear is pressed', (tester) async {
    var pending = '[{"id":"a","sender":"Test Guest","type":"photo","time":1700000000000}]';
    var history = '[]';
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(ReceiptAlerts.channel,
        (MethodCall call) async {
      if (call.method == 'clear') {
        expect(call.arguments, {'id': 'a'});
        history = pending;
        pending = '[]';
        return null;
      }
      return {
        'access': true, 'running': true, 'notifications': true, 'batteryUnrestricted': true,
        'includePersonal': false, 'capture': false,
        'pending': pending, 'history': history, 'raw': '[]',
      };
    });

    await tester.pumpWidget(const MaterialApp(home: ReceiptsScreen()));
    await tester.pump();
    await tester.pump(const Duration(seconds: 3));
    expect(find.text('Test Guest'), findsOneWidget);
    expect(find.text('Clear'), findsOneWidget);
    expect(find.text('Listener is running'), findsOneWidget);

    await tester.tap(find.text('Clear'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 500));
    expect(find.text('Clear'), findsNothing);
    expect(find.textContaining('Nothing waiting'), findsOneWidget);

    await tester.pumpWidget(const SizedBox()); // stops the refresh timer
  });
}
