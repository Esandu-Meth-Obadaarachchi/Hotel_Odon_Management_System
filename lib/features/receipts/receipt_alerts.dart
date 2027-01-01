import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

/// One photo or document that arrived on WhatsApp.
class ReceiptItem {
  ReceiptItem.fromJson(Map<String, dynamic> j)
      : id = j['id'] as String,
        sender = j['sender'] as String,
        isDocument = j['type'] == 'document',
        time = DateTime.fromMillisecondsSinceEpoch(j['time'] as int),
        clearedAt = j['clearedAt'] == null
            ? null
            : DateTime.fromMillisecondsSinceEpoch(j['clearedAt'] as int),
        clearedBy = j['clearedBy'] as String? ?? '';

  final String id;
  final String sender;
  final bool isDocument;
  final DateTime time;
  final DateTime? clearedAt;
  final String clearedBy;
}

/// Everything the Android side reports, read in one call.
class ReceiptState {
  ReceiptState.fromMap(Map<String, dynamic> m)
      : access = m['access'] == true,
        isReader = m['isReader'] == true,
        wakeable = m['wakeable'] == true,
        running = m['running'] == true,
        notifications = m['notifications'] == true,
        batteryUnrestricted = m['batteryUnrestricted'] == true,
        includePersonal = m['includePersonal'] == true,
        capture = m['capture'] == true,
        ringing = m['ringing'] == true,
        linked = m['linked'] == true,
        pending = _items(m['pending']),
        history = _items(m['history']),
        raw = _maps(m['raw']);

  final bool access;

  /// True once this phone has been set up to read WhatsApp. The other phones
  /// ring for what it finds.
  final bool isReader;

  /// True when the server can ring this phone while Odon is closed.
  final bool wakeable;
  final bool running;
  final bool notifications;
  final bool batteryUnrestricted;
  final bool includePersonal;
  final bool capture;
  final bool ringing;

  /// True once this phone shares its list with the server.
  final bool linked;

  /// Both newest first.
  final List<ReceiptItem> pending;
  final List<ReceiptItem> history;
  final List<Map<String, dynamic>> raw;

  static List<Map<String, dynamic>> _maps(Object? json) =>
      (jsonDecode(json as String? ?? '[]') as List).cast<Map<String, dynamic>>();

  static List<ReceiptItem> _items(Object? json) =>
      _maps(json).map(ReceiptItem.fromJson).toList().reversed.toList();
}

/// Talks to the Android listener (android/app/src/main/kotlin). The listener
/// and the alarm run without Flutter, so they work with the app closed.
class ReceiptAlerts {
  static const channel = MethodChannel('odon/receipts');

  static bool get supported =>
      !kIsWeb && defaultTargetPlatform == TargetPlatform.android;

  static Future<ReceiptState> load() async => ReceiptState.fromMap(
      (await channel.invokeMapMethod<String, dynamic>('getState'))!);

  /// Clears one item, or every item when [id] is null.
  static Future<void> clear([String? id]) => channel.invokeMethod('clear', {'id': id});

  static Future<void> link(String key, String baseUrl) =>
      channel.invokeMethod('link', {'key': key, 'baseUrl': baseUrl});

  static Future<void> set(String method, bool on) => channel.invokeMethod(method, {'on': on});

  static Future<void> run(String method) => channel.invokeMethod(method);
}
