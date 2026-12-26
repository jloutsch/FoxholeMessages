# One-time Feature Tips Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Show three one-time tip cards (conversation long-press, inbox tabs, inbox swipes) and a Settings row that shows them again.

**Architecture:** A pure rule in `domain` decides which tip (if any) a screen shows, from the set of seen tip ids and the screen's state; the screens render one shared card layout and record "Got it" in a string-set preference.

**Tech Stack:** Kotlin, Android views + view binding, `PreferenceStore`, JUnit, Robolectric (`@Config(sdk = [35])`).

**Spec:** `docs/superpowers/specs/2026-12-24-feature-tips-design.md`

## Global Constraints

- Each tip shows once; "Got it" marks it seen for good. Existing users see them too.
- At most one tip per screen at a time; the inbox's permission/default-SMS hint always wins.
- Not shown in a bubble window or while selecting messages.
- Seen tips live in a preference (`fh_tipsSeen`, a string set), not the database.
- English strings only (`values/strings.xml`); colours from theme roles, matching `main_permission_hint.xml`.
- Unit tests: `./gradlew :domain:testDebugUnitTest`, `:presentation:testDebugUnitTest` (JDK 17, `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`).

## Review Focus

- "Got it", then rotate or a font-size change: the tip must not come back (seen is written before hiding).
- Wide screens recreate the inbox about a second after a cold start (CLAUDE.md, two-pane): closing the tabs tip must not be followed at once by the swipe tip — "closed this visit" lives in `MainViewModel`, not the activity.
- Swipe settings: both None → no swipe tip; one None → the tip names only the other side.
- A conversation with no messages yet, or the new-message recipient picker (`editingMode`) → no tip.
- Keyboard open in a conversation: the card stays between the list and the message box, above the keyboard.

---

### Task 1: The tip rule and the preference

**Files:**
- Create: `domain/src/main/java/com/moez/QKSMS/util/FeatureTips.kt`
- Modify: `domain/src/main/java/com/moez/QKSMS/util/Preferences.kt` (next to `recentReactions`)
- Test: `domain/src/test/java/com/moez/QKSMS/util/FeatureTipsTest.kt`

**Interfaces:**
- Produces:
  - `enum class FeatureTip(val id: String) { MESSAGE_LONG_PRESS("message_long_press"), INBOX_TABS("inbox_tabs"), INBOX_SWIPES("inbox_swipes") }`
  - `object FeatureTips`:
    - `fun forConversation(seen: Set<String>, hasMessages: Boolean, editing: Boolean, selecting: Boolean, inBubble: Boolean): FeatureTip?`
    - `fun forInbox(seen: Set<String>, onInbox: Boolean, hintShowing: Boolean, selecting: Boolean, closedThisVisit: Boolean, swipeRight: Int, swipeLeft: Int): FeatureTip?` — `INBOX_TABS` first; `INBOX_SWIPES` only once tabs is seen, not `closedThisVisit`, and not both swipes `SWIPE_ACTION_NONE`.
    - `fun seen(seen: Set<String>, tip: FeatureTip): Set<String>` (adds the id)
  - `Preferences.tipsSeen = store.getStringSet("fh_tipsSeen", emptySet())`

- [ ] **Step 1: Write the failing tests** in `FeatureTipsTest`:
  - `conversationShowsLongPressOnce`: `forConversation(emptySet(), true, false, false, false) == MESSAGE_LONG_PRESS`; with `setOf("message_long_press")` → `null`.
  - `noConversationTipWithoutMessagesOrWhileEditingSelectingOrInABubble`: each of `hasMessages=false`, `editing=true`, `selecting=true`, `inBubble=true` → `null`.
  - `inboxShowsTabsThenSwipes`: empty seen → `INBOX_TABS`; seen tabs, `closedThisVisit=false` → `INBOX_SWIPES`; seen both → `null`.
  - `swipeTipWaitsForTheNextVisit`: seen tabs, `closedThisVisit=true` → `null`.
  - `noSwipeTipWhenBothSwipesAreOff`: seen tabs, both `SWIPE_ACTION_NONE` → `null`; right `ARCHIVE`, left `NONE` → `INBOX_SWIPES`.
  - `inboxTipsWaitForTheHintAndOtherPages`: `hintShowing=true`, `onInbox=false` or `selecting=true` → `null`.
  - `seenAddsTheId`: `seen(setOf("x"), INBOX_TABS) == setOf("x", "inbox_tabs")`.
- [ ] **Step 2: Run** `./gradlew :domain:testDebugUnitTest --tests '*FeatureTipsTest'` — Expected: compile failure, `FeatureTips` unresolved.
- [ ] **Step 3: Implement** `FeatureTip`, `FeatureTips` and `Preferences.tipsSeen`.
- [ ] **Step 4: Run** the same command — Expected: 7 tests pass.
- [ ] **Step 5: Commit** `One-time tip rule and seen-tips preference (#223)`.

### Task 2: The card, and the conversation tip

**Files:**
- Create: `presentation/src/main/res/layout/tip_card.xml` (`ConstraintLayout` root; `QkTextView` `tipTitle` bold "Tip", `QkTextView` `tipMessage`, button `tipDismiss` "Got it"; spacing and text colours as `main_permission_hint.xml`, background `?attr/colorSurfaceContainer`)
- Modify: `presentation/src/main/res/layout/compose_activity.xml` (an `<include layout="@layout/tip_card" android:id="@+id/tip" android:visibility="gone">` directly above `composeDivider`/`messageBackground`; `messageList` ends above it)
- Modify: `presentation/src/main/java/com/moez/QKSMS/feature/compose/ComposeActivity.kt` (`render`)
- Modify: `presentation/src/main/res/values/strings.xml`: `tip_title` "Tip", `tip_dismiss` "Got it", `tip_message_long_press` "Long-press a message to react, select text or save it."

**Interfaces:**
- Consumes: Task 1's `FeatureTips.forConversation`, `FeatureTips.seen`, `Preferences.tipsSeen`.
- Produces: `tip_card.xml` with ids `tipTitle`, `tipMessage`, `tipDismiss` (Task 3 reuses it).

- [ ] **Step 1:** In `render`, compute the tip from `prefs.tipsSeen.get()`, `state.messages?.second?.isNotEmpty() == true`, `state.editingMode`, `state.selectedMessages > 0`, `this is BubbleActivity`; show the card with `tip_message_long_press` when non-null, hide otherwise. "Got it" sets `prefs.tipsSeen` to `FeatureTips.seen(...)` first, then hides the card.
- [ ] **Step 2: Build and install** `./gradlew :presentation:assembleDebug`, then `adb -e install -r presentation/build/outputs/apk/debug/FoxholeMessages-v2.16.0-debug.apk` (the preference is new, so the tip is unseen; never `pm clear`, which drops the SMS role). Expected on the emulator: opening a thread shows the card above the message box; the keyboard keeps it above; "Got it" hides it; rotating doesn't bring it back; the new-message screen and a selection show no card.
- [ ] **Step 3: Run** `./gradlew testDebugUnitTest :presentation:lintDebug` — Expected: all pass, 7 lint warnings (baseline).
- [ ] **Step 4: Commit** `Tip card, and the long-press tip in conversations (#223)`.

### Task 3: Inbox tips and "Show tips again"

**Files:**
- Create: `presentation/src/main/java/com/moez/QKSMS/feature/main/TipText.kt` — `object TipText { fun swipes(context: Context, right: Int, left: Int): String }` using the `settings_swipe_actions` labels
- Modify: `presentation/src/main/res/layout/main_activity.xml` (a `ViewStub` `tip` with `@layout/tip_card`, constrained above `snackbar`)
- Modify: `presentation/src/main/java/com/moez/QKSMS/feature/main/MainActivity.kt`, `MainViewModel.kt` (`tipClosedThisVisit` flag held in the view model; set when "Got it" is tapped)
- Modify: `presentation/src/main/res/layout/settings_controller.xml` (row `showTips` after `sync`), `SettingsPresenter.kt` (`R.id.showTips` clears `prefs.tipsSeen` and shows a toast)
- Modify: `strings.xml`: `tip_message_tabs` "Messages are sorted into tabs. To move a conversation, long-press it, then tap Move to.", `tip_message_swipes_both` "Swipe a conversation right to %1$s, or left to %2$s.", `tip_message_swipes_right` "Swipe a conversation right to %1$s.", `tip_message_swipes_left` "Swipe a conversation left to %1$s.", `settings_show_tips_title` "Show tips again", `settings_show_tips_summary` "See the one-time tips again", `settings_show_tips_done` "Tips will show again"
- Modify: `CLAUDE.md` (one paragraph near "Sending reactions": the tips, `FeatureTips`, `fh_tipsSeen`, Show tips again)
- Test: `presentation/src/test/java/com/moez/QKSMS/feature/main/TipTextTest.kt` (Robolectric)

**Interfaces:**
- Consumes: Task 1's `FeatureTips.forInbox`, `FeatureTips.seen`, `Preferences.tipsSeen`, `swipeRight`/`swipeLeft`; Task 2's `tip_card.xml`.

- [ ] **Step 1: Write the failing test** `TipTextTest`:
  - `bothSides`: `swipes(ctx, SWIPE_ACTION_ARCHIVE, SWIPE_ACTION_DELETE) == "Swipe a conversation right to archive, or left to delete."`
  - `oneSide`: `swipes(ctx, SWIPE_ACTION_NONE, SWIPE_ACTION_READ) == "Swipe a conversation left to mark read."`
- [ ] **Step 2: Run** `./gradlew :presentation:testDebugUnitTest --tests '*TipTextTest'` — Expected: compile failure.
- [ ] **Step 3: Implement** `TipText.swipes` (labels lowercased with the device locale), the inbox card (shown from `render` only on the Inbox page, `hintShowing` = the permission card's visibility), the view-model flag, and the Settings row.
- [ ] **Step 4: Run** the test — Expected: 2 pass. Then `./gradlew testDebugUnitTest :presentation:lintDebug` — Expected: all pass, 7 lint warnings.
- [ ] **Step 5: Emulator** (`fox_api36`): Settings → Show tips again → toast; inbox shows the tabs tip; "Got it"; it doesn't come back and the swipe tip doesn't appear until the inbox is opened again; the swipe tip names the configured swipes; Show tips again brings all three back; on `fox_fold36` unfolded, closing the tabs tip right after a cold start doesn't show the swipe tip.
- [ ] **Step 6: Commit** `Inbox tips and Show tips again (#223)`.
