// Runs against a throwaway in-memory MongoDB, never the hotel database.
const test = require('node:test');
const assert = require('node:assert');
const crypto = require('crypto');
const express = require('express');
const mongoose = require('mongoose');
const { MongoMemoryServer } = require('mongodb-memory-server-core');
const { mountReceipts } = require('../receipts');

let mongo, server, base;
const allowed = new Set(['staff@example.com']);
const pushes = [];
let pushError = null;
const woken = [];
const deadTokens = new Set();
const phones = {
  enabled: () => true,
  send: async (token, data, { urgent }) => {
    if (deadTokens.has(token)) return false;
    woken.push({ token, urgent, ...data });
    return true;
  },
};

test.before(async () => {
  mongo = await MongoMemoryServer.create();
  await mongoose.connect(mongo.getUri());
  await Promise.all(Object.values(mongoose.models).map((m) => m.init()));
  const app = express();
  app.use(express.json());
  app.use((req, res, next) => {
    if (req.get('x-test-user')) req.user = { email: req.get('x-test-user'), name: 'Staff' };
    next();
  });
  mountReceipts(app, {
    isAllowed: async (email) => allowed.has(email),
    phones,
    sendPush: async (sub, payload) => {
      if (pushError) throw pushError;
      pushes.push(JSON.parse(payload));
    },
  });
  server = app.listen(0);
  await new Promise((r) => server.once('listening', r));
  base = `http://127.0.0.1:${server.address().port}`;
});

test.after(async () => {
  server.close();
  await mongoose.disconnect();
  await mongo.stop();
});

const staff = { 'x-test-user': 'staff@example.com' };
async function call(method, path, headers, body) {
  const res = await fetch(base + path, {
    method, headers: { 'Content-Type': 'application/json', ...headers },
    body: body && JSON.stringify(body),
  });
  return { status: res.status, body: await res.json().catch(() => null) };
}
const link = async () => ({ 'x-device-key': (await call('POST', '/receipts/devices', staff)).body.key });
const item = (extra) => ({ id: crypto.randomUUID(), sender: 'Guest', type: 'photo', time: Date.now(), ...extra });
const settle = () => new Promise((r) => setTimeout(r, 150));

test('nothing is readable or writable without signing in', async () => {
  for (const [m, p] of [['GET', '/receipts'], ['POST', '/receipts/clear'], ['POST', '/receipts/devices'],
    ['POST', '/receipts/sync'], ['GET', '/receipts/push-key'], ['POST', '/receipts/push-subscriptions']]) {
    assert.strictEqual((await call(m, p, {}, m === 'POST' ? {} : undefined)).status, 401, p);
  }
  assert.strictEqual((await call('GET', '/receipts', await link())).status, 401);
});

test('an item from the phone is listed, then cleared from the web', async () => {
  const phone = await link();
  const a = item({ type: 'document' });
  assert.deepStrictEqual((await call('POST', '/receipts/sync', phone, { items: [a] })).body.cleared, []);
  const list = (await call('GET', '/receipts', staff)).body.pending.find((i) => i.id === a.id);
  assert.deepStrictEqual(list, a);
  await call('POST', '/receipts/clear', staff, { ids: [a.id] });
  assert.deepStrictEqual((await call('POST', '/receipts/sync', phone, { items: [a] })).body.cleared, [a.id]);
  const after = (await call('GET', '/receipts', staff)).body;
  assert.ok(!after.pending.some((i) => i.id === a.id));
  assert.strictEqual(after.history.find((i) => i.id === a.id).clearedBy, 'Staff');
});

test('clearing on the phone clears the web list', async () => {
  const phone = await link();
  const a = item();
  await call('POST', '/receipts/sync', phone, { items: [a] });
  await call('POST', '/receipts/sync', phone, { items: [{ ...a, cleared: true }] });
  assert.ok(!(await call('GET', '/receipts', staff)).body.pending.some((i) => i.id === a.id));
});

test('a repeated sync neither duplicates nor notifies again', async () => {
  await call('POST', '/receipts/push-subscriptions', staff, { endpoint: 'https://push.example/1', keys: { p256dh: 'a', auth: 'b' } });
  const phone = await link();
  const a = item({ sender: 'Repeat' });
  pushes.length = 0;
  await call('POST', '/receipts/sync', phone, { items: [a] });
  await call('POST', '/receipts/sync', phone, { items: [a] });
  await settle();
  assert.deepStrictEqual(pushes, [{ title: 'Payment to check', body: 'Repeat sent a photo' }]);
  assert.strictEqual((await call('GET', '/receipts', staff)).body.pending.filter((i) => i.id === a.id).length, 1);
});

test('removing someone from the staff list stops their phone and notifications', async () => {
  const phone = await link();
  allowed.clear();
  assert.strictEqual((await call('POST', '/receipts/sync', phone, { items: [item()] })).status, 401);
  allowed.add('staff@example.com');
});

test('a dead push subscription is dropped and malformed items are ignored', async () => {
  const phone = await link();
  pushError = Object.assign(new Error('gone'), { statusCode: 410 });
  const res = await call('POST', '/receipts/sync', phone, { items: [{ id: { $ne: null } }, null, item()] });
  await settle();
  pushError = null;
  assert.strictEqual(res.body.received.length, 1);
  assert.strictEqual(await mongoose.models.PushSubscription.countDocuments(), 0);
});

test('a new payment wakes every other phone once, and a clear tells them to stop', async () => {
  const [hotel, second, third] = [await link(), await link(), await link()];
  const sync = (phone, pushToken, items = []) => call('POST', '/receipts/sync', phone, { items, pushToken });
  await sync(hotel, 'T-hotel'); await sync(second, 'T-2'); await sync(third, 'T-3');
  woken.length = 0;
  const a = item({ sender: 'Ring', type: 'document' });
  await sync(hotel, 'T-hotel', [a]);
  await sync(hotel, 'T-hotel', [a]);
  await settle();
  assert.deepStrictEqual(woken.map((w) => w.token).sort(), ['T-2', 'T-3']);
  assert.deepStrictEqual(woken[0], {
    token: woken[0].token, urgent: true, kind: 'new', id: a.id, sender: 'Ring', type: 'document', time: String(a.time),
  });

  woken.length = 0;
  await sync(second, 'T-2', [{ ...a, cleared: true }]);
  await settle();
  assert.deepStrictEqual(woken.map((w) => [w.token, w.kind]).sort(), [['T-3', 'cleared'], ['T-hotel', 'cleared']]);

  const b = item();
  deadTokens.add('T-3');
  await sync(hotel, 'T-hotel', [b]);
  await settle();
  woken.length = 0;
  deadTokens.clear();
  await call('POST', '/receipts/clear', staff, { ids: [b.id, 'nonsense'] });
  await settle();
  assert.deepStrictEqual(woken.map((w) => [w.token, w.id]).sort(), [['T-2', b.id], ['T-hotel', b.id]]);
});

test('a phone that asks learns what is waiting and whether it is recent', async () => {
  const [hotel, second] = [await link(), await link()];
  const [fresh, old] = [item(), item()];
  await call('POST', '/receipts/sync', hotel, { items: [fresh, old] });
  await mongoose.models.Receipt.updateOne({ id: old.id }, { $set: { createdAt: new Date(Date.now() - 3600e3) } });
  const reply = (await call('POST', '/receipts/sync', second, { items: [] })).body;
  assert.strictEqual(reply.pending.find((i) => i.id === fresh.id).fresh, true);
  assert.strictEqual(reply.pending.find((i) => i.id === old.id).fresh, false);
  assert.strictEqual(reply.wakes, false); // it has not sent a token
});
