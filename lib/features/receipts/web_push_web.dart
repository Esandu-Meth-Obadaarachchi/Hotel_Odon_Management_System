import 'dart:js_interop';

// Defined in web/push/push.js.
@JS('odonPush.status')
external JSString _status();

@JS('odonPush.subscribe')
external JSPromise _subscribe(JSString publicKey);

/// unsupported | needsInstall | off | denied | on
String webPushStatus() {
  try {
    return _status().toDart;
  } catch (_) {
    return 'unsupported'; // push.js did not load
  }
}

/// Asks the browser for permission and returns the subscription as JSON.
Future<String> webPushSubscribe(String publicKey) async =>
    ((await _subscribe(publicKey.toJS).toDart) as JSString).toDart;
