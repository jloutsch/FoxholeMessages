# One-time feature tips (#223)

## Why

Several features are only reachable by long-press, double-tap or swipe, and nothing in the app teaches
them. A first-launch tour gets swiped past; other messaging apps (Google Messages, Samsung Messages,
Signal) teach features where they're used instead. Justin chose one-time tips over a wizard, and a card
at the bottom of the screen over a bubble pointing at the feature.

## Goals

- Each tip shows once, the first time its screen is relevant, and is closed with "Got it".
- Existing users see them too, once (Justin is one; new-installs-only would mean he never sees them).
- At most one tip per screen at a time.
- Settings can show them all again.

Non-goals: a first-launch tour; tips for every feature; animation or highlighting of the thing described.

Anti-goal: a tip that gets in the way of reading or typing, or that keeps coming back.

## Approaches

- **A. Card at the bottom of the screen (chosen).** Same look as the inbox's existing hint card
  (`main_permission_hint.xml`: bold title, one line, a button). Doesn't move with scrolling, works on
  wide screens, can't cover a message. It doesn't point, so the text says where to look.
- B. A bubble pointing at the feature. More direct, but it has to track a message through scrolling
  and the keyboard, and can cover what someone is reading.

## The tips (English only for now; translations lag as usual)

1. **Conversation**, the first time a conversation with at least one message opens:
   "Long-press a message to react, select text or save it."
2. **Inbox**, the first time it opens: the tabs and "Move to…" (long-press a conversation, then Move to).
3. **Inbox**, the next time it opens after tip 2 is closed: what the swipe actions do, worded from the
   current swipe settings (for example "Swipe right to archive, left to delete"). Skipped if both swipes
   are off.

## Behaviour

- Card: title "Tip", the text, and a "Got it" button. Closing it marks that tip seen for good.
- Conversation: the card sits between the message list and the message box. Inbox: at the bottom, where
  the permission hint sits; the permission/default-SMS hint always wins, and the tip waits until it's gone.
- Two-pane windows: the inbox and the conversation can each show their own tip at the same time. Accepted.
- Not shown in a bubble window (too small) or while selecting messages.
- Seen tips are stored in a preference (a set of tip ids), not the database, so they survive a sync and
  aren't in backups.
- Settings → **Show tips again** (a row, not a switch) clears the set; a short message confirms it.

## Left to the builder

Exact copy within the meaning above, card spacing and colours (theme roles, matching the existing hint),
where the Settings row sits, and how the tip choice is split between a testable rule and the screens.
