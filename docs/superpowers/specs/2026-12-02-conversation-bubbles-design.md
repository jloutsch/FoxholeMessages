# Conversation bubbles (fork issue #165) — design

Approved by Justin, 2026-12-02. Short design (small change).

## Intent

Let a conversation float over other apps as an Android bubble (a chat icon that opens into a small
thread window), as Google Messages offers. Justin wants it **optional and off by default**.

## Goals

- A **Bubbles** setting on Settings → Notifications, off by default.
- With it on, message notifications carry bubble information, so Android can show a thread as a
  bubble. Reading, replying and sending a picture work inside the bubble.
- With it off, notifications are exactly as before.

## Non-goals / anti-goals

- No auto-expanding bubbles, and no hiding the notification when a bubble shows.
- No change to how notifications, shortcuts or sharing open threads today.
- No change to QRF Reply. It stays its own setting.

## Constraints

- Bubbles need Android 11 (API 30). The setting is hidden below that, and nothing is added there.
- Android's own bubble controls still apply on top (per app, and which conversations bubble).
- Builds on #43: notifications already use `MessagingStyle` with a long-lived per-thread shortcut
  (`setShortcutInfo`), which Android requires for a bubble.

## Approaches

- **A separate bubble screen (chosen).** A new manifest entry with the settings Android requires
  for an embedded activity (`resizeableActivity`, `allowEmbedded`, `documentLaunchMode="always"`),
  showing the same thread view as the compose screen.
- Make `ComposeActivity` itself the bubble target: rejected. `documentLaunchMode="always"` would make
  every notification, shortcut and share open a new window.
- Do nothing and use Samsung's Smart pop-up view: works on Samsung with no code, but has no floating
  icon that stays on screen and doesn't exist on other phones.

## Decided

- Toggle wording: title "Bubbles", summary "Show conversations as floating chat bubbles". It sits
  at the end of the top Notifications section (after Ringtone, which Android 8+ hides, so on screen
  after "Silent if not a contact"; moved there by Justin on 2026-12-03
  from just above QRF Reply, where it read as a fourth Actions button), only on the app-wide
  Notifications screen (not a conversation's own notification settings).
- On → bubble metadata on message notifications. Off → none. A bubble already open when the
  setting is turned off stays until the next text in that thread, which arrives as a normal
  notification and replaces it (checked on the S23+, accepted by Justin 2026-12-03; first written
  as "stays until dismissed"). Android's own bubble setting set to None removes them at once.
- QRF Reply and Bubbles are independent; with both on, a new text can show the popup and update the
  bubble.

## Left to the builder

- Whether the bubble screen is a subclass of `ComposeActivity` or shares its parts another way, and
  how it gets its thread id and Dagger injection.
- Bubble icon (the thread's shortcut icon is the natural choice) and the expanded height.
- Tests: the setting's default and the manifest attributes can be checked in unit tests; the bubble
  itself is checked on the S23+.

## Done when

On the S23+ (Android 17), with the setting on, a thread opens as a bubble from its notification, and
reading, replying and sending a picture all work inside it. With the setting off, no bubble is
offered.
