/**
 * Payments to check: photos and documents the hotel phone saw on WhatsApp.
 *
 * The Android app detects them and sends sender, type and time (never the file
 * or chat text). Signed-in staff see the same list on every device and can
 * clear it from any of them.
 *
 * Two kinds of caller:
 *  - staff, with their Firebase sign-in. Always required here, whatever
 *    AUTH_ENFORCE says, because the list holds guest names and numbers.
 *  - the hotel phone, with a device key. Its listener runs while the app is
 *    closed, when no Firebase sign-in is at hand. The key only reaches
 *    /receipts/sync, and stops working if its owner loses access.
 *
 * Web push needs no setup: the key pair is made once and kept in the database.
 */

const crypto = require('crypto');
const webpush = require('web-push');
const mongoose = require('mongoose');

const CLEARED_DAYS = 90;
const MAX_ITEMS = 200;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const receiptSchema = new mongoose.Schema({
  id: { type: String, required: true, unique: true }, // made by the phone
  sender: String,
  type: { type: String, enum: ['photo', 'document'] },
  time: Date,
  clearedAt: { type: Date, default: null },
  clearedBy: { type: String, default: null },
  clearedByName: { type: String, default: '' },
});
// Cleared items are deleted after a while; waiting ones never are.
receiptSchema.index({ clearedAt: 1 }, {
  expireAfterSeconds: CLEARED_DAYS * 24 * 60 * 60,
  partialFilterExpression: { clearedAt: { $type: 'date' } },
});
const Receipt = mongoose.model('Receipt', receiptSchema);

const ReceiptDevice = mongoose.model('ReceiptDevice', new mongoose.Schema({
  keyHash: { type: String, required: true, unique: true },
  email: { type: String, required: true },
  createdAt: { type: Date, default: Date.now },
}));

const PushSubscription = mongoose.model('PushSubscription', new mongoose.Schema({
  endpoint: { type: String, required: true, unique: true },
  keys: { p256dh: String, auth: String },
  email: { type: String, required: true },
  updatedAt: { type: Date, default: Date.now },
}));

const PushKeys = mongoose.model('PushKeys', new mongoose.Schema({
  _id: String,
  publicKey: String,
  privateKey: String,
}));

const hash = (key) => crypto.createHash('sha256').update(key).digest('hex');

function toClient(r) {
  return {
    id: r.id,
    sender: r.sender,
    type: r.type,
    time: new Date(r.time).getTime(),
    ...(r.clearedAt && {
      clearedAt: new Date(r.clearedAt).getTime(),
      clearedBy: r.clearedByName || r.clearedBy || '',
    }),
  };
}

let pushKeys = null;
async function getPushKeys() {
  if (!pushKeys) {
    // $setOnInsert: if two servers start together, both end up with one pair.
    pushKeys = await PushKeys.findOneAndUpdate(
      { _id: 'webpush' },
      { $setOnInsert: webpush.generateVAPIDKeys() },
      { upsert: true, new: true }
    ).lean();
  }
  return pushKeys;
}

/** Keeps the well-formed items, ignoring anything else. */
function cleanItems(list) {
  if (!Array.isArray(list)) return [];
  return list.slice(0, MAX_ITEMS).flatMap((i) => {
    if (!i || typeof i.id !== 'string' || !UUID.test(i.id)) return [];
    const time = new Date(Number(i.time));
    if (Number.isNaN(time.getTime())) return [];
    return [{
      id: i.id,
      sender: String(i.sender || 'Unknown sender').slice(0, 120),
      type: i.type === 'document' ? 'document' : 'photo',
      time,
      cleared: i.cleared === true,
    }];
  });
}

/**
 * Adds the routes. [isAllowed] is the live staff list; [sendPush] is replaced
 * in tests.
 */
function mountReceipts(app, { isAllowed, sendPush = webpush.sendNotification }) {
  function requireSignedIn(req, res, next) {
    if (!req.user) return res.status(401).json({ message: 'Sign-in required' });
    next();
  }

  async function requireDevice(req, res, next) {
    try {
      const key = req.get('x-device-key') || '';
      const device = key && await ReceiptDevice.findOne({ keyHash: hash(key) }).lean();
      if (!device || !(await isAllowed(device.email))) {
        return res.status(401).json({ message: 'This phone is not linked' });
      }
      req.device = device;
      next();
    } catch (err) {
      next(err);
    }
  }

  const route = (handler) => async (req, res) => {
    try {
      await handler(req, res);
    } catch (err) {
      console.error('[receipts]', err.message);
      res.status(500).json({ message: 'Could not update payments to check' });
    }
  };

  async function notifyAll(items) {
    const subscriptions = await PushSubscription.find().lean();
    if (!subscriptions.length) return;
    const { publicKey, privateKey } = await getPushKeys();
    const last = items[items.length - 1];
    const payload = JSON.stringify({
      title: items.length === 1 ? 'Payment to check' : `${items.length} payments to check`,
      body: `${last.sender} sent a ${last.type}`,
    });
    await Promise.all(subscriptions.map(async (s) => {
      if (!(await isAllowed(s.email))) return;
      try {
        await sendPush({ endpoint: s.endpoint, keys: s.keys }, payload, {
          vapidDetails: { subject: 'https://hoteltheodon.com', publicKey, privateKey },
          TTL: 24 * 60 * 60,
          urgency: 'high',
          timeout: 10000,
        });
      } catch (err) {
        // 404/410: that browser removed the subscription.
        if (err.statusCode === 404 || err.statusCode === 410) {
          await PushSubscription.deleteOne({ endpoint: s.endpoint });
        } else {
          console.error('[receipts] push failed:', err.statusCode || err.message);
        }
      }
    }));
  }

  // Links the hotel phone. The key is shown once; only its hash is stored.
  app.post('/receipts/devices', requireSignedIn, route(async (req, res) => {
    const key = crypto.randomBytes(32).toString('hex');
    await ReceiptDevice.create({ keyHash: hash(key), email: req.user.email });
    res.status(201).json({ key });
  }));

  // The phone sends what it has; the reply says what was cleared elsewhere.
  app.post('/receipts/sync', requireDevice, route(async (req, res) => {
    const items = cleanItems(req.body && req.body.items);
    const added = [];
    for (const { cleared, ...item } of items) {
      const done = cleared ? { clearedAt: new Date(), clearedBy: req.device.email } : {};
      const result = await Receipt.updateOne(
        { id: item.id }, { $setOnInsert: { ...item, ...done } }, { upsert: true }
      );
      if (result.upsertedCount && !cleared) added.push(item);
      if (!result.upsertedCount && cleared) {
        await Receipt.updateOne({ id: item.id, clearedAt: null }, { $set: done });
      }
    }
    const clearedElsewhere = await Receipt.find({
      id: { $in: items.filter((i) => !i.cleared).map((i) => i.id) },
      clearedAt: { $ne: null },
    }).distinct('id');
    res.json({ received: items.map((i) => i.id), cleared: clearedElsewhere });
    // After the reply, so a slow push service cannot hold up the phone.
    if (added.length) notifyAll(added).catch((e) => console.error('[receipts] push:', e.message));
  }));

  app.get('/receipts', requireSignedIn, route(async (req, res) => {
    const [pending, history] = await Promise.all([
      Receipt.find({ clearedAt: null }).sort({ time: -1 }).lean(),
      Receipt.find({ clearedAt: { $ne: null } }).sort({ clearedAt: -1 }).limit(30).lean(),
    ]);
    res.json({ pending: pending.map(toClient), history: history.map(toClient) });
  }));

  app.post('/receipts/clear', requireSignedIn, route(async (req, res) => {
    const ids = Array.isArray(req.body && req.body.ids)
      ? req.body.ids.filter((i) => typeof i === 'string').slice(0, MAX_ITEMS) : [];
    const result = await Receipt.updateMany(
      { id: { $in: ids }, clearedAt: null },
      { $set: { clearedAt: new Date(), clearedBy: req.user.email, clearedByName: req.user.name } }
    );
    res.json({ cleared: result.modifiedCount });
  }));

  app.get('/receipts/push-key', requireSignedIn, route(async (req, res) => {
    res.json({ publicKey: (await getPushKeys()).publicKey });
  }));

  app.post('/receipts/push-subscriptions', requireSignedIn, route(async (req, res) => {
    const { endpoint, keys } = req.body || {};
    if (typeof endpoint !== 'string' || !endpoint.startsWith('https://') ||
        typeof keys?.p256dh !== 'string' || typeof keys?.auth !== 'string') {
      return res.status(400).json({ message: 'Invalid push subscription' });
    }
    await PushSubscription.updateOne(
      { endpoint },
      { $set: { keys: { p256dh: keys.p256dh, auth: keys.auth }, email: req.user.email, updatedAt: new Date() } },
      { upsert: true }
    );
    res.status(201).json({ message: 'Notifications are on' });
  }));
}

module.exports = { mountReceipts };
