import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:odon_booking/shared/widgets/odon_ui.dart';

import 'receipt_alerts.dart';
import 'receipt_center.dart';
import 'receipt_debug_screen.dart';
import 'web_push.dart';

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
  final _center = ReceiptCenter.instance;
  String _push = 'unsupported';
  String? _pushKey;
  bool _askedAccess = false;

  @override
  void initState() {
    super.initState();
    _receiptsOpen = true;
    _center.addListener(_changed);
    _loadPush();
  }

  @override
  void dispose() {
    _receiptsOpen = false;
    _center.removeListener(_changed);
    super.dispose();
  }

  void _changed() {
    if (mounted) setState(() {});
  }

  /// The key is fetched before the tap: Safari only shows its permission
  /// question straight after one.
  Future<void> _loadPush() async {
    _push = webPushStatus();
    if (_push != 'off') return;
    try {
      final key = await _center.pushKey();
      if (mounted) setState(() => _pushKey = key);
    } catch (e) {
      debugPrint('[receipts] push key: $e');
    }
  }

  Future<void> _turnOnPush() async {
    await _do(() => _center.turnOnPush(_pushKey!));
    if (mounted) setState(() => _push = webPushStatus());
  }

  Future<void> _do(Future<void> Function() action) async {
    try {
      await action();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('That did not work: $e')));
      }
    }
    await _center.refresh();
  }

  Future<void> _clearAll(List<ReceiptItem> items) async {
    final yes = await showDialog<bool>(
      context: context,
      builder: (ctx) => AlertDialog(
        title: Text('Clear all ${items.length} payments?'),
        content: const Text('Only clear them once each one has been dealt with.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(ctx, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(ctx, true), child: const Text('Clear all')),
        ],
      ),
    );
    // Only the ones that were on screen: a payment arriving meanwhile stays.
    if (yes == true) await _do(() => _center.clear(items));
  }

  @override
  Widget build(BuildContext context) {
    final s = _center.phone;
    final pending = _center.pending;
    final history = _center.history;
    return Scaffold(
      body: CustomScrollView(
        slivers: [
          LargeTitleSliverAppBar(
            title: 'Payments to check',
            subtitle: 'Photos and documents from WhatsApp Business',
            maxWidth: AppLayout.maxForm,
            actions: [
              if (s != null) IconButton(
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
              if (!_center.loaded)
                const Padding(padding: EdgeInsets.all(40), child: LoadingView())
              else ...[
                if (s != null) ..._setup(s),
                if (_center.problem != null) ...[
                  const SizedBox(height: 8),
                  InlineBanner(_center.problem!, tone: BannerTone.warning),
                ],
                ..._pushSetup(),
                if (s != null && s.ringing) ...[
                  const SizedBox(height: 16),
                  FilledButton.icon(
                    onPressed: () => _do(() => ReceiptAlerts.run('silence')),
                    icon: const Icon(Icons.notifications_off_outlined, size: 20),
                    label: const Text('Silence'),
                    style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(52)),
                  ),
                ],
                const SizedBox(height: 16),
                if (pending.isEmpty)
                  SurfaceCard(
                    child: Text('Nothing waiting. New photos and documents appear here.',
                        style: AppText.callout),
                  )
                else ...[
                  for (final item in pending) ...[_pendingCard(item), const SizedBox(height: 10)],
                  if (pending.length > 1)
                    OutlinedButton(onPressed: () => _clearAll(pending), child: const Text('Clear all')),
                ],
                if (history.isNotEmpty) ...[
                  const SizedBox(height: 24),
                  const Eyebrow('Cleared'),
                  const SizedBox(height: 8),
                  SurfaceCard(
                    child: Column(children: [
                      for (final item in history.take(30))
                        InfoRow(
                            item.sender,
                            [
                              _when(item.clearedAt ?? item.time),
                              if (item.clearedBy.isNotEmpty) item.clearedBy,
                            ].join(' · ')),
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
          if (!s.isReader && s.linked) ...[
            s.wakeable
                ? const InlineBanner('This phone rings when the hotel phone finds a payment',
                    tone: BannerTone.success)
                : const InlineBanner(
                    'This phone rings only while Odon is open. Ringing while it is closed '
                    'still has to be set up on the server.',
                    tone: BannerTone.warning,
                  ),
            const SizedBox(height: 8),
          ],
          InlineBanner(
            s.isReader
                ? 'Allow Odon to read notifications, so it can see WhatsApp photos and documents.'
                : 'Only for the phone with the hotel\'s WhatsApp Business: allow Odon to read '
                    'notifications. Leave it off on other phones.',
            tone: s.isReader ? BannerTone.danger : BannerTone.info,
            actionLabel: 'Allow',
            onAction: () {
              setState(() => _askedAccess = true);
              _do(() => ReceiptAlerts.run('openAccessSettings'));
            },
          ),
          if (s.isReader || _askedAccess) const SizedBox(height: 8),
          if (s.isReader || _askedAccess) InlineBanner(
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

  /// Browser notifications: the web app only.
  List<Widget> _pushSetup() {
    final banner = switch (_push) {
      'needsInstall' => const InlineBanner(
          'For notifications on iPhone: tap Share, then "Add to Home Screen". '
          'Open Odon from that icon and come back here.',
          tone: BannerTone.info,
        ),
      'off' when _pushKey != null => InlineBanner(
          'Get a notification here when a payment arrives.',
          tone: BannerTone.info,
          actionLabel: 'Turn on',
          onAction: _turnOnPush,
        ),
      'denied' => const InlineBanner(
          'Notifications are blocked for this site. Allow them in the device or browser settings.',
          tone: BannerTone.warning,
        ),
      'on' => const InlineBanner('Notifications are on for this device', tone: BannerTone.success),
      _ => null,
    };
    return [if (banner != null) ...[const SizedBox(height: 8), banner]];
  }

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
            onPressed: () => _do(() => _center.clear([item])),
            child: const Text('Clear'),
          ),
        ]),
      );

  String _when(DateTime t) => DateFormat('d MMM, h:mm a').format(t);
}
