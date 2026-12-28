import 'dart:async';

import 'package:flutter/widgets.dart';
import 'package:odon_booking/core/api/api_service.dart';

import 'receipt_alerts.dart';
import 'web_push.dart';

/// The one list of payments to check, behind both the bell and the screen.
///
/// On the hotel phone it joins what the phone detected with what the server
/// holds, so it still works offline. Everywhere else it is the server's list.
/// It refreshes only while something on screen is listening.
class ReceiptCenter extends ChangeNotifier with WidgetsBindingObserver {
  ReceiptCenter({ApiService? api}) : _api = api ?? ApiService();

  static final instance = ReceiptCenter();

  static const _tick = Duration(seconds: 3);
  static const _serverEvery = Duration(seconds: 15);

  final ApiService _api;

  /// This phone's own state. Null on the web.
  ReceiptState? phone;

  /// Why the server's list is missing, or null when all is well.
  String? problem;
  bool loaded = false;

  List<ReceiptItem> _serverPending = const [];
  List<ReceiptItem> _serverHistory = const [];
  Timer? _timer;
  DateTime? _askedServer;
  bool _serverBusy = false;
  bool _pushChecked = false;

  List<ReceiptItem> get pending {
    final phone = this.phone;
    if (phone == null) return _serverPending;
    // The phone's word wins: it may have cleared something not yet synced.
    final known = {...phone.pending, ...phone.history}.map((i) => i.id).toSet();
    return [...phone.pending, ..._serverPending.where((i) => !known.contains(i.id))]
      ..sort((a, b) => b.time.compareTo(a.time));
  }

  List<ReceiptItem> get history =>
      _serverHistory.isNotEmpty ? _serverHistory : phone?.history ?? const [];

  @override
  void addListener(VoidCallback listener) {
    final first = !hasListeners;
    super.addListener(listener);
    if (first) {
      WidgetsBinding.instance.addObserver(this);
      _start();
    }
  }

  @override
  void removeListener(VoidCallback listener) {
    super.removeListener(listener);
    if (!hasListeners) {
      WidgetsBinding.instance.removeObserver(this);
      _timer?.cancel();
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _start();
    } else if (state == AppLifecycleState.paused || state == AppLifecycleState.hidden) {
      _timer?.cancel();
    }
  }

  void _start() {
    _timer?.cancel();
    _askedServer = null;
    _timer = Timer.periodic(_tick, (_) => refresh());
    scheduleMicrotask(refresh);
  }

  Future<void> refresh() async {
    if (ReceiptAlerts.supported) {
      try {
        phone = await ReceiptAlerts.load();
        loaded = true;
        _changed();
      } catch (e) {
        debugPrint('[receipts] phone: $e');
      }
    }
    final asked = _askedServer;
    if (asked == null || DateTime.now().difference(asked) >= _serverEvery) await _refreshServer();
  }

  // Not awaited by anything the user is waiting for: a slow network must not
  // hold up the phone's own list.
  Future<void> _refreshServer() async {
    if (_serverBusy) return;
    _serverBusy = true;
    _askedServer = DateTime.now();
    try {
      final data = await _api.fetchReceipts();
      if (data == null) {
        problem = 'The server needs its update before payments are shared between devices.';
      } else {
        _serverPending = _items(data['pending']);
        _serverHistory = _items(data['history']);
        problem = null;
        await _link();
        await _keepPush();
      }
    } on ApiAuthException {
      problem = 'Sign in to share payments between devices.';
    } catch (e) {
      debugPrint('[receipts] server: $e');
      problem = 'Could not reach the server. This list may be out of date.';
    } finally {
      _serverBusy = false;
      loaded = true;
      _changed();
    }
  }

  Future<void> _link() async {
    final phone = this.phone;
    // Only the phone that reads WhatsApp has anything to send.
    if (phone == null || !phone.access) return;
    if (!phone.linked) {
      await ReceiptAlerts.link(await _api.linkReceiptDevice(), _api.baseUrl);
    } else {
      await ReceiptAlerts.run('sync');
    }
  }

  /// Browsers may replace a subscription, so send the current one once a visit.
  Future<void> _keepPush() async {
    if (_pushChecked || webPushStatus() != 'on') return;
    _pushChecked = true;
    try {
      await turnOnPush(await _api.fetchPushKey());
    } catch (e) {
      debugPrint('[receipts] push: $e');
    }
  }

  Future<String> pushKey() => _api.fetchPushKey();

  Future<void> turnOnPush(String key) async =>
      _api.savePushSubscription(await webPushSubscribe(key));

  /// Clears [items] everywhere. Throws when the server could not be told about
  /// an item only it holds.
  Future<void> clear(List<ReceiptItem> items) async {
    final here = phone?.pending.map((i) => i.id).toSet() ?? const <String>{};
    for (final item in items.where((i) => here.contains(i.id))) {
      await ReceiptAlerts.clear(item.id); // the phone tells the server itself
    }
    final elsewhere = [for (final i in items) if (!here.contains(i.id)) i.id];
    if (elsewhere.isNotEmpty) await _api.clearReceipts(elsewhere);
    final gone = items.map((i) => i.id).toSet();
    _serverPending = [for (final i in _serverPending) if (!gone.contains(i.id)) i];
    _askedServer = null;
    await refresh();
  }

  void _changed() {
    if (hasListeners) notifyListeners();
  }

  static List<ReceiptItem> _items(Object? list) => [
        for (final i in list as List? ?? const [])
          ReceiptItem.fromJson(Map<String, dynamic>.from(i as Map)),
      ];
}
