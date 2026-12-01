# Sending emoji reactions — design (fork issue #162)

## Intent

The app already shows reactions other people send (iPhone tapbacks and Google Messages' text
forms) as an emoji chip under the message they target. There is no way to send one back except
typing "Loved “…”" by hand. This adds sending: long-press a message, tap an emoji, and the app sends
the standard text that iPhones and Google Messages turn into a reaction, and shows it in its own
thread as a reaction on that message.

The people Justin texts mostly use iPhones and Google Messages, so the look and the wording follow
theirs.

## Goals

- Long-press a message in a thread → a row of reactions pops up over that message:
  ❤️ 👍 👎 😂 ‼️ ❓ and ＋ (any other emoji).
- Tapping one sends the reaction to the conversation (one-to-one or group) and closes the row.
- The sender's own thread shows the reaction as a chip on the target message, never as a separate
  bubble, and the reactions dialog lists it as "You".
- Everything the app can send is recognised by the app's own parser (unit test).

## Non-goals

- Removing a reaction ("Removed a heart from …"). Receiving removals already works; sending them is
  left for later.
- Reactions on messages in the Starred tab, the search screen or notifications. Thread only.
- Languages other than English for the sent text. iPhones send in the sender's language; the app
  sends English, which every iPhone and Google Messages recognises regardless of locale (to be
  confirmed on device, see Risks).

## Anti-goals (would make this a failure even if it works)

- Selection mode stops working: long-press must still select the message, and the existing toolbar
  (Star, Copy, Delete, Forward, Details) must keep working with one or many messages.
- Your reaction overwrites or is credited to the other person.
- A reaction is sent without a tap on an emoji (no accidental sends from a long-press alone).

## Approaches considered

- **A. Row pops up over the long-pressed message (picked by Justin).** Same gesture as iPhone and
  Google Messages; one tap after the long-press. About a day; most of it is positioning the row and
  hiding it at the right times.
- **B. "React" button in the selection toolbar, opening a dialog.** One extra tap, fits the
  existing toolbar, about half a day. Not picked: less like the apps his contacts use.

## Design

### The row (presentation)

- Long-press keeps doing what it does now (`MessagesAdapter`: `toggleSelection`, selection toolbar).
  In addition, when the long-press leaves **exactly one** message selected, show the reaction row in
  a `PopupWindow` anchored above that message's bubble (below it if there's no room above, e.g. the
  top message on screen).
- The row hides when: an emoji is tapped, a second message is selected, selection is cleared (Back,
  toolbar close, deselecting), the thread scrolls, or the screen is left.
- Not shown for: messages still sending or failed, MMS download notifications (not yet downloaded),
  messages that are themselves reactions (`isEmojiReaction`), messages with neither text nor an
  attachment, and group conversations when "send as group" is off (each recipient then gets a
  separate copy stored in their own one-to-one thread, where it would show as a stray bubble or
  attach to the wrong message; the default is send as group).
- **Attachments (Justin's choice).** A long-press on a picture, video or audio part today opens the
  Save / Save all context menu (`registerForContextMenu(parts)`), and the message's own long-press
  handler never runs. That long-press now shows the same reaction row, with a ⤓ Save icon at the
  end (after a divider) that opens the existing Save menu for that part. Saving takes one extra
  tap; nothing else about saving changes. The row is anchored to the part that was pressed.
- ＋ opens a small dialog with a single-line text field and the keyboard up; the first emoji typed
  (one grapheme) is sent with the generic form. Non-emoji input is refused with a short message.
- Tapping an emoji clears the selection, so the toolbar goes back to normal.
- Colours come from theme roles (`?attr/colorSurfaceContainerHigh` or similar, per the Material 3
  notes in CLAUDE.md), so the row matches light, dark and wallpaper-colour themes.

### The text that is sent (data, pure function, unit-tested)

`ReactionText.build(emoji, target)`:

| Emoji | Text |
|---|---|
| ❤️ | `Loved “Q”` |
| 👍 | `Liked “Q”` |
| 👎 | `Disliked “Q”` |
| 😂 | `Laughed at “Q”` |
| ‼️ | `Emphasized “Q”` |
| ❓ | `Questioned “Q”` |
| anything else | `Reacted E to “Q”` |

- `Q` is the target's text (`getText(false)`, trimmed) with curly quotes `“ ”` as in `en.json`.
- If `Q` is longer than 100 characters it becomes the first 99 characters plus `…` (U+2026). The
  receive parser already treats a trailing `…` as "starts with". Cut on a character boundary, never
  inside a surrogate pair or emoji sequence.
- A message with an attachment and no text uses Apple's phrase instead of `“Q”`, from the part type:
  `image/*` → `an image`, `video/*` → `a movie`, `audio/*` → `an audio message`,
  `text/x-vcard`/`text/vcard` → `a contact`, anything else → `an attachment`. A message with both
  text and an attachment quotes the text.

### Sending

- Sent through the same path as a typed message (`SendMessage` with the conversation's thread and
  recipients), so groups get it the same way a typed message would (group MMS when the conversation
  sends as a group).
- Skips the "Delayed sending" timer (a reaction is one deliberate tap) and the signature (appending
  it would stop both the recipient's app and this one recognising the text; the patterns end in `$`).
- If the ＋ dialog gets one of the six fixed emoji, the fixed wording is sent.
- Right after the message row for the reaction exists in the app's database, save the reaction
  directly against the known target (no lookup by text), marked as from me (below), and mark the
  sent message `isEmojiReaction` so it doesn't show as a bubble. Android announces our own insert to
  the single-message sync, which may parse it first; the explicit save replaces any row that sync
  wrote for the same reaction message.
- **If the send fails**, clear `isEmojiReaction` on that message and remove its reaction row, so it
  shows in the thread as an ordinary failed bubble ("Loved “…”") with the usual retry and delete.
  A retry that succeeds hides it again and restores the reaction. (The thread query hides every
  `isEmojiReaction` message, so a failed reaction left hidden would be impossible to retry.)

### "From me" marker (data)

Today `saveEmojiReaction` records `senderAddress = reactionMessage.address`, which for a sent
message is the recipient. A sent reaction would then replace the recipient's own reaction on the
same message (one reaction per sender) and be credited to them.

- A reaction whose reaction message `isMe()` is stored with `senderAddress = ""` (meaning "you").
  No schema change.
- "One reaction per sender" and removals compare that value, so yours and theirs are separate.
- The reactions dialog (`ComposeViewModel.reactionClickIntent`) shows "You" for `""`.
- This also fixes reactions typed by hand today, once the existing reparse runs (bump
  `EMOJI_REPARSE_VERSION` so it runs once after the update).

### Sync and reparse must not move a sent reaction

The single-message sync parses every message, including our own sent ones, and finds the target by
text; the full reparse does the same. For text targets that finds the same message. For attachment
targets it picks "the latest attachment before the reaction", which can differ from the picture
actually reacted to.

- In the sync and receive paths, if a reaction row already exists for this reaction message, keep it
  (don't re-target).
- The full reparse clears and rebuilds everything from text. It runs on request, after an app
  update that asks for it, and on every full sync (Settings → Sync, switching the default texting
  app away and back, every backup restore). After it, a sent reaction can move: to the newest of
  several messages with the same text ("ok" twice, or a truncated quote matching several), or, for a
  picture, to the latest attachment before the reaction. **Accepted (Justin's choice):** received
  reactions already have the same limit, and storing the exact target would need a database
  version bump, sync changes and a backup-format change.

## Tests

- Every emoji the row offers, plus a generic one, against a text target, a 300-character target, a
  target ending in an emoji, and each attachment kind: `ReactionText.build` output parses back with
  `EmojiReactionPatterns` (real `en.json`) to the same emoji, and the quoted text finds the target.
- `saveEmojiReaction` with a sent reaction message: stored with `""`, and doesn't replace the other
  person's reaction on the same target (Room/Robolectric test, like `MessageDaoTest`).
- Sync of an already-saved sent reaction keeps its target.
- A failed reaction is visible in the thread query; after a successful retry it's hidden again.

## Risks

- Recipients on plain SMS apps see the text. Unavoidable; iPhones behave the same.
- Whether Google Messages turns `Reacted 😀 to “…”` (the generic form) into a reaction is unknown;
  the six fixed ones are known to work. Check on a real phone; if Google Messages shows it as text,
  that's acceptable (iPhones on iOS 18+ do recognise it).
- A truncated quote may not be matched by the recipient's app. Check with a long message on device.

## Done when

- ❤️ sent to a message shows as a reaction on an iPhone and in Google Messages, and as a reaction
  (credited to "You") in this app's own thread.
- The unit tests above pass in CI.
- Checked on the Note 10 (one-to-one and a group, a text and a picture), and a picture can still be
  saved through the ⤓ Save icon.

## Calls made by Claude (check these)

- Failed reactions reappear as ordinary failed bubbles so they can be retried or deleted.
- Reactions skip delayed sending and the signature.
- No reaction row in groups with "send as group" off.
- Quotes over 100 characters are cut to 99 + `…`.
- ＋ with a fixed emoji sends the fixed wording.

## Left to the builder

- Exact popup styling and animation, within the theme-role rule.
- How the popup finds the bubble view to anchor to.
- Grapheme detection for the ＋ dialog (e.g. `BreakIterator`).
