# Learning Notes

## Phase 3: Receipt alert (Android)

**Decision 1: A small Kotlin service instead of a Flutter plugin.**
Android starts the listener itself, even when the app is closed. Kotlin can ring at once, without starting Flutter first.
Rejected: a plugin that runs Dart in the background. It adds another part that can fail.

**Decision 2: Silence and Clear are separate.**
It rings for 30 seconds in every minute, on the alarm volume, and puts the old volume back after each ring. Silence means "I have seen it". Clear means "I have dealt with it". Until Clear, the payment stays on the list and on the bell.
Rejected: our first version, which rang until Clear. Staff who were busy had to clear a payment they had not dealt with, just to stop the noise.

**Decision 3: Store only sender, type and time.**
Chat text is never saved. To avoid duplicate alerts, we save a one-way fingerprint of each message. The debug screen keeps raw notifications in memory only, and stops recording after 30 minutes.

**Known limits:** no WhatsApp notification means no alert (muted chat, chat already open, phone off, no internet). The photo and document rules are a first version, to be checked against real messages.

### Interview questions

**Q: How does the alert work when the app is closed?**
A: `NotificationListenerService` is started and kept connected by Android once the user grants access. When it reconnects, it also reads the notifications already on screen, so it can catch messages it missed.

**Q: How do you avoid alerting twice for one message?**
A: WhatsApp repeats earlier unread messages each time it updates a chat's notification. We make a SHA-256 fingerprint from the chat, time and text of each message, and skip any we have already seen.

## Shared list and notifications

**Decision 1: The hotel phone uses a device key, not a Firebase sign-in.**
The listener runs while the app is closed, when no sign-in is available. The key can only send to one route, only its hash is stored, and it stops working if its owner loses access.
Rejected: leaving the route open. Anyone could then add fake payments.

**Decision 2: The phone makes the ID of each payment.**
The phone retries when the internet fails, so the same payment can be sent twice. With the same ID, the second one changes nothing. This is called an idempotent request.
Rejected: letting the server make the ID. Each retry would add a duplicate.

### Interview questions

**Q: Two devices show the same list. What happens if one is offline?**
A: The phone keeps its own copy, so the alarm and Clear still work. It remembers which clears the server has not heard about and sends them when it reconnects.

**Q: Why can the iPhone not ring like the Android phone?**
A: Apple only lets websites show a normal notification, and only when the site was added to the Home Screen. A loud, repeating alarm needs a native app with special permission.
