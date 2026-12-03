# Conversation Bubbles Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An opt-in "Bubbles" setting that lets Android show a conversation as a floating bubble opening into a small thread window.

**Architecture:** A new `BubbleActivity` (a subclass of `ComposeActivity`) gets its own manifest entry with the embedding attributes Android requires, so `ComposeActivity`'s entry points don't change. `NotificationManagerImpl.update` adds `BubbleMetadata` pointing at it when the setting is on and the phone runs Android 11+. A small `Bubbles` helper holds the pure decisions so they can be unit-tested.

**Tech Stack:** Kotlin, AndroidX `NotificationCompat.BubbleMetadata`, Dagger Android (`@ContributesAndroidInjector`), Robolectric (`@Config(sdk = [35])`).

**Spec:** `docs/superpowers/specs/2026-12-02-conversation-bubbles-design.md`

## Global Constraints

- Setting off by default. Preference key `fh_bubbles`.
- Android 11 (API 30) and later only: below that the row is hidden and no metadata is added.
- Toggle title "Bubbles", summary "Show conversations as floating chat bubbles"; only on the app-wide Notifications screen (`threadId == 0`), placed at the end of the top Notifications section, after Ringtone (hidden on Android 8+, so on screen after "Silent if not a contact"; moved there on 2026-12-03 at Justin's request; first built just above the QRF Reply section).
- Never auto-expand (`setAutoExpandBubble(false)`), never hide the notification (`setSuppressNotification(false)`).
- `ComposeActivity`'s manifest entry and intent filters stay exactly as they are.
- QRF Reply is untouched.
- Tests need `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home` and `ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`.

## Review Focus

1. **Reading inside the bubble marks the thread read**, `update()` then finds no unread messages and cancels the notification, and Android removes a bubble whose notification is cancelled — the bubble would vanish while you type. Expected: the bubble stays. Pinned by `Bubbles.keepNotification` tests (Task 1) and its use in `update()` (Task 3 source test); confirmed on the phone (Task 5).
2. **Back on the thread inside a bubble** reaches `render(hasError)` → `finish()`. Expected: the bubble collapses and reopens on the same thread. Phone check (Task 5); if it shows an empty bubble, ledger a ruling and override in `BubbleActivity`.
3. **Attaching a picture from the bubble** opens the picker outside the bubble. Expected: the picture lands in the bubble's compose box. Phone check (Task 5).
4. **Setting turned off** after bubbles were in use. Expected: new notifications carry no bubble metadata. Pinned by the Task 3 source test (metadata only inside the `prefs.bubbles` check).
5. **Other entry points** (launcher, notification tap, shortcuts, share) must not open in a new window each time. Pinned by the Task 2 manifest test asserting `ComposeActivity` has no `documentLaunchMode`/`allowEmbedded`.

---

### Task 1: Setting and bubble decisions

**Files:**
- Modify: `domain/src/main/java/com/moez/QKSMS/util/Preferences.kt` (next to `qkreply`, ~line 132)
- Create: `presentation/src/main/java/com/moez/QKSMS/common/util/Bubbles.kt`
- Test: `presentation/src/test/java/com/moez/QKSMS/common/util/BubblesTest.kt`

**Interfaces:**
- Produces: `Preferences.bubbles: Preference<Boolean>`; `object Bubbles { fun supported(sdk: Int = Build.VERSION.SDK_INT): Boolean; fun keepNotification(bubblesOn: Boolean, activeFlags: Int?): Boolean }`

- [ ] **Step 1: Write the failing tests** (Robolectric, `@Config(sdk = [35])`, Preferences built as in `PreferenceCompatibilityTest`)

```kotlin
@Test fun bubblesAreOffByDefault() = assertFalse(prefs().bubbles.get())
@Test fun bubblesNeedAndroid11() { assertFalse(Bubbles.supported(29)); assertTrue(Bubbles.supported(30)) }
@Test fun keepsANotificationShownAsABubble() =
    assertTrue(Bubbles.keepNotification(bubblesOn = true, activeFlags = Notification.FLAG_BUBBLE))
@Test fun cancelsWhenNotABubble() {
    assertFalse(Bubbles.keepNotification(true, 0))
    assertFalse(Bubbles.keepNotification(true, null))
}
@Test fun cancelsWhenTheSettingIsOff() =
    assertFalse(Bubbles.keepNotification(false, Notification.FLAG_BUBBLE))
```

- [ ] **Step 2: Run, expect FAIL** (unresolved `bubbles` / `Bubbles`)

Run: `./gradlew :presentation:testDebugUnitTest --tests '*BubblesTest'`

- [ ] **Step 3: Implement** `val bubbles = store.getBoolean("fh_bubbles", false)`; `supported` = `sdk >= 30`; `keepNotification` = setting on and `activeFlags` has `Notification.FLAG_BUBBLE`.

- [ ] **Step 4: Run, expect PASS**

- [ ] **Step 5: Commit** `Bubbles setting and decisions (#165)`

### Task 2: Bubble screen and its notification metadata

**Files:**
- Create: `presentation/src/main/java/com/moez/QKSMS/feature/compose/BubbleActivity.kt`, `BubbleActivityModule.kt` (same package)
- Modify: `ComposeActivity.kt:112` (`class` → `open class`), `injection/android/ActivityBuilderModule.kt` (next to `bindComposeActivity`), `presentation/src/main/AndroidManifest.xml` (after the `ComposeActivity` entry), `Bubbles.kt`
- Test: `presentation/src/test/java/com/moez/QKSMS/feature/compose/BubbleActivityTest.kt`, `BubblesTest.kt`

**Interfaces:**
- Consumes: `Bubbles` (Task 1)
- Produces: `class BubbleActivity : ComposeActivity()`; `fun Bubbles.metadata(context: Context, threadId: Long): NotificationCompat.BubbleMetadata`

- [ ] **Step 1: Write the failing tests**

Manifest (source-reading, as `ShortcutsXmlTest` reads XML): the `BubbleActivity` element has `android:resizeableActivity="true"`, `android:allowEmbedded="true"`, `android:documentLaunchMode="always"`, `android:exported="false"`; the `ComposeActivity` element contains neither `documentLaunchMode` nor `allowEmbedded`.

Metadata (Robolectric):
```kotlin
val m = Bubbles.metadata(context, 42L)
assertFalse(m.autoExpandBubble); assertFalse(m.isNotificationSuppressed)
assertEquals(600, m.desiredHeight)
val intent = shadowOf(m.intent).savedIntent
assertEquals(BubbleActivity::class.java.name, intent.component?.className)
assertEquals(42L, intent.getLongExtra("threadId", 0))
```

- [ ] **Step 2: Run, expect FAIL**

Run: `./gradlew :presentation:testDebugUnitTest --tests '*BubbleActivityTest' --tests '*BubblesTest'`

- [ ] **Step 3: Implement**
  - `BubbleActivity` adds nothing yet (empty body).
  - `BubbleActivityModule`: `@Binds abstract fun compose(activity: BubbleActivity): ComposeActivity`, `includes = [ComposeActivityModule::class]`, so the existing `@Provides` that take `ComposeActivity` resolve.
  - `ActivityBuilderModule`: `@ActivityScope @ContributesAndroidInjector(modules = [BubbleActivityModule::class]) abstract fun bindBubbleActivity(): BubbleActivity`.
  - Manifest entry with the four attributes above plus `android:windowSoftInputMode="adjustResize"`.
  - `metadata`: explicit intent to `BubbleActivity` with `threadId`; `PendingIntent.getActivity(context, threadId.toInt(), intent, FLAG_UPDATE_CURRENT or FLAG_MUTABLE)` (Android requires a mutable bubble intent; explicit, so the Android 14 implicit-intent rule doesn't apply); icon `IconCompat.createWithResource(context, R.mipmap.ic_launcher)` (Android 11+ draws the conversation shortcut's avatar instead); `setDesiredHeight(600)`, `setAutoExpandBubble(false)`, `setSuppressNotification(false)`.

- [ ] **Step 4: Run, expect PASS**, then `./gradlew :presentation:assembleDebug` (Dagger graph compiles).

- [ ] **Step 5: Commit** `Bubble screen for conversations (#165)`

### Task 3: Notifications offer the bubble

**Files:**
- Modify: `presentation/src/main/java/com/moez/QKSMS/common/util/NotificationManagerImpl.kt` (`update`, lines ~146–152 and ~474–476)
- Test: `presentation/src/test/java/com/moez/QKSMS/common/util/NotificationBubblesTest.kt` (source-reading, same shape as `NotificationRepliesTest`)

**Interfaces:**
- Consumes: `prefs.bubbles`, `Bubbles.supported()`, `Bubbles.keepNotification(...)`, `Bubbles.metadata(context, threadId)`

- [ ] **Step 1: Write the failing tests** on the body of `fun update(`:
  - `setBubbleMetadata(Bubbles.metadata(` appears, and only after `if (prefs.bubbles.get() && Bubbles.supported())`.
  - `Bubbles.keepNotification(` appears before the first `notificationManager.cancel(threadId.toInt())`.

- [ ] **Step 2: Run, expect FAIL**

Run: `./gradlew :presentation:testDebugUnitTest --tests '*NotificationBubblesTest'`

- [ ] **Step 3: Implement**
  - In the `messages.isEmpty()` branch: read the active notification's `flags` for `threadId.toInt()` (as lines ~200–204 already do); `if (Bubbles.keepNotification(prefs.bubbles.get(), flags)) return` before cancelling.
  - After `setShortcutInfo(sc)`: `if (prefs.bubbles.get() && Bubbles.supported() && sc != null) notification.setBubbleMetadata(Bubbles.metadata(context, threadId))` (Android won't bubble without the shortcut).

- [ ] **Step 4: Run, expect PASS**, then `./gradlew test` (whole suite).

- [ ] **Step 5: Commit** `Message notifications can show as bubbles (#165)`

### Task 4: The Bubbles toggle

**Files:**
- Modify: `presentation/src/main/res/layout/notification_prefs_activity.xml` (new `PreferenceView` `@+id/bubbles` just before `qkreplyDivider`), `res/values/strings.xml`, `feature/notificationprefs/NotificationPrefsState.kt`, `NotificationPrefsViewModel.kt` (beside the `qkreply` collector and click case), `NotificationPrefsActivity.kt` (beside the `qkreply` render lines)
- Test: `presentation/src/test/java/com/moez/QKSMS/feature/notificationprefs/BubblesToggleTest.kt` (source-reading)

**Interfaces:**
- Consumes: `prefs.bubbles`, `Bubbles.supported()`
- Produces: `NotificationPrefsState.bubblesEnabled: Boolean = false`; strings `settings_bubbles_title` = "Bubbles", `settings_bubbles_summary` = "Show conversations as floating chat bubbles"

- [ ] **Step 1: Write the failing test:** the layout has `@+id/bubbles` with `@string/settings_bubbles_title`; `strings.xml` has both strings with the exact text above; `NotificationPrefsActivity` sets `binding.bubbles.isVisible = state.threadId == 0L && Bubbles.supported()`.

- [ ] **Step 2: Run, expect FAIL**

Run: `./gradlew :presentation:testDebugUnitTest --tests '*BubblesToggleTest'`

- [ ] **Step 3: Implement** the row (widget like `qkreply`'s checkbox), the state field, the collector `prefs.bubbles.asFlow()`, and the click case `R.id.bubbles -> prefs.bubbles.set(!prefs.bubbles.get())`.

- [ ] **Step 4: Run, expect PASS**, then `./gradlew test` and `./gradlew :presentation:lintDebug` (no new errors).

- [ ] **Step 5: Commit** `Bubbles toggle in notification settings (#165)`

### Task 5: Phone check and notes

**Files:**
- Modify: `CLAUDE.md` (new "Bubbles (#165)" section after "Sending reactions (#162)")

- [ ] **Step 1: Install the debug build on the S23+** (`./gradlew :presentation:installDebug`); the user sets it as default SMS app and turns on Settings → Notifications → Bubbles. No screenshots, no message text read from dumps (ids, counts and bounds only).
- [ ] **Step 2: User checks**, in order: a new text's notification offers the bubble button; the thread opens as a bubble; reading there keeps the bubble (Review Focus 1); a reply sends; a picture attaches and sends (3); Back collapses and reopening shows the thread (2); with the setting off, a new text offers no bubble.
- [ ] **Step 3: Write the notes**: what the feature does, the `keepNotification` reason, the `BubbleActivity` manifest reason, and which checks passed.
- [ ] **Step 4: Commit** `Notes: conversation bubbles (#165)`
