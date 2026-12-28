import 'dart:async';
import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:odon_booking/shared/widgets/odon_ui.dart';

import 'receipt_alerts.dart';

/// Shows WhatsApp notifications exactly as Android delivers them, so the photo
/// and document rules can be checked against real messages. Nothing shown here
/// is saved or sent anywhere.
class ReceiptDebugScreen extends StatefulWidget {
  const ReceiptDebugScreen({super.key});

  @override
  State<ReceiptDebugScreen> createState() => _ReceiptDebugScreenState();
}

class _ReceiptDebugScreenState extends State<ReceiptDebugScreen> {
  ReceiptState? _state;
  Timer? _timer;

  @override
  void initState() {
    super.initState();
    _load();
    _timer = Timer.periodic(const Duration(seconds: 2), (_) => _load());
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  Future<void> _load() async {
    try {
      final state = await ReceiptAlerts.load();
      if (mounted) setState(() => _state = state);
    } catch (e) {
      debugPrint('[receipts] $e');
    }
  }

  Future<void> _do(Future<void> action) async {
    await action;
    await _load();
  }

  static String _pretty(Map<String, dynamic> entry) =>
      const JsonEncoder.withIndent('  ').convert(entry);

  @override
  Widget build(BuildContext context) {
    final s = _state;
    return Scaffold(
      appBar: AppBar(title: const Text('Notification debug')),
      body: s == null
          ? const LoadingView()
          : ListView(
              padding: const EdgeInsets.all(16),
              children: [
                SurfaceCard(
                  child: Column(children: [
                    SwitchListTile(
                      contentPadding: EdgeInsets.zero,
                      title: const Text('Record notifications'),
                      subtitle: const Text(
                          'Can include chat messages. Kept in memory only; turns off after 30 minutes.'),
                      value: s.capture,
                      onChanged: (on) => _do(ReceiptAlerts.set('setCapture', on)),
                    ),
                    SwitchListTile(
                      contentPadding: EdgeInsets.zero,
                      title: const Text('Also use normal WhatsApp'),
                      subtitle: const Text('For testing. Photos sent there will ring too.'),
                      value: s.includePersonal,
                      onChanged: (on) => _do(ReceiptAlerts.set('setIncludePersonal', on)),
                    ),
                  ]),
                ),
                const SizedBox(height: 12),
                Row(children: [
                  Expanded(
                    child: OutlinedButton(
                      onPressed: () => _do(ReceiptAlerts.run('testAlert')),
                      child: const Text('Test the alarm'),
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: OutlinedButton(
                      onPressed: s.raw.isEmpty ? null : () => _do(ReceiptAlerts.run('clearRaw')),
                      child: const Text('Empty this list'),
                    ),
                  ),
                ]),
                const SizedBox(height: 16),
                if (s.raw.isEmpty)
                  Text('Nothing recorded yet. Turn on recording, then send a photo and a PDF to '
                      'the hotel number from another phone.', style: AppText.callout),
                for (final entry in s.raw) ...[
                  SurfaceCard(
                    child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                      SelectableText(_pretty(entry),
                          style: const TextStyle(fontFamily: 'monospace', fontSize: 12)),
                      Align(
                        alignment: Alignment.centerRight,
                        child: TextButton.icon(
                          onPressed: () => Clipboard.setData(ClipboardData(text: _pretty(entry))),
                          icon: const Icon(Icons.copy_rounded, size: 16),
                          label: const Text('Copy'),
                        ),
                      ),
                    ]),
                  ),
                  const SizedBox(height: 10),
                ],
              ],
            ),
    );
  }
}
