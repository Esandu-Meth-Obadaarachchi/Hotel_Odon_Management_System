// The real sender, against a fake Google. Uses a key made here for the test.
const test = require('node:test');
const assert = require('node:assert');
const crypto = require('crypto');
const jwt = require('jsonwebtoken');

test('signs in to Google once and sends a data-only, high priority message', async (t) => {
  const { privateKey, publicKey } = crypto.generateKeyPairSync('rsa', {
    modulusLength: 2048,
    privateKeyEncoding: { type: 'pkcs8', format: 'pem' },
    publicKeyEncoding: { type: 'spki', format: 'pem' },
  });
  process.env.FIREBASE_SERVICE_ACCOUNT = JSON.stringify({
    project_id: 'demo', client_email: 'bot@demo', private_key: privateKey,
  });
  const fcm = require('../fcm');
  const calls = [];
  const real = global.fetch;
  t.after(() => { global.fetch = real; });
  let status = 200;
  global.fetch = async (url, options) => {
    calls.push({ url, options });
    if (url.includes('oauth2')) return { ok: true, json: async () => ({ access_token: 'A', expires_in: 3600 }) };
    return { ok: status === 200, status };
  };
  assert.ok(fcm.enabled());
  assert.strictEqual(await fcm.send('tok', { kind: 'new' }, { urgent: true }), true);
  status = 404;
  assert.strictEqual(await fcm.send('tok', { kind: 'new' }, { urgent: true }), false);
  assert.strictEqual(calls.filter((c) => c.url.includes('oauth2')).length, 1);
  const claims = jwt.verify(calls[0].options.body.get('assertion'), publicKey, { audience: 'https://oauth2.googleapis.com/token' });
  assert.strictEqual(claims.iss, 'bot@demo');
  const { message } = JSON.parse(calls[1].options.body);
  assert.strictEqual(message.android.priority, 'HIGH');
  assert.strictEqual(message.notification, undefined);
});
