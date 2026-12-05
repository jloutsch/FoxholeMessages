# Two-pane layout for wide screens (fork issue #166)

Approved by Justin, 2026-12-05.

## Why

On a tablet or an unfolded foldable, the inbox and a conversation each fill the whole screen one at a
time. The standard layout is the list on the left and the open conversation on the right. Justin has no
foldable or tablet, so this follows Android's standard behaviour and is tested on the emulator only
(`fox_fold36`, a Pixel 9 Pro Fold on Android 16, plus a tablet profile).

## Goals

- On a wide screen the inbox sits on the left (40%) and the open conversation on the right (60%).
- "Wide" is Android's own default for side-by-side screens (Jetpack WindowManager's `SplitRule`
  defaults: at least 600dp wide, smallest side at least 600dp, and portrait screens taller than 1.4:1
  don't split). An unfolded foldable and a landscape tablet split; a sideways phone and a tall upright
  tablet don't.
- Before a conversation is picked, the right side shows a "Pick a conversation" screen.
- Tapping another conversation replaces the right side; it does not stack a copy behind it.
- New message (the + button) opens on the right, like a conversation.
- Everything else fills the whole screen: Settings, Trash, Scheduled, Backup, Blocking, Details, the
  photo viewer, and every other screen.
- Notifications, shortcuts and the widget open the split with the inbox on the left, where Android
  allows it (each checked on the emulator).
- Folding, unfolding and rotating keep the draft and scroll position. Back from the conversation
  closes it and leaves the inbox.

## Non-goals

- Any change on phones (narrow screens behave exactly as today).
- Android versions or devices without Activity Embedding support (before Android 12L, or makers that
  don't ship it): they keep today's single-screen behaviour.
- Bubbles and the QRF Reply popup: unchanged.
- Custom widths, a draggable divider, or wide-screen layouts inside individual screens.

## Anti-goals

- Settings or other screens squeezed into the 40% column.
- A second tap stacking conversations, so Back walks through every conversation opened.
- Losing a typed draft when folding or rotating.
- Anything that breaks bubbles, which open `BubbleActivity` (a `ComposeActivity` subclass).

## Approaches

1. **Activity Embedding (picked).** Jetpack WindowManager split rules put `MainActivity` and
   `ComposeActivity` side by side. Both screens stay mostly unchanged; Android handles fold, unfold,
   rotation and Back. Works on Android 12L+ where the maker supports it (Pixel, Samsung, the emulator).
   About a day.
2. **One screen with `SlidingPaneLayout`.** Works on every Android version, but means moving the
   ~1,000-line conversation screen inside the inbox screen, and notifications, bubbles, shortcuts, the
   widget and sharing all open it directly. Several days, with risk to working features. Rejected: the
   only gain is older wide-screen devices, which Justin doesn't have.

## How (decided)

- Library: `androidx.window:window` 1.5.1 (latest stable on 2026-12-05).
- Rules built in Kotlin (`TwoPane.rules(context)`) and handed to `RuleController` in
  `QKApplication.onCreate`, before any screen opens. Kotlin rather than the library's XML format so the
  "everything else fills the window" list is built from the app's own activity list (a new screen is
  covered without anyone remembering to add it) and the rules can be unit-tested directly:
  - a split pair: primary `MainActivity`, secondary `ComposeActivity`, ratio 0.4, the library's default
    width thresholds, and the conversation replacing whatever was on the right;
  - a placeholder rule: a new small `SplitPlaceholderActivity` ("Pick a conversation") beside
    `MainActivity` when nothing else is there;
  - an always-expand rule (or equivalent) for every other app screen, so it fills the window.
- `BubbleActivity` must not be matched by the conversation rule (it's a subclass of `ComposeActivity`
  but a separate component name, and opens in its own task).

## Left to the builder (check on the emulator)

- **Launching from the inbox.** `Navigator` starts activities with the application context and
  `FLAG_ACTIVITY_NEW_TASK`. A split pair is created when the secondary is launched from the primary
  activity, so this may not match. If it doesn't, launch conversations from the inbox with its own
  activity context.
- **Notifications** already open with `TaskStackBuilder` (inbox underneath). Check whether that
  splits; shortcuts and the widget open `ComposeActivity` alone. Make each split if Android allows it
  without restructuring; otherwise record what happens and keep today's behaviour.
- **Tapping another conversation** should replace the right side. If the split rule's clear-top
  setting doesn't do it, handle it in the launch (one conversation screen in the right pane).
- **State across fold/unfold and rotation**: draft text and scroll position, checked by hand.
- Unit tests where something is testable without a device (for example, that the rules file names the
  right activities and that every other activity is set to fill the window).
