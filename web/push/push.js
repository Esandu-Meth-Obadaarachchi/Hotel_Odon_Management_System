// Browser notifications for new payments. Called from
// lib/features/receipts/web_push_web.dart.
window.odonPush = {
  // unsupported | needsInstall | off | denied | on
  status() {
    const ios = /iPhone|iPad|iPod/.test(navigator.userAgent) ||
      (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
    const installed = navigator.standalone === true ||
      matchMedia('(display-mode: standalone)').matches;
    // Safari on iPhone only allows this from a Home Screen icon.
    if (ios && !installed) return 'needsInstall';
    if (!('serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window)) {
      return 'unsupported';
    }
    return { granted: 'on', denied: 'denied' }[Notification.permission] || 'off';
  },

  // Asks for permission if needed and resolves with the subscription as JSON.
  // Must start from a tap: Safari refuses otherwise.
  async subscribe(publicKey) {
    if (await Notification.requestPermission() !== 'granted') {
      throw new Error('Notifications were not allowed');
    }
    // Its own scope, so it never interferes with Flutter's service worker.
    const registration = await navigator.serviceWorker.register('push/sw.js', { scope: 'push/' });
    await new Promise((resolve) => {
      const worker = registration.active || registration.waiting || registration.installing;
      if (worker.state === 'activated') return resolve();
      worker.addEventListener('statechange', () => worker.state === 'activated' && resolve());
    });
    const text = atob(publicKey.replace(/-/g, '+').replace(/_/g, '/'));
    const key = Uint8Array.from(text, (c) => c.charCodeAt(0));
    let subscription = await registration.pushManager.getSubscription();
    const current = subscription && subscription.options.applicationServerKey;
    if (current && String(new Uint8Array(current)) !== String(key)) {
      await subscription.unsubscribe();
      subscription = null;
    }
    subscription = subscription || await registration.pushManager.subscribe({
      userVisibleOnly: true, applicationServerKey: key,
    });
    return JSON.stringify(subscription);
  },
};
