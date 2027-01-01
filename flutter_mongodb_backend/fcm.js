/**
 * Wakes the Android phones through Firebase Cloud Messaging (free).
 *
 * Env:
 *   FIREBASE_SERVICE_ACCOUNT  the whole service-account JSON from the Firebase
 *                             console. Optional: without it nothing is sent,
 *                             and phones ring only while Odon is open.
 */

const jwt = require('jsonwebtoken');

const SCOPE = 'https://www.googleapis.com/auth/firebase.messaging';
const TOKEN_URL = 'https://oauth2.googleapis.com/token';

let account = null;
try {
  const raw = process.env.FIREBASE_SERVICE_ACCOUNT;
  if (raw) {
    const parsed = JSON.parse(raw);
    if (parsed.project_id && parsed.client_email && parsed.private_key) account = parsed;
  }
  if (raw && !account) console.error('[fcm] FIREBASE_SERVICE_ACCOUNT is missing fields');
} catch (err) {
  // Never print the value: it holds a private key.
  console.error('[fcm] FIREBASE_SERVICE_ACCOUNT is not valid JSON');
}

const enabled = () => account !== null;

let access = { token: null, expires: 0 };
async function accessToken() {
  if (access.token && Date.now() < access.expires) return access.token;
  const assertion = jwt.sign({ scope: SCOPE }, account.private_key, {
    algorithm: 'RS256', issuer: account.client_email, audience: TOKEN_URL, expiresIn: '1h',
  });
  const res = await fetch(TOKEN_URL, {
    method: 'POST',
    body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion }),
    signal: AbortSignal.timeout(10000),
  });
  if (!res.ok) throw new Error(`Google sign-in for FCM failed (${res.status})`);
  const body = await res.json();
  access = { token: body.access_token, expires: Date.now() + (body.expires_in - 300) * 1000 };
  return access.token;
}

/**
 * Sends [data] (string values only) to one phone. Resolves false when that
 * token no longer exists, so the caller can forget it.
 */
async function send(token, data, { urgent }) {
  const res = await fetch(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${await accessToken()}`, 'Content-Type': 'application/json' },
    // Data only: the app rings itself, which a plain notification cannot do.
    body: JSON.stringify({
      message: { token, data, android: { priority: urgent ? 'HIGH' : 'NORMAL', ttl: '86400s' } },
    }),
    signal: AbortSignal.timeout(10000),
  });
  if (res.status === 404) return false;
  if (!res.ok) throw new Error(`FCM answered ${res.status}`);
  return true;
}

module.exports = { enabled, send };
