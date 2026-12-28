// Shows payment notifications while the web app is closed. Caches nothing.
self.addEventListener('install', () => self.skipWaiting());

self.addEventListener('push', (event) => {
  let data = {};
  try { data = event.data.json(); } catch (e) { /* show the default text */ }
  event.waitUntil(self.registration.showNotification(data.title || 'Payment to check', {
    body: data.body || 'Open Odon to see it',
    icon: '/icons/Icon-192.png',
  }));
});

self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  event.waitUntil((async () => {
    const open = await clients.matchAll({ type: 'window', includeUncontrolled: true });
    if (open.length) return open[0].focus();
    return clients.openWindow('/');
  })());
});
