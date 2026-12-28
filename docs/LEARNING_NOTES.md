# Learning Notes

## Phase 3: Receipt alert (Android)

**Decision 1: A small Kotlin service instead of a Flutter plugin.**
Android starts the listener itself, even when the app is closed. Kotlin can ring at once, without starting Flutter first.
Rejected: a plugin that runs Dart in the background. It adds another part that can fail.

**Decision 2: Keep ringing until Clear is pressed in the app.**
It rings for 30 seconds in every minute, on the alarm volume, and puts the old volume back after each ring. If the notification is swiped away, it comes back.
Rejected: stopping when the notification is tapped. Someone could tap it by accident and forget the payment.

**Decision 3: Store only sender, type and time.**
Chat text is never saved. To avoid duplicate alerts, we save a one-way fingerprint of each message. The debug screen keeps raw notifications in memory only, and stops recording after 30 minutes.

**Known limits:** no WhatsApp notification means no alert (muted chat, chat already open, phone off, no internet). The photo and document rules are a first version, to be checked against real messages.

### Interview questions

**Q: How does the alert work when the app is closed?**
A: `NotificationListenerService` is started and kept connected by Android once the user grants access. When it reconnects, it also reads the notifications already on screen, so it can catch messages it missed.

**Q: How do you avoid alerting twice for one message?**
A: WhatsApp repeats earlier unread messages each time it updates a chat's notification. We make a SHA-256 fingerprint from the chat, time and text of each message, and skip any we have already seen.
