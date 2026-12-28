import 'dart:async';

import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:odon_booking/shared/widgets/odon_ui.dart';

import 'receipt_alerts.dart';
import 'receipt_debug_screen.dart';

bool _receiptsOpen = false;

/// Opens [ReceiptsScreen] when the payment notification is tapped, whether the
/// app was closed or already running.
void listenForReceiptTaps(GlobalKey<NavigatorState> navigator) {
  if (!ReceiptAlerts.supported) return;

  void open() {
    if (_receiptsOpen) return;
    navigator.currentState?.push(MaterialPageRoute(builder: (_) => const ReceiptsScreen()));
  }

  ReceiptAlerts.channel.setMethodCallHandler((call) async {
    if (call.method == 'openReceipts') open();
  });
  WidgetsBinding.instance.addPostFrameCallback((_) async {
    final tapped = await ReceiptAlerts.channel.invokeMethod<bool>('takeOpenRequest');
    if (tapped == true) open();
  });
}

/// Photos and documents received on WhatsApp Business. Silence stops the ringing;
/// an item stays here until it is cleared.
class ReceiptsScreen extends StatefulWidget {
  const ReceiptsScreen({super.key});

  @override
  State<ReceiptsScreen> createState() => _ReceiptsScreenState();
}

class _ReceiptsScreenState extends State<ReceiptsScreen> {
  ReceiptState? _state;
  String? _error;
  Timer? _timer;

  @override
  void initState() {
    super.initState();
    _receiptsOpen = true;
    _load();
    _timer = Timer.periodic(const Duration(seconds: 2), (_) => _load());
  }

  @override
  void dispose() {
    _receiptsOpen = false;
    _timer?.cancel();
    super.dispose();
  }

  Future<void> _load() async {
    try {
      final state = await ReceiptAlerts.load();
      if (mounted) setState(() { _state = state; _error = null; });
    } catch (e) {
      if (mounted) setState(() => _error = 'Could not read payment alerts: $e');
    }
  }

  Future<void> _do(Future<void> Function() action) async {
    try {
      await action();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('That did not work: $e')));
      }
    }
    await _load();
  }

  Future<void> _clearAll() async {
    final yes = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: const Text('Clear all payments?'),
        content: const Text('Only clear them once each one has been checked. The alarm will stop.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(ctx, true), child: const Text('Clear all')),
        ],
      ),
    );
    if (yes == true) await _do(ReceiptAlerts.clear);
  }

  @override
  Widget build(BuildContext context) {
    final s = _state;
    return Scaffold(
      body: CustomScrollView(
        slivers: [
          LargeTitleSliverAppBar(
            title: 'Payments to check',
            subtitle: 'Photos and documents from WhatsApp Business',
            maxWidth: AppLayout.maxForm,
            actions: [
              IconButton(
                tooltip: 'Debug',
                icon: const Icon(Icons.bug_report_outlined),
                onPressed: () => Navigator.push(context,
                    MaterialPageRoute(builder: (_) => const ReceiptDebugScreen())),
              ),
              const SizedBox(width: 8),
            ],
          ),
          SliverPadding(
            padding: AppLayout.sliverPadding(context,
                maxWidth: AppLayout.maxForm, top: 8, bottom: 32),
            sliver: SliverList.list(children: [
              if (_error != null) InlineBanner(_error!, tone: BannerTone.danger),
              if (s != null) ...[
                ..._setup(s),
                if (s.ringing) ...[
                  const SizedBox(height: 16),
                  FilledButton.icon(
                    onPressed: () => _do(() => ReceiptAlerts.run('silence')),
                    icon: const Icon(Icons.notifications_off_outlined, size: 20),
                    label: const Text('Silence'),
                    style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(52)),
                  ),
                ],
                const SizedBox(height: 16),
                if (s.pending.isEmpty)
                  SurfaceCard(
                    child: Text('Nothing waiting. New photos and documents appear here.',
                        style: AppText.callout),
                  )
                else ...[
                  for (final item in s.pending) ...[_pendingCard(item), const SizedBox(height: 10)],
                  if (s.pending.length > 1)
                    OutlinedButton(onPressed: _clearAll, child: const Text('Clear all')),
                ],
                if (s.history.isNotEmpty) ...[
                  const SizedBox(height: 24),
                  const Eyebrow('Cleared'),
                  const SizedBox(height: 8),
                  SurfaceCard(
                    child: Column(children: [
                      for (final item in s.history.take(30))
                        InfoRow(item.sender, _when(item.clearedAt ?? item.time)),
                    ]),
                  ),
                ],
              ],
            ]),
          ),
        ],
      ),
    );
  }

  /// Whatever still stops the alert from working, most important first.
  List<Widget> _setup(ReceiptState s) => [
        if (!s.access) ...[
          InlineBanner(
            'Allow Odon to read notifications, so it can see WhatsApp photos and documents.',
            tone: BannerTone.danger,
            actionLabel: 'Allow',
            onAction: () => _do(() => ReceiptAlerts.run('openAccessSettings')),
          ),
          const SizedBox(height: 8),
          InlineBanner(
            'Is the switch greyed out (Android 13 or newer)? Open App info, tap the three dots, '
            'then "Allow restricted settings".',
            tone: BannerTone.info,
            actionLabel: 'App info',
            onAction: () => _do(() => ReceiptAlerts.run('openAppInfo')),
          ),
        ] else if (!s.running)
          const InlineBanner(
            'The listener is not running. If this stays, turn notification access off and on again.',
            tone: BannerTone.danger,
          )
        else
          const InlineBanner('Listener is running', tone: BannerTone.success),
        if (!s.notifications) ...[
          const SizedBox(height: 8),
          InlineBanner(
            'Odon notifications are off. The alarm will ring, but nothing will show on screen.',
            tone: BannerTone.warning,
            actionLabel: 'Allow',
            onAction: () => _do(() => ReceiptAlerts.run('allowNotifications')),
          ),
        ],
        if (!s.batteryUnrestricted) ...[
          const SizedBox(height: 8),
          InlineBanner(
            'Battery saving may stop alerts. Choose All apps, then turn it off for Odon. On '
            'Samsung, also add Odon to "Never sleeping apps" in the battery settings.',
            tone: BannerTone.warning,
            actionLabel: 'Open',
            onAction: () => _do(() => ReceiptAlerts.run('openBatterySettings')),
          ),
        ],
      ];

  Widget _pendingCard(ReceiptItem item) => SurfaceCard(
        child: Row(children: [
          IconWell(item.isDocument ? Icons.description_outlined : Icons.photo_outlined,
              color: AppColors.danger),
          const SizedBox(width: 12),
          Expanded(
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(item.sender, style: AppText.bodyStrong),
              Text('${item.isDocument ? 'Document' : 'Photo'} · ${_when(item.time)}',
                  style: AppText.footnote),
            ]),
          ),
          const SizedBox(width: 8),
          FilledButton(
            onPressed: () => _do(() => ReceiptAlerts.clear(item.id)),
            child: const Text('Clear'),
          ),
        ]),
      );

  String _when(DateTime t) => DateFormat('d MMM, h:mm a').format(t);
}
