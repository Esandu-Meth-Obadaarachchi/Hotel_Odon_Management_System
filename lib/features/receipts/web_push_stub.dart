String webPushStatus() => 'unsupported';
Future<String> webPushSubscribe(String publicKey) async =>
    throw UnsupportedError('Browser notifications are only on the web');
