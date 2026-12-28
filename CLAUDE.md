# Foxhole Messages — project notes

Foxhole Messages is a rebrand of QUIK/QKSMS (GPLv3). `applicationId` is
`com.foxhole.messages`. The internal Kotlin/Java package intentionally
stays `dev.octoshrimpy.quik` (directories under `com/moez/QKSMS/`) —
changing the AGP `namespace` would require rewriting imports across
~400 source files, so only `applicationId`/branding was changed, not
the source package.

## v1.0.0 (released)

Finalizing v1.0 (`versionCode 2239`, `versionName '1.0.0'`, bumped in
`presentation/build.gradle`). Planned changes, in order:
1. Version bump + changelog (`data/src/main/assets/changelog.json`,
   F-Droid metadata) — done.
2. Venmo donation option on the Plus/About screen — done. The old
   PayPal button and the entire non-functional "upgrade"/paywall UI
   were removed (`BillingManagerImpl` was already a no-op stub that
   always reports everyone as upgraded, so there was no real paywall
   to begin with). The "Support the developer" row (now in Settings)
   opens `ExternalNavigator.showVenmoDonation()`. **Update
   (2026-11-18):** `PlusActivity`, `BillingManager` and every
   `upgraded` gate have since been deleted — nothing could open the
   Plus screen any more, since every entry point required
   `upgraded == false`.
3. Link thumbnail previews in message bubbles — done, verified on
   device. Uses `me.saket.unfurl:unfurl:1.7.0` (Maven Central, Apache
   2.0) — pinned to 1.7.0 specifically because newer releases (2.x)
   are built with Kotlin 2.2, whose class metadata this project's
   Kotlin 1.7.21 compiler can't read (it broke compilation
   project-wide, not just the new file, when first tried at 2.3.0).
   1.7.0's `Unfurler.unfurl()` is a **blocking** call (no coroutines
   dependency), with its own built-in in-memory LRU cache (size 100)
   keyed by URL — no separate Realm/Room cache layer was needed.
   `LinkPreviewRepository` (`common/util/LinkPreviewRepository.kt`)
   wraps it as `suspend fun unfurl(url): LinkPreview?` on `Dispatchers.IO`
   (null = no preview; a failure throws, and `MessagesAdapter` logs it).
   It was an RxJava `Maybe` until #34.
   `MessagesAdapter` extracts the first URL per message with
   `Linkify`, fetches/binds/cancels per-ViewHolder (tag-based
   staleness guard + `onViewRecycled` disposal), and renders a card
   (thumbnail/title/description/host) below the message body in both
   `message_list_item_in.xml`/`_out.xml`. Previews are only fetched
   when the existing Settings "link handling" preference is not set
   to Block — fetching a preview means silently contacting whatever
   server is in the URL, which the Block setting exists to prevent,
   so it was tied to that instead of adding a new toggle.

   **Correction (2026-11-17): previews cannot load in any build.** The
   app has no `INTERNET` permission — upstream QUIK commented it out in
   `presentation/src/main/AndroidManifest.xml` on 2024-02-25
   (`415968ea`, "removes internet permission"), before this fork added
   previews, and no library re-adds it (checked the merged debug
   manifest). Every fetch fails and `LinkPreviewRepository` swallows it
   as "no preview", so the "verified on device" claim above was wrong.
   Decided to **leave previews disabled** rather than add `INTERNET`:
   with the default link handling ("Ask") previews fetch automatically
   when a thread is opened, which reveals the reader's IP/read-time to
   whoever controls the URL, there is no filter against local-network
   addresses, and it would change Play's Data Safety answers. If ever
   re-enabled: add `INTERNET`, fetch only under "Allow", and refuse
   private/loopback hosts.

The other three v1.0 items above are done and device-verified.

Verification workflow: this sandbox has no Android SDK and no device
attached, and Google/JitPack Maven access is blocked by network
policy, so builds can't happen here. Each step gets pushed and built
via the `.github/workflows/build-on-pull.yml` workflow
(`workflow_dispatch`), which produces a debug APK (`.debug` suffix,
installs alongside the release build) as a downloadable Actions
artifact for Erik to sideload and confirm before moving to the next
step.

Once all of the above is verified, cut the v1.0 GitHub Release the
same way as `v4.3.6` (see below).

## v1.1.0 — Message Sorting feature recovery

v1.0.0 shipped without a "Message Sorting" feature (auto-categorizing
messages as Personal/Transactional/Promotional, a tabbed inbox, etc.)
that had actually already been built once, in a *prior* ephemeral
Claude Code session — but that session's container was reclaimed
before its commits were ever pushed to git, so the work was
completely lost from the repo (confirmed via exhaustive git history/
branch search — zero trace anywhere). The only surviving artifact was
a `FoxholeMessages-v4.4.0.apk` the user had sideloaded from that lost
session. It was recovered by decompiling that APK (`androguard`,
isolated venv due to a system `cryptography` conflict —
`python3 -m venv /tmp/androguard_venv && pip install androguard`;
`AnalyzeAPK` + `DecompilerDAD` for pseudo-Java; R8 had obfuscated
resource *file* names but not resource/class *identifiers*, so string
tables, `strings -e s classes.dex`, and `ARSCParser.get_res_id_by_key`
were enough to recover exact regex patterns, Realm schemas, and
layout/resource contents) and faithfully reimplementing it as new
Kotlin source — not just approximating behavior, but matching the
decompiled logic line-for-line where feasible, then translating
Java-interop-shaped decompiled bytecode back into idiomatic Kotlin
(e.g. `RxView.clicks(x).map(VoidToUnit.INSTANCE)` → `x.clicks()`) to
match this codebase's actual conventions. This shipped in two passes:

**Pass 1 — classification engine + settings UI:**
- `classifier/` (domain module): `Category` enum, `OtpDetector`,
  `MessageClassifier` (18 transactional + 15 promotional regexes,
  recovered verbatim from decompiled bytecode), `MessageCategorizer`
  (trusted-sender/rule/classifier precedence), `MessageCategoryBackfill`
  (chunked batch classification for existing messages).
- New Realm models `TrustedSender`, `SenderCategoryRule` + repos.
- `Message` gained `category: String?` and `isOtp: Boolean`.
- `Preferences` gained `autoSortEnabled` and per-category
  notification prefs (`categoryNotifications`/`categoryPreviews`/
  `categoryVibration`/`categoryRingtone`) — **stored but not yet wired
  into actual notification delivery** in `NotificationManagerImpl`;
  flagged as a known follow-up if ever wanted, deliberately skipped to
  avoid a risky untested change to that method.
- `ReceiveSmsWorker`/`ReceiveMmsWorker` classify+OTP-tag every message
  as it arrives; `ClassifyExistingMessagesWorker` backfills on demand.
- Settings UI under `feature/settings/messagesorting/`: main screen,
  sender rules list, trusted senders list, per-category notification
  activity — all wired into `SettingsController`/`AppComponent`.
- Realm `SCHEMA_VERSION` 15 → 16.

**Pass 2 — tabbed inbox, starring, category override:** the first
pass only covered the *settings* screens; a second decompile pass
(triggered by the user noticing "the tabs are missing" on-device)
found the actual auto-sort *result* — a tabbed Inbox — hadn't been
rebuilt yet. Added:
- `feature/conversations/Tab.kt` enum (PERSONAL/TRANSACTIONS/
  PROMOTIONS/STARRED) + `ConversationsPagerAdapter` (ViewPager2-backed,
  one `ConversationsAdapter`/`ConversationItemTouchCallback` instance
  per tab so selection/swipe state stay independent). Inbox page shows
  this instead of the flat conversation list; Archived/Search are
  unchanged. `MainActivity`'s `conversationsSelectedIntent`/
  `swipeConversationIntent`/`clearSelection`/`toggleSelectAll` all
  merge across the main adapter + all 4 tab adapters now.
- `ConversationRepository.getConversationsByCategory`/
  `getUnreadCountByCategory`/`getStarredConversations`/
  `getUnreadStarredCount` — category tabs fall back to PERSONAL for
  anything not TRANSACTIONAL/PROMOTIONAL (i.e. unclassified mail
  defaults into Personal, there's no separate "Unclassified" tab).
- `Message.isStarred: Boolean` (new "Star" action in the compose
  toolbar menu, one message selected at a time) and
  `Conversation.categoryOverride: String?` (new "Move to..." action on
  selected conversations in the main toolbar menu — sets the override
  *and* persists a `SenderCategoryRule` for each recipient, so future
  messages from them sort the same way).
- Realm `SCHEMA_VERSION` 16 → 17.
- Tab strip UI went through several iterations before landing on
  `com.google.android.material.tabs.TabLayout` + `TabLayoutMediator`
  (scrollable, auto-width tabs with an underline indicator) to match
  a reference screenshot of the original 4.4.0 build the user
  provided — a hand-rolled equal-width `LinearLayout` strip was tried
  first and didn't match. This required bumping
  `ext.material_version` in the root `build.gradle` from `1.0.0` to
  `1.6.1` (**`TabLayoutMediator` and `tabGravity="start"` don't exist
  before Material 1.1.0** — this project had never needed anything
  past basic `Snackbar` before, so it was still pinned to 1.0.0).
- New app launcher icon recovered from the same APK: adaptive icon,
  solid `#2F4A3D` (dark green) background, `#F5F1E6` (cream) chat
  bubble with three dots foreground (`presentation/src/main/res/
  drawable/ic_launcher_{background,foreground,monochrome}.xml`).
  Notification icons (`ic_notification`/`_worker`/`_failed`) came back
  **pixel-identical** to what was already in the repo (verified via
  `PIL.ImageChops.difference`), so those were left untouched despite
  initially expecting them to also need updating.

Shipped as `versionCode 2240` / `versionName '1.1.0'` (semver minor
bump — new backward-compatible feature, not a fix). Changelog and
F-Droid metadata updated alongside the version bump per the process
below.

## v1.2.0 — Settings cleanup + OTP message retention

Requested changes to `SettingsController`/`AboutController`, device-verified
via sideload before cutting the release:
- Removed "Disable Screenshots" (toggle, pref, and the `FLAG_SECURE`
  logic it drove in `QkActivity`).
- Removed "Strip accents" (toggle, pref, and the `StripAccents` call in
  the MMS send pipeline — `QkTransaction.kt`/`MessageRepositoryImpl.kt`).
- Removed "Mobile numbers only" (toggle, pref, and the contact-filtering
  logic in `ContactRepositoryImpl`).
- Removed the "Developers" row from the About screen
  (`ExternalNavigator.showDeveloper()` and its strings).
- Bumped the default "Auto-compress MMS image attachments" threshold
  from 300KB to 1000KB (`Preferences.mmsSize` default; 1000KB was
  already a selectable option in `R.array.mms_sizes`, so no new array
  entry was needed).
- Added an "OTP message retention" picker (Never/1/7/30 days) to the
  Message Sorting settings screen, following the same
  toggle-then-schedule-a-job pattern as the existing "Delete old
  messages automatically" setting: a new `DeleteOldOtps` interactor
  (queries `Message` where `isOtp == true` and older than N days) plus
  a new `OtpRetentionService` daily `JobService`
  (`MessageRepository.getOldOtpCounts`/`deleteOldOtps` added
  alongside the existing `getOldMessageCounts`/`deleteOldMessages`).
- The message-deletion confirmation dialog the request also asked for
  turned out to already exist end-to-end (single and bulk, across
  Compose/Main/Scheduled/BlockedMessages/ConversationInfo, all with
  Cancel/Delete `AlertDialog`s gating the actual delete) — verified by
  reading the existing flow rather than re-implementing it.

Shipped as `versionCode 2241` / `versionName '1.2.0'` (semver minor
bump — a new feature (OTP retention) alongside settings removals, not
a pure fix).

## Tests

`./gradlew test` runs every plain-JVM unit test (no phone needed); the pull-request CI
(`build-on-pull.yml`) runs it too, plus the shrunk release build (`:presentation:minifyReleaseWithR8`,
no signing key needed) with the obfuscation report. Each test group was checked against a deliberately
broken version of the code it covers. What's covered, and the past failure each guards against:

- `domain`: inbox sorting rules and sender types (`MessageSortingRulesTest`, `SenderKindTest`);
  code-text detection (`OtpDetectorTest`); scheduled-message attachment folder names
  (`ScheduledMessageFilesTest`, fork issue #2).
- `data`: emoji reaction patterns loaded from the real asset files (the v2.3.1 "Liked …" outage;
  `bg`/`ml`/`es` hold Apple's own iOS 27 wording from `IMSharedUtilities.loctable` via applelocalization.com
  — `bg`/`ml` quoted forms only, no picture forms, and Malayalam has no generic patterns; `es` also has
  picture forms and carries both Spain's and Latin America's wording (#204); `ckb` stays empty
  because Central Kurdish isn't an iOS system language; blank values are skipped);
  backup file format against a saved sample (the unrestorable 2.2.0–2.3.0 backups) and the
  streaming backup writer/reader (`BackupJsonTest`); duplicate
  removal and OTP retention rules; keyword/regex content filters (`ContentFilterMatcherTest`); reply
  categories and the sync data-saving list (`SortingAndSyncDataTest` — **fails if a new `Message`
  field isn't classified**, enforcing the "app-only fields must survive sync" rule below); delivery
  report outcomes (`DeliveryReportStatusTest`); the contacts query not asking for a column Android 17
  removed (`ContactProjectionTest`); sent reactions credited to you, kept on their target, and shown
  again when they fail (`SentReactionsTest`), and every reaction the app sends read back by its own
  patterns (`ReactionRoundTripTest`); restore skipping messages already on the phone
  (`RestoreDuplicatesTest`); and `SilentFailureGuardsTest`, which reads the source to check settings
  whose loss breaks a feature with no error — the delivery PendingIntent staying mutable, MMS download
  results going to the manifest receiver, `PushReceiver` passing `goAsync()`.
- `presentation`: blocking-rules file import/export; R8 keep rules every release-only outage depended
  on (`ProguardRulesTest`); release consistency — `versionName` is X.Y.Z, `changelog.json` parses and
  its newest entry is this version, Play release notes exist and fit 500 characters, F-Droid metadata
  matches (`ReleaseConsistencyTest`). **Bumping the version means updating all of these together.**
  The Compose launcher shortcut names the installed app id, so `res/xml/shortcuts.xml` has one copy
  per build type (`src/main`, `src/debug`, `src/fdroid`), checked by `ShortcutsXmlTest`.
  Categories are named after their inbox tabs, including names the user gave them, in "Move to…",
  per-category notification settings and sender rules (`TabNamesTest`). Use `categoryDisplayName`
  or `Tab.displayName` for any new place that names a category.

Room (the database replacing Realm, #44) is tested in plain unit tests through **Robolectric**
(`@RunWith(RobolectricTestRunner::class) @Config(sdk = [35])`, in-memory database from
`data/src/test/.../db/TestDatabase.kt`). Room's schema history is exported to `data/schemas/` and checked in.

Tests that read files (proguard rules, changelogs, emoji assets) declare them as Gradle test inputs,
so editing those files re-runs the tests locally rather than reusing a stale pass.

Lint runs in the same CI job and **fails the build on any new error**. Findings that existed when
this was turned on are recorded in `presentation/lint-baseline.xml` and `android-smsmms/lint-baseline.xml`
(`common`/`domain`/`data` had warnings only). After fixing baselined findings, regenerate with
`./gradlew :presentation:updateLintBaseline`. `MissingTranslation` is disabled: translations lag English
on purpose. Real findings still in the baseline worth fixing some day: `MissingPermission` in
`RestoreBackupService` and in the vendored `getLine1Number` calls.

On-device tests (`data/src/androidTest`) need a phone and aren't run by CI: phone-number matching
(`PhoneNumberUtilsTest`) and search case-folding on the phone's own SQLite, including accented letters
(`DeviceSearchTest`, #80). The Trash checks (unread badges, search, the media gallery and shortcut
ranking leave out messages in Trash) used to be an on-device test because Realm couldn't run in plain
JVM tests; on Room they are part of `MessageDaoTest` and run with `./gradlew test`.
**Don't use `connectedAndroidTest`** — it uninstalls the app afterwards, wiping its data and its
default-SMS role. Instead:
`./gradlew :data:assembleDebugAndroidTest`, then
`adb install -r -t data/build/outputs/apk/androidTest/debug/data-debug-androidTest.apk`,
`adb shell am instrument -w dev.octoshrimpy.quik.data.test/androidx.test.runner.AndroidJUnitRunner`,
then `adb uninstall dev.octoshrimpy.quik.data.test` (the test package only).

## Cutting a release

1. Merge changes into `master`.
2. Bump `versionCode`/`versionName` in `presentation/build.gradle` if
   this should be a new version/tag. **`versionName` must be strict
   3-part semver (`X.Y.Z`, e.g. `1.0.0`)** — `generate-release-notes.yml`
   runs it through `semver.parse()`/`semver.lt()` to find the previous
   release for the changelog diff, and a 2-part version like `1.0`
   fails to parse (silently returns `null`), which throws
   `TypeError: Invalid version. Must be a string. Got type "object"`
   deep in the `generate_release_notes` job — hit this exactly once,
   with `versionName '1.0'`, fixed by using `1.0.0` instead.
3. Trigger the **Build and Release** workflow
   (`.github/workflows/build-and-release.yml`) via `workflow_dispatch`
   on `master` — it builds, signs, and publishes the GitHub Release
   automatically.

Required repo secrets (already configured as of this writing):
`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS` (`foxhole_messages_release`), `ANDROID_KEY_PASSWORD`.

**The release keystore is the app's permanent signing identity** — every
future release must be signed with the same key or existing users can't
update. Erik has a copy of `my-release-key.keystore`; if it's ever lost,
a new one will break update compatibility for anyone who installed a
prior release.

## Self-hosted F-Droid repo — dropped

`fdroid/` used to also drive a self-hosted F-Droid repo published to
GitHub Pages (a custom repo source someone would add manually in the
F-Droid app — separate from, and never required for, the GitHub
Releases, which have always worked fine).

Investigated why it never populated anything (user asked "why won't
the app show up on F-Droid") and found five stacked bugs verified by
installing fdroidserver 2.2.1 locally (matching what CI installs): a
publish-job/build-job path mismatch, a missing source checkout, dead
restore-from-gh-pages code in the wrong job, an invalid `fdroid update
--config` flag, and an unrecognized `PackageName` field in the app
metadata. Fixed all five, but hit a real wall: `fdroid update`
hard-requires a repo signing keystore to produce an index at all — no
flag/config combination produces a fully unsigned repo, contrary to
what the tool's own example docs suggest. That needs a new keystore
(separate from `ANDROID_KEYSTORE_BASE64`, which only signs the APK)
and new GitHub secrets to hold it.

Decision: dropped rather than finishing the keystore setup — priority
moved to a Google Play Store submission instead. Reverted the
`build-and-release.yml` publish job back to just the GitHub Release
(no F-Droid steps) and removed `fdroid/config.yml`. Left
`fdroid/metadata/com.foxhole.messages.yml` in place (including the
`PackageName` fix) since it's independently used by the *other*,
unrelated `fdroid-mr` job in `release-after-merge.yml` — a dormant,
unconfigured job (needs `FDROID_GITLAB_FORK`/`FDROID_GITLAB_TOKEN`,
neither set) that would submit a metadata MR to the official
`fdroid/fdroiddata` repo, the actual path to being listed in the real
F-Droid app. Not touched — out of scope here, noted for if it's ever
picked up.

## Preparing for Google Play

Erik has initiated a Play Console account and is waiting on Google's
verification. Did what's possible from the repo side ahead of that;
everything past this point needs Play Console access (his Google
account), which this sandbox can't touch.

**Done:**
- Bumped `targetSdkVersion` 33 → 34 in all modules (was already on
  `compileSdk 34`; Play requires targeting a recent API level). Verified
  this is safe rather than assumed: Android 14 (API 34) newly enforces
  a declared `foregroundServiceType` for any `startForeground()` call —
  `RestoreBackupService` was missing one and would have crashed at
  runtime on the backup/restore flow. Fixed (`dataSync` type +
  `FOREGROUND_SERVICE_DATA_SYNC` permission).
- Also fixed `BluetoothMicManager`'s `registerReceiver()` call, which
  listens for a system broadcast (`ACTION_SCO_AUDIO_STATE_UPDATED`)
  without specifying exported/not-exported — required since Android 13
  (API 33) for apps targeting 33+, so this was already a live crash on
  Android 13/14 devices before today's targetSdk bump, not something
  the bump introduced. Fixed via `ContextCompat.registerReceiver(...,
  RECEIVER_EXPORTED)`.
- **Fixed (was flagged as a follow-up, now resolved)**: the vendored
  `android-smsmms/` library had four more `registerReceiver()` calls
  with the same missing-exported-flag issue (`RateController`,
  `DownloadManager`, `TransactionService`, `MmsConfigManager` — the
  fifth, in `Transaction.java`, only runs on API ≤ 19 and was left
  alone since it can't hit this on any real device; `RateController`,
  `TransactionService`, `MmsConfigManager` and `Transaction.java` were
  later deleted as unreachable — see "Dead code removal" below). Root-caused this
  as the actual explanation for Erik's "pictures aren't being
  received" report: `DownloadManager.downloadMultimediaMessage()` —
  the method that downloads MMS attachment content after a WAP push
  notification arrives — calls an unguarded `registerReceiver()` for
  its download-result receiver (`DownloadManager.java:56`). On Android
  13+ this throws `SecurityException`, which gets silently swallowed
  by an outer `catch (RuntimeException e)` in `PushReceiver.java` (no
  crash, no log the user would see) — so the message/notification
  still arrives, but the actual image content never downloads. This
  was pre-existing at the already-shipped targetSdk 33 (not introduced
  by this session's 34/35 bumps), same as the `BluetoothMicManager`
  issue above, just undiscovered until it actually broke picture
  receiving in practice. Fixed all four the same way as
  `BluetoothMicManager`: SDK-gated `Build.VERSION.SDK_INT >=
  TIRAMISU` branch adding `Context.RECEIVER_NOT_EXPORTED` (all four
  are app-internal/self-only broadcasts — custom actions or a
  system broadcast only this app needs, no cross-app delivery
  required, so `NOT_EXPORTED` is correct rather than `EXPORTED`).

  Device-verified this fix as necessary but not sufficient — pictures
  still didn't arrive after shipping it (v1.2.4). Diagnosed the
  remainder using the app's own built-in file logger (`FileLoggingTree`
  + `Preferences.logging`, toggled via long-pressing "About" in
  Settings — writes a plain-text log to the Downloads folder), since
  ADB wasn't available (Erik was traveling, no laptop) and an Android
  bug report's bundled logcat turned out to be uncaptured/empty on his
  device (`dumpstate_log.txt` showed `logcat: Logcat read failure`).
  The captured log confirmed the v1.2.4 fix itself worked
  (`DownloadManager: receiving with system method` now logs cleanly,
  no more crash) but showed `SmsManager.downloadMultimediaMessage()`'s
  completion callback never firing afterward — no success, no error,
  ever. Root cause: that download's `PendingIntent` was created with
  `FLAG_IMMUTABLE` (`DownloadManager.java`). Android's MMS download
  API needs to fill result data (HTTP status) into that intent when
  the download finishes; an immutable `PendingIntent` silently blocks
  that on-device, so the callback never dispatches at all. The
  send-side `PendingIntent` (`QkTransaction.kt`) uses the same
  `FLAG_IMMUTABLE` pattern but only needs a plain result code (no
  filled-in extras), which is why sending appeared to work — though
  "Sent"/"Delivered" was never a reliable signal of true delivery to
  begin with (`Message.isDelivered()` hardcodes MMS delivery to
  `false` with a `// TODO`; those two labels only reflect the local
  handoff to the carrier succeeding). Fixed by switching the download
  `PendingIntent` to `FLAG_MUTABLE`. Left the send-side one untouched
  since it isn't broken.

  Device-verified this FLAG_MUTABLE fix was also necessary but not
  sufficient, and this time crashed loudly instead of hanging
  silently: `IllegalArgumentException: Targeting U+ (version 34 and
  above) disallows creating or retrieving a PendingIntent with
  FLAG_MUTABLE, an implicit Intent...`. Android 14+ added a rule that
  a mutable `PendingIntent` can't wrap an *implicit* intent (no
  explicit target app/component) — and the download intent
  (`new Intent(receiver.mAction)`) was exactly that, just a bare
  custom action string with nothing scoping it to this app. Fixed by
  adding `download.setPackage(context.getPackageName())` before
  building the `PendingIntent`, matching the same explicit-broadcast
  pattern `BroadcastUtils.sendExplicitBroadcast` already uses
  elsewhere in this same vendored library — keeps `FLAG_MUTABLE` (so
  the system can still fill in the HTTP status result) while
  satisfying the Android 14+ implicit-intent restriction. This is now
  two real, separate Android-version-specific bugs stacked in the
  same method (`DownloadManager.downloadMultimediaMessage`) — the
  registerReceiver fix (13+) and this one (14+) — both needed
  together for MMS pictures to actually download.

  **Device-verified working end-to-end** — Erik confirmed pictures
  both send and receive correctly (tested against his mom, a
  non-Foxhole-Messages recipient/sender) after both fixes landed.
  This was the actual root cause of the original "pictures aren't
  being received" report. Shipped as `versionCode 2245`/`versionName
  1.2.4` — see below.
- Removed the unused Firebase Crashlytics classpath (`build.gradle`) —
  never applied, no `google-services.json`, dead since the QUIK fork.
  Left as-is it would've been confusing noise when filling out Play's
  Data Safety form (looks like analytics collection; isn't).
- Added `bundleRelease` to `build-and-release.yml`'s build job — Play
  requires an Android App Bundle (`.aab`) for new app submissions, not
  a bare APK. The `.aab` is uploaded to the `build-artifacts` CI
  artifact (downloadable from the Actions run) alongside the APKs, but
  deliberately *not* attached to the public GitHub Release — an `.aab`
  isn't directly installable, and the public release page is for
  regular users sideloading `-release.apk`/`-fdroid.apk`.
- Fixed `metadata/en-US/short_description.txt` (was 91 chars, Play's
  limit is 80) and rewrote `full_description.txt` (was Markdown, which
  Play renders as literal text, not formatting; also stale — predated
  Message Sorting, link previews, OTP retention). Added
  `metadata/en-US/changelogs/2241.txt` matching the current release,
  fastlane-format, ready to paste into Play Console's release notes
  (500-char limit) if not automated. This is the same directory
  structure Google Play's `gradle-play-publisher`/fastlane tooling
  reads, so it's reusable once/if that gets wired up.

**Still needed, requires Erik's Google account (once verification
completes):**
- Store listing assets Play requires that can't be produced here: a
  1024×500 feature graphic, phone screenshots (min 2) — needs a real
  device or emulator, neither available in this sandbox. The existing
  `metadata/en-US/images/icon.png` (512×512) already meets Play's app
  icon spec.
- A **content rating questionnaire** and a **Data Safety form** are
  mandatory in Play Console. Based on an actual code read (not
  guessing): the app has no analytics/ads/crash-reporting SDK, no
  developer-run backend or account system, and no data leaves the
  device except (a) SMS/MMS send/receive over the carrier network
  (the app's core function) and (b) link-preview fetches, which
  contact whatever third-party host a URL in a message points to
  (same behavior already disclosed in the F-Droid metadata's
  `NonFreeNet` antifeature). Backups use Storage Access Framework to a
  user-chosen location — could be a cloud-backed provider, but only if
  the user themselves picks one via the system file picker; the app
  has no direct cloud integration. The existing root `PRIVACY` file's
  "I do not collect data" claim holds up against this reading.
- **SMS/Call Log permissions declaration**: the app requests
  `READ_SMS`/`RECEIVE_SMS`/`SEND_SMS`/`RECEIVE_MMS` (plus
  `READ_CONTACTS`), which puts it under Play's restricted "SMS or Call
  Log" permissions policy. This requires a separate in-console
  declaration justifying the core use case (replacing the default SMS
  app) — most rejections for messaging apps happen here. Distribution
  is also limited to users who can set the app as their default SMS
  handler. Budget real time for this before expecting a quick approval.
- **App signing**: Play App Signing is the standard modern setup —
  upload builds signed with an "upload key" (the existing
  `my-release-key.keystore`/`ANDROID_KEYSTORE_BASE64` can be reused for
  this, no new keystore required) and Google re-signs for distribution
  with a key it manages. Decide this in Play Console during the first
  release creation.
- Once there's a Play Console service account (Google Cloud → enable
  Play Developer API → create a service account → link it in Play
  Console → download the JSON key), automated publishing via
  `bundleRelease` + a plugin like Triple-T's `gradle-play-publisher`
  is realistic to wire into `build-and-release.yml` — deliberately not
  set up yet since it needs a secret that doesn't exist.

### v1.2.2 — targetSdk 35

Play's console flagged the v1.2.1 upload: it now requires targeting
API 35 (Android 15), not 34 — Google raises this minimum periodically
and this is expected, not something broken. Bumped `compileSdk`/
`targetSdkVersion` 34 → 35 in all five modules together this time
(missing this in just the `common` module is exactly what broke the
first targetSdk 34 attempt — see v1.2.1 above).

Checked what API 35 actually enforces before bumping blindly, same as
the 34 pass: the one real behavior change here is edge-to-edge display
being forced on by default for apps targeting 35, with the old
opt-out APIs becoming no-ops. The app has no explicit
`WindowCompat`/insets handling anywhere (verified — only one
`fitsSystemWindows="true"` in `collapsing_toolbar.xml`, nothing else).
This isn't a crash risk like the API 34 foreground-service/receiver
issues were, but it can mean content rendering behind the status/nav
bar on screens that don't already handle insets well — and it
potentially touches every screen, which can't be checked visually in
this sandbox. **Not fixed, flagged for Erik to eyeball after
sideloading v1.2.2** rather than attempting a blind UI-wide change.

**Confirmed broken on-device** — Erik reported message content blended
into the status bar and nav bar, matching the predicted risk exactly.
There's no user-facing Android Settings toggle for this (it's enforced
by the OS based on the app's declared `targetSdkVersion`, not a
runtime per-app setting; the "developer options app compatibility
override" trick only works on debuggable apps / userdebug-eng Android
builds, not a normal signed release APK on a normal phone).

Fixed in v1.2.3 with `android:windowOptOutEdgeToEdgeEnforcement` —
Google's own sanctioned temporary opt-out for exactly this transition
(restores the pre-35 behavior of respecting `statusBarColor`/
`navigationBarColor`/`windowLightStatusBar`, which is what this app's
whole theming system in `themes.xml` is built around, in both
light/`values/themes.xml` and dark/`values-night/themes.xml` — added
to `AppBaseTheme` in both, plus `AppLaunchTheme`, since
`QkThemedActivity` applies `AppTheme` → `AppBaseTheme` at runtime and
that's the only place proper insets handling would otherwise be
needed screen-by-screen). This is a stopgap, not a real fix: Google
has stated this opt-out attribute stops working in a future SDK
level, so this app will eventually need actual `WindowCompat`/insets
handling across its UI to look right edge-to-edge. Not attempted now
since it's a much bigger, unverifiable-in-this-sandbox change than a
one-line theme opt-out — noted here for whenever that becomes
unavoidable.

Discussed doing the real insets work immediately instead of the
opt-out. Decided against it for this pass: it touches essentially
every screen (Conductor Controllers + Activities + dialogs + the
full-screen gallery viewer), the message compose bar's IME-inset
handling specifically is the part most edge-to-edge migrations get
wrong, and none of it can be visually verified in this sandbox — a
wrong guess there risks trading one visible bug for several new ones,
discovered only after more sideload round-trips. **Erik agreed to
ship v1.2.3 with the opt-out now and tackle real insets handling next
week**, ideally screen-by-screen with device testing as we go rather
than one large blind change.

Also left `com.android.tools.build:gradle` at 8.2.2 (predates API 35's
release) rather than bumping AGP preemptively — compileSdk mismatches
with AGP are usually just a lint warning, not a hard failure, and an
AGP bump is a bigger, separate risk (often drags in a Gradle wrapper
bump too). Verify via the usual `build-on-pull.yml` pass before
assuming this is fine; if AGP itself needs bumping, that CI run will
show it.

Also worth knowing for later: Play is separately moving toward
requiring 16 KB memory page size support for apps with native
libraries (a different requirement than targetSdk). This project
bundles Realm, which ships native `.so` files — likely the next thing
Play flags after this, not urgent yet.

Play Console also warned (not blocking) that the `.aab` for v1.2.3
contains native code (Realm) with no debug symbols uploaded, making
native crash/ANR reports harder to read in Android vitals. Deferred —
not worth doing before real users exist to generate crash reports.
Whenever it's worth it, AGP can generate these automatically via
`android.buildTypes.release.ndk.debugSymbolLevel` in
`presentation/build.gradle`, wired into `build-and-release.yml`.

### targetSdk 37 (Android 17) — fork issue #39, 2026-11-30

Bumped `compileSdk`/`targetSdkVersion` 36 → 37 in all five modules. AGP 9.5.0 already supports it.
The Play Contacts Permission declaration (see Play Console notes) was **not** filed: builds ship on
GitHub only, and only Play needs it. File it before any Play upload of a 37 build.

Went through every "apps targeting 17" change on developer.android.com against the code:
- **Fixed: contact account columns.** Android 17 drops `ACCOUNT_NAME`, `ACCOUNT_TYPE` and
  `ACCOUNT_TYPE_AND_DATA_SET` from contact data. `CursorToContactImpl` asked for the last one, which
  would have failed the whole contacts query (names gone everywhere). Nothing read it, so it was
  removed from the query; `PhoneNumber.accountType` stays only to avoid a schema change
  (`ContactProjectionTest`).
- **SMS OTP protection: the default SMS app is not delayed (verified).** For apps targeting 37, SMS
  containing a one-time code is withheld for three hours (`SMS_RECEIVED_ACTION` not sent, SMS
  provider queries filtered); the pages don't say whether the default SMS app is exempt. Checked on
  the S23+ (Android 17, One UI 9) with a targeting-37 debug build set as default, 2026-11-30: a real
  login-code text reached `SmsReceivedReceiver` in the same second the phone network delivered it,
  sorted into Transactions with a notification. Not checked: whether a full sync (Settings → Sync)
  as a targeting-37 default app keeps a code received in the previous three hours.
- **Also verified there:** contact names in the inbox and the new-message list, receiving a normal
  text with its notification, sending (it went out as MMS, marked sent), and switching the default
  back to the release app (its sync kept stars).
- **Not verified: background audio.** Audio focus from the background now fails for targeting apps.
  `SpeakManager` (widget/notification "speak") requests focus only to duck other audio; the speech
  itself comes from the TTS engine, so the expected effect is no ducking, not silence. Skipped on the
  phone: it needs a notification button turned on and reads a message aloud.
- Not affected: widget bitmap limit (the widget's own `RemoteViews` set no bitmaps), `MessageQueue` or
  static-final reflection (only `PhotoViewAttacher`'s instance fields), `IntentSender` background
  starts (no `ActivityOptions`), content capture, native libraries (none since 2.9.0), local network,
  ECH/certificate transparency (no `INTERNET` permission), Bluetooth RFCOMM, large-screen orientation
  (no orientation or resizability locks in the manifest).

### targetSdk 36 (Android 16) — required by Aug 31, 2026

(The Contacts Permission declaration note that was here moved to the targetSdk 37 section.)

Play Console flagged the v1.3.0 upload: apps must target Android 16
(API 36) or higher by Aug 31, 2026, or updates get blocked entirely.
Unlike the 33→34→35 bumps, this one wasn't a one-line change:

- **AGP had to jump too.** This project was pinned to Android Gradle
  Plugin 8.2.2 / Gradle 8.2, which doesn't support compiling against
  API 36 at all. Researched the two options: AGP 9.x (requires Gradle
  9.1.0, a major-version jump with real risk of breaking this
  project's old toolchain — Kotlin 1.7.21, kapt, the Realm Gradle
  plugin, `jcenter()` still in the repo list) vs. staying on the 8.x
  line (AGP 8.11.0 officially supports up to API 36, needs only
  Gradle 8.13). Went with the safer 8.x option — bumped
  `com.android.tools.build:gradle` 8.2.2 → 8.11.0 and the Gradle
  wrapper 8.2 → 8.13 in the root `build.gradle`/
  `gradle-wrapper.properties`, then `compileSdk`/`targetSdkVersion` 35
  → 36 in all five modules (same set as every prior bump: `common`,
  `domain`, `data`, `presentation`, `android-smsmms`).
- **Predictive back becomes default-on at API 36**, and stops
  dispatching `onBackPressed()`/`KEYCODE_BACK` for anything not
  migrated to the new back APIs. This app's entire navigation model
  (Conductor `Controller.handleBack()` overrides across every screen,
  plus a few `Activity.onBackPressed()` overrides) predates predictive
  back entirely. Migrating all of it to `OnBackPressedCallback`/
  `OnBackInvokedCallback` is its own project — added
  `android:enableOnBackInvokedCallback="false"` to the `<application>`
  tag instead, the sanctioned temporary opt-out, to keep existing back
  behavior working unchanged until that migration happens for real.
- **Edge-to-edge lost its opt-out entirely.** `windowOptOutEdgeToEdgeEnforcement`
  (added in v1.2.3 as a stopgap for the same status-bar/nav-bar content
  bug Erik found on-device) is disabled outright at API 36, not just
  deprecated — there is no opt-out this time. The three
  `tools:targetApi="35"`-gated uses of it in `themes.xml`/
  `values-night/themes.xml` were left in place (harmless no-ops now,
  not worth churning) but the underlying bug **will reappear** the
  moment this ships. Discussed doing the real `WindowCompat`/insets
  work now instead of shipping the regression; **Erik chose to ship
  targetSdk 36 now and accept the regression**, same trade-off
  reasoning as v1.2.3 — the real fix touches every screen (Conductor
  Controllers + Activities + dialogs + the gallery viewer), can't be
  visually verified in this sandbox, and the deadline was real. Real
  insets handling is still the eventual fix, now with no stopgap
  available; noted here as higher-priority than before.
- **16 KB native-library page-size compatibility**: researched
  separately, not yet acted on. Google's deadline for this (May 31,
  2026) has already passed as of this writing, and it specifically
  affects apps bundling native `.so` libraries — which this app does,
  via Realm. Realm Java (`io.realm:realm-gradle-plugin`, the version
  this project uses — distinct from the actively-maintained Realm
  Kotlin SDK) has documented, unresolved 16 KB alignment issues
  upstream, and it's unclear whether any Realm Java release actually
  fixes this. Play Console's policy-status page has only ever flagged
  the targetSdk-36 issue, not a 16 KB one, for this app's uploads, so
  it isn't blocking anything today — but it's a real, currently
  unsolved risk if Play starts enforcing it for this app specifically.
  Flagged here rather than investigated further, since fixing it (if
  even possible without a Realm upstream fix) is a separate, likely
  much larger effort than this pass.

  **Update:** Play Console's pre-launch report flagged this exact
  issue on the v1.3.1 upload ("Recompile your app with 16 KB native
  library alignment"), confirming it's real rather than theoretical.
  Checked for an upstream fix: Realm Java added 16 KB ELF packaging
  support in **10.19.0** (2024-09-13, issue
  [#7894](https://github.com/realm/realm-java/issues/7894)) — this
  project was pinned to 10.15.0, four minor versions behind. Bumped
  `realm_version` to `10.19.0` (its documented minimum Gradle/AGP
  requirements — Gradle 7.5+, AGP 7.4.0+ — are well below what this
  project already runs, so no toolchain conflict expected).

  Also researched jumping to AGP 9.0 while looking at this, since it
  was asked about directly. Concluded against it for now: AGP 9.0
  requires Kotlin Gradle Plugin 2.2.10, a five-major-version jump from
  this project's Kotlin 1.7.21 that also means adopting the K2
  compiler — real risk given how much this project leans on `kapt`
  (Dagger, Glide, Moshi, Realm's annotation processor). AGP 9.0 also
  hides the old `BaseExtension`/variant APIs outright, and Google's
  own release notes warn that old-style Gradle plugins can fail
  outright under it — `io.realm:realm-gradle-plugin` hasn't been
  restructured for AGP 9's new DSL as far as could be found, so it's
  a real risk of the build just not working, with no fix available
  under our control if so. The provided escape hatch
  (`android.newDsl=false`) is explicitly temporary, removed entirely
  in AGP 10 (mid-2026). Staying on AGP 8.11.0 - already sufficient for
  compileSdk 36, Play's actual requirement - until something concrete
  forces the AGP 9 jump.

  **Shipped as `versionCode 2249` / `versionName '1.3.2'`** alongside
  removing the "Copyright" row from the About screen (Erik's separate
  ask, same pass) — a straightforward strings.xml/layout removal, no
  click handler existed for that row to begin with.

### Real edge-to-edge insets handling

Erik confirmed the predicted edge-to-edge regression on-device after
sideloading the targetSdk 36 build (content behind the status/nav
bars, same symptom as the original v1.2.3 bug) and asked for the real
fix this time, since no opt-out exists anymore.

Centralized in `QkActivity` rather than touching every screen's
layout individually, since almost every screen already funnels
through its `setContentView()` override:
- `onCreate` calls `WindowCompat.setDecorFitsSystemWindows(window,
  false)` unconditionally (previously this only happened implicitly
  via OS enforcement on API 35+ with no opt-out at 36 - doing it
  explicitly here makes behavior consistent on API < 35 too, where it
  was never forced before).
- `setContentView` (both overloads) now also calls a new
  `applyEdgeToEdgeInsets()`, which installs a
  `ViewCompat.setOnApplyWindowInsetsListener` on `android.R.id.content`
  (the framework-provided container every activity's content view sits
  inside, regardless of whether that's a `DrawerLayout`, `LinearLayout`,
  or `ConstraintLayout` root — found this to be a cleaner single
  integration point than trying to special-case every root layout
  type) and pads it by `systemBars() or ime()` insets (top + bottom).
  Unioning in the IME type means the same listener also keeps
  `ComposeActivity`'s message input bar above the keyboard when it's
  showing, without a separate screen-specific override — this was
  flagged ahead of time as "the part most edge-to-edge migrations get
  wrong," so folding it into the generic path rather than bolting it
  on later seemed safer.
- This works out visually because `Toolbar`'s background
  (`?attr/colorPrimary`) and `windowBackground` are the *same* color
  in this app's theme (`@color/backgroundLight`/`backgroundDark`) —
  so whether the reserved padding strip shows the window background or
  a toolbar's own background, it's indistinguishable. Confirmed this
  before relying on it rather than assuming.
- `GalleryActivity` (the full-screen image viewer, with its own
  translucent overlay toolbar) is the one screen that should stay
  genuinely edge-to-edge — added an overridable `applyContentInsets`
  flag (default `true`) that it sets to `false`, so only its toolbar
  gets top-padded while the image content behind it still draws
  full-bleed.
- `MainActivity`'s nav drawer wasn't special-cased — since it's a
  sibling child of the same padded `android.R.id.content` container as
  the main content pane, it inherits the same top/bottom padding
  automatically, so its header no longer sits under the status bar
  either. Traded away the "drawer background extends behind the status
  bar" look in exchange for not writing screen-specific handling for
  it; can revisit if it looks wrong once sideloaded.
- Dialogs (`AlertDialog`, etc.) use their own separate `Window`
  instance and aren't affected by an Activity's
  `decorFitsSystemWindows` setting, so they needed no changes.

**Device-verified working** — Erik sideloaded and confirmed all three
checks: no more status/nav bar overlap across the main screens, back
button/gesture still works everywhere, and the keyboard doesn't cover
the compose message box. First-pass insets handling landed clean, no
follow-up round needed.

**Shipped as `versionCode 2248` / `versionName '1.3.1'`** (semver
patch bump — targetSdk 36 plus the insets fix are platform/behavior
work, not a new user-facing feature).

## Post-launch roadmap (after the first Play release)

Requested by Erik, deliberately deferred rather than done now — the
priority is getting v1 through Play review first.

**Update:** Erik decided to build the whole list out now rather than
wait ("let's knock them all out at once"), after the MMS fix landed
and things settled down. Working through it item by item below, each
with its own commit, verified via CI as usual. Progress notes appear
inline under each item as they're completed.

1. **MMS backup support.** Extend backup/restore to cover MMS, not
   just SMS — MMS messages carry attachments and more structure than
   SMS, so the backup file format and `BackupRepositoryImpl`'s
   read/write logic both need to grow to handle them. Manual/
   user-triggered only, same as the existing SMS backup flow
   (`BackupController`/`BackupPresenter`) — **no auto-backup**. Erik
   explicitly wants the user to trigger backups themselves rather
   than the app doing it automatically (e.g. on Wi-Fi connect); that
   idea was considered and dropped.

   **Done.** `BackupRepositoryImpl`'s JSON backup format
   (`BackupMessage`) gained `isMms`/`mmsSubject`/`mmsRecipients`/
   `mmsParts` (a new `BackupPart` per attachment/text part — binary
   parts base64-encoded via `data`, text parts via `text`, matching
   how `MmsPart` already splits these). Old backup files without
   these fields still parse fine (`isMms` defaults `false`) since
   Moshi is already configured with `KotlinJsonAdapterFactory`, which
   honors Kotlin default parameter values for missing JSON keys — no
   backup-format version bump needed. `mmsRecipients` is sourced from
   the parent conversation's current recipient list rather than
   per-message, since `Message.address` for MMS only ever tracks the
   FROM address (confirmed by reading `CursorToMessageImpl.getMmsAddress`)
   — this app doesn't track a message's own TO list anywhere, so "the
   conversation's recipients" is the closest faithful equivalent, same
   assumption the rest of the app already makes about MMS grouping.

   Restore reconstructs each MMS message via `PduPersister.persist()`
   (`android-smsmms`'s `com.google.android.mms.pdu_alt` package) —
   the same mechanism this app's real incoming-MMS pipeline already
   depends on (`PushReceiver.java`) — rather than hand-writing rows
   into the MMS content provider's part/addr tables directly, which
   would've been far more fragile to get right without a device to
   test on. Inbox messages (`boxId == MESSAGE_BOX_INBOX`) are rebuilt
   as a `RetrieveConf`; anything else (sent/drafts/outbox) as a
   `SendReq` — both via their public no-arg constructors plus setters
   (`setFrom`/`addTo`/`setSubject`/`setDate`/`setBody`), since their
   headers+body constructors are package-private and only usable by
   the real `PduParser`. Parts are rebuilt into a fresh `PduBody` via
   the same part-building shape `Transaction.java`'s `buildPdu()`
   (since deleted) used for composing outgoing MMS (content-type/name/
   content-location/content-id/data per part), and a SMIL layout part
   is regenerated fresh from those parts on every restore rather than
   preserved from backup — SMIL is just a layout description derived
   from the other parts, the same as when composing a brand new MMS,
   so there's nothing to lose by not carrying the original through the
   backup file. After all messages are restored (SMS and MMS both),
   the existing `syncRepo.syncMessages()` call at the end of
   `performRestore()` was untouched — it already re-syncs the entire
   MMS/SMS content provider into Realm generically, so newly-persisted
   MMS rows get picked up the same way real incoming MMS already are,
   no separate sync path needed.
2. **Remove the stale "SMS only" disclaimer.** Once (1) ships,
   update `R.string.backup_disclaimer` ("Currently, only SMS is
   supported by Backup and Restore. MMS support and scheduled backups
   will be coming soon!") on the Backup screen — at minimum drop the
   "MMS support... coming soon" half since it'll be true. The
   "scheduled backups" half should just be removed outright (not
   reworded to "coming soon" indefinitely), since auto/scheduled
   backup isn't planned at all now. This is a consequence of (1), not
   an independent task; don't touch the string until MMS backup is
   actually shipped.

   **Done.** Replaced with "Backups are created manually, whenever you
   tap the backup button below." — drops both the MMS caveat (no
   longer true) and the scheduled-backups mention (not planned) in one
   pass, per the note above. Only the base `values/strings.xml` was
   updated; the ~40 other-locale translations of this string were left
   as-is (stale/untranslated), consistent with how this fork already
   treats locale files — they lag behind the English source until
   re-translated upstream, not something to hand-edit per-change.
3. **Deleted-message trash/recovery.** A new "Trash" entry in the
   main nav drawer (`presentation/src/main/res/layout/drawer_view.xml`
   — sits alongside the existing `archived` `LinearLayout` row at
   line 51, same `DrawerRow`/`DrawerIcon`/`DrawerText` style pattern,
   placed under/near "Archived") listing recently deleted messages
   with a restore action. Needs actual design decisions before
   building: this app currently hard-deletes messages
   (`MessageRepository.deleteMessages`) rather than soft-deleting, so
   this requires a schema change (a `deletedAt`/`isDeleted` field on
   `Message`, a new Realm schema version bump like the ones in the
   Message Sorting work), updating every delete call site to
   soft-delete instead, filtering soft-deleted messages out of normal
   conversation views, and auto-purging permanently after **30 days**
   in the trash (Erik confirmed this retention period) — likely a
   daily `JobService` following the same pattern as
   `AutoDeleteService`/`OtpRetentionService`.

   **Done.** `Message.deletedAt: Long?` (schema v17→18, nullable so
   existing rows default to "not deleted"). The existing
   `DeleteMessages` interactor (used everywhere a user deletes a
   message — Compose/Main/Scheduled/BlockedMessages/ConversationInfo)
   now calls a new `MessageRepository.trashMessages()` (sets
   `deletedAt`) instead of the original `deleteMessages()` (which is
   kept as-is, unchanged, since it's also used internally by
   `ReceiveMmsWorker`/`ReceiveSmsWorker`/`ActionDelayedMessage` for
   non-user-initiated cleanup that should stay a real hard delete, not
   go to Trash). Trashing does *not* touch the system SMS/MMS content
   provider — only the permanent purge does — since this app always
   displays messages from its own Realm copy, never re-reads the
   provider, so nothing is lost for restore purposes either way.
   `getMessagesBase` (the thread view query) and
   `ConversationRepositoryImpl.updateConversations`'s `lastMessage`
   lookup both now filter `isNull("deletedAt")`, so trashed messages
   disappear from the thread and from conversation snippets/dates
   immediately. The narrower notification-building queries
   (`getUnreadMessages`/`getUnreadUnseenMessages`/
   `getLastIncomingMessage`) were originally left unfiltered, but all
   three now filter `deletedAt` too (verified 2026-11-17).

   New `RestoreMessages` interactor (mirrors `DeleteMessages`) clears
   `deletedAt` and calls `updateConversations`. New
   `PurgeTrashService`/`PurgeTrash` (mirrors `OtpRetentionService`/
   `DeleteOldOtps`) hard-deletes (provider + Realm) anything trashed
   over 30 days ago — scheduled unconditionally in
   `QKApplication.onCreate`, since unlike OTP retention this isn't
   user-configurable.

   **Bug found on device-verify:** the "Done" note above was wrong —
   deleting an entire *conversation* (the common swipe/long-press
   action on the main inbox list) never went through `DeleteMessages`
   at all. It's a separate path: `DeleteConversations` interactor →
   `ConversationRepository.deleteConversations()`, which
   unconditionally hard-deleted the `Conversation` row, hard-deleted
   every `Message` in that thread, and deleted the thread from the
   system content provider — completely bypassing Trash. Only
   deleting individual messages *within* a conversation (Compose/
   QkReply) actually went through `DeleteMessages`/`trashMessages()`.
   Erik caught this by sideloading and testing: deleted messages
   weren't showing up in Trash.

   Fixed by changing `ConversationRepositoryImpl.deleteConversations()`
   to trash (not hard-delete) the thread's messages, and to leave the
   `Conversation` row itself in place with `lastMessage`/`draft`
   cleared instead of deleting it. That's sufficient for it to
   disappear from every list on its own: `getConversationsBase()`
   already requires `isNotNull("lastMessage") OR isNotEmpty("draft")`,
   so a conversation with both cleared is already invisible without
   needing a new query condition. Restoring any of its messages from
   Trash (`RestoreMessages` → `updateConversations()`) naturally
   recomputes `lastMessage` and brings the conversation back. No
   longer touches the system content provider on delete, matching how
   individual-message trashing already works — only the eventual
   `PurgeTrashService` purge does, one message at a time via each
   message's own `getUri()`. `ConversationRepository.deleteConversations()`
   has exactly one caller (`DeleteConversations` interactor), so this
   was safe to change in place without touching the interface.
   Known minor gap left as-is: after all of a conversation's messages
   are purged, its now-empty `Conversation` row isn't itself cleaned
   up (harmless — already permanently invisible via the same
   lastMessage/draft filter, just an unused row in Realm).

   New `feature/trash/` screen (`TrashActivity`/`Controller`/
   `Presenter`/`View`/`State`/`Adapter`, modeled on the existing
   `BlockedMessages` screen) lists trashed messages with a restore
   button and, per Erik's explicit ask, a manual "Delete forever"
   button too (with the same confirm-dialog pattern used everywhere
   else in the app) — so permanent deletion doesn't have to wait for
   the automatic 30-day purge. New "Trash" drawer row sits right
   under "Archived", as planned.

   Also added, per Erik's follow-up ask: an "Empty Trash" toolbar
   action (top-right, `R.menu.trash`) that permanently deletes
   everything currently in Trash in one confirm dialog, rather than
   only per-message. New `MessageRepository.emptyTrash()`/`EmptyTrash`
   interactor mirror `purgeTrash()`/`PurgeTrash` minus the age filter
   (deletes every message with a non-null `deletedAt`, not just ones
   past the 30-day cutoff).
4. **Custom inbox tabs.** Let the user create, rename, delete, and
   reorder tabs, instead of the fixed Personal/Transactions/
   Promotions/Starred set. Requested UX: a "+" at the end of the tab
   strip to add a new (user-named) tab; long-press an existing tab for
   a Delete/Rename menu; long-press also enables drag-to-reorder.

   Membership decision (Erik confirmed): custom tabs work exactly
   like the existing "Move to..." feature — moving a conversation to
   a custom tab sets an override *and* persists a rule for that
   sender, so future messages from them land in the same tab
   automatically. Same mechanism as today's
   `Conversation.categoryOverride` + `SenderCategoryRule` (the
   existing "Move to..." toolbar action from the Message Sorting
   work), just extended to arbitrary user-defined tabs instead of
   only the 3 fixed classifier categories.

   Still a bigger change than it sounds: today `Tab`
   (`feature/conversations/Tab.kt`) is a fixed 4-value enum, and
   `categoryOverride`/`SenderCategoryRule` are typed around the fixed
   `Category` enum (PERSONAL/TRANSACTIONAL/PROMOTIONAL). Needs a
   persisted, ordered list of user-defined tabs (new Realm model,
   another schema bump) to replace the hardcoded enum, and
   `categoryOverride`/`SenderCategoryRule`/`ConversationRepository.
   getConversationsByCategory`/`ConversationsPagerAdapter` all need to
   move from "typed to 3 fixed categories" to "keyed by an arbitrary
   tab ID." Starred stays separate either way (it's the `isStarred`
   flag, not a category).
5. **Change the notification bar icon.** Erik wants the status bar /
   notification tray icon changed. Current assets are flat PNGs, only
   at `drawable-xxxhdpi/` (no other density buckets exist for these):
   `ic_notification.png` (new message), `ic_notification_worker.png`
   (background sync), `ic_notification_failed.png` (send failure) —
   referenced from `NotificationManagerImpl.kt`.

   Design direction (Erik confirmed): reuse the app's current
   launcher icon design — the chat bubble with three dots
   (`ic_launcher_foreground.xml`: cream `#F5F1E6` bubble path, three
   `#2F4A3D` dot paths, recovered in the v1.1.0 decompile pass) —
   rather than a brand-new design. Since Android status bar icons must
   be a flat white silhouette on transparent (no color, per Android's
   notification icon guidelines), the three dots can't stay a second
   fill color like they are on the launcher icon — they'll need to
   become transparent cutouts in the bubble silhouette (e.g. an
   evenOdd/subtracted path) so the icon renders as one white bubble
   shape with three punched-out dots, not two colors. Needs new art
   for all three variants (new message/worker/failed) in this style —
   not yet produced. Note the actual app *launcher* icon itself is a
   separate asset and is unaffected by this — only the small
   status-bar notification icons change.

   **Done.** Since bespoke bubble+badge glyphs for the worker/failed
   variants can't be visually verified in this sandbox, only
   `ic_notification.xml` (new message) uses the bubble-with-cutout-
   dots design; `ic_notification_worker.xml`/`ic_notification_failed.xml`
   reuse this project's existing, already-proven Material `ic_sync`/
   `ic_cancel` glyph paths in white instead of a risky hand-derived
   bubble variant. All three are now vector drawables in `drawable/`
   (the old flat `drawable-xxxhdpi/` PNGs were removed) — the
   evenOdd fill rule punches the three dot circles out of the bubble
   path as transparent holes.

   Erik reported the bubble glyph looked small in the status bar once
   sideloaded. Root cause: the bubble path's coordinates were carried
   over directly from `ic_launcher_foreground.xml`, which targets
   Android's adaptive-icon format — a 108x108 viewport where only the
   inner ~66x66 "safe zone" is meant to hold visible content, since
   the OS applies its own mask/crop around it. Status bar icons have
   no such mask, so that same built-in padding just reads as dead
   space and makes the glyph look undersized. Fixed by scaling the
   bubble+dots path 1.4x about the viewport center (`ic_notification.xml`
   only — `_worker`/`_failed` reuse stock Material glyph paths that
   were already appropriately sized for a 24dp icon and don't have
   this issue).
6. **Pinch-to-zoom text size in the message thread.** Erik wants a
   toggle (in addition to the existing font size setting) that lets
   the user pinch-to-zoom the message thread itself to freely resize
   text, instead of being limited to the 5 fixed steps
   (`Preferences.textSize`: SMALL/NORMAL/LARGE/LARGER/SUPER —
   `domain/.../util/Preferences.kt`) that `TextViewStyler.setTextSize`
   currently maps to fixed dp values per text role
   (`common/util/TextViewStyler.kt`) and which apply app-wide via
   every `QkTextView`/`QkEditText`. The existing "Font size" row lives
   in `SettingsController`/`SettingsState` (`binding.textSize`,
   `R.string.settings_text_size` picker dialog, `R.array.text_sizes`)
   — the new toggle should sit near it, following the same
   toggle-then-behavior-change pattern as other settings switches in
   that controller.

   This needs actual design decisions before building, since pinching
   only makes sense scoped to the conversation thread (not every
   `QkTextView` in the app the way the current preference works): a
   `ScaleGestureDetector` on the message `RecyclerView` in
   `MessagesAdapter`/the compose screen, a persisted scale factor
   (per-conversation or global — TBD), and a decision on whether it
   fully replaces the fixed-size setting when enabled or just acts as
   a temporary multiplier on top of whichever fixed size is currently
   selected.

   **Done.** Erik confirmed: fully replaces the fixed setting when
   enabled, and the scale is global (matching how Font size already
   works app-wide), not per-conversation. Added `Preferences.pinchToZoom`
   (toggle) and `Preferences.messageTextScale` (persisted `Float`,
   default `1f`, clamped `0.5f..3f`). `MessagesAdapter` checks the
   toggle when binding message body text: on, it multiplies
   `TextViewStyler.PINCH_ZOOM_BASE_PRIMARY`/`_EMOJI` (the existing
   NORMAL-step values) by the scale directly instead of going through
   `TextViewStyler.setTextSize`, so it's scoped to just the thread's
   message bubbles, not every `QkTextView`. `ComposeActivity` attaches
   a `ScaleGestureDetector` via a `RecyclerView.OnItemTouchListener`
   on `binding.messageList` (`onInterceptTouchEvent` always returns
   `false` so normal scrolling/clicks are untouched; the detector just
   observes touch events alongside them, and only acts when the
   toggle is on) — each `onScale` callback updates the persisted
   scale and calls `notifyDataSetChanged()` so bubbles resize live
   during the gesture. Toggle sits right under "Font size" in
   Settings.
7. **Rename the "QK Reply" section in Settings.** In
   `notification_prefs_activity.xml`, the category header
   (`qkreplyTitle`, `@string/settings_category_qkreply`, currently
   "QK Reply") should become "Quick Reaction Force Reply", and the
   toggle row underneath it (`qkreply` `PreferenceView`,
   `@string/settings_qkreply_title`, also currently "QK Reply") should
   be abbreviated to "QRF Reply". Just a strings.xml rename — the
   `settings_qkreply_summary`/`_tap_dismiss_*` strings and the actual
   QK Reply popup feature/functionality are unaffected.

   **Done.** Straight strings.xml rename, as planned.
8. **Move "Support the developer" out to the main Settings menu.**
   Currently it's a `PreferenceView` row (`R.id/support`,
   `@string/about_support_title` "Support the developer",
   `@string/about_support` summary) inside the About screen
   (`about_controller.xml`/`AboutPresenter.kt`, opens
   `ExternalNavigator.showVenmoDonation()`). Erik wants it moved to
   sit on the main Settings screen, under the existing "About Foxhole
   Messages" row (`R.id/about`, `settings_controller.xml:241`,
   `@string/settings_about_title`) — i.e. promoted up a level rather
   than requiring a tap into About first. Also append "Tap here" after
   the word "development" in the summary text (currently
   `@string/about_support`: "All features are free — donate via Venmo
   if you'd like to support development").

   **Done.** Removed the row from `about_controller.xml`/
   `AboutPresenter.kt` and added it to `settings_controller.xml`
   under the "About Foxhole Messages" row, reusing the
   `ic_favorite_black_24dp` heart icon and the same
   `about_support_title`/`about_support` strings — wired through
   `SettingsPresenter`'s existing generic `preferenceClicks()`
   handling, same as every other Settings row.
9. **Default "Auto-Compress MMS Image Attachments" to Automatic.**
   Currently defaults to `1000` (KB) — `Preferences.kt`:
   `val mmsSize = rxPrefs.getInteger("mmsSize", 1000)`. Change the
   default to `-1` (Automatic, `R.array.mms_sizes_ids`), which uses
   the carrier's actual reported `MMS_CONFIG_MAX_MESSAGE_SIZE` (and
   caps dimensions to the carrier's reported max width/height) instead
   of a guessed flat KB budget — confirmed via Erik's device logs that
   his carrier's real limit (1200KB) is larger than the 1000KB
   default, and that Automatic fixed visibly pixelated GIFs (GIFs have
   no quality knob, only resolution, so a bigger real byte budget means
   less forced downscaling). Same reasoning as the original 300→1000KB
   default bump earlier — just discovered Automatic is strictly better
   than any fixed number, not a specific KB value.

   **Done.** One-line default change, as planned.

Also fixed along the way, not part of the original 9-item list: the
notification icon (item 5) looked too small on-device after shipping —
scaled up 1.4x, see item 5's notes above. And per a follow-up ask, the
About screen's "Based on" row (which linked to the upstream
octoshrimpy/quik repo) was removed entirely — dropped the row,
`ExternalNavigator.showUpstreamRepo()` (now unused), and its two
strings.

**Shipped as `versionCode 2246` / `versionName '1.3.0'`** (semver minor
bump — Trash, MMS backup, and pinch-to-zoom are all new features).
Covers roadmap items 1, 2, 3, and 5–9 above. Item 4 (custom inbox
tabs) is deliberately not included — Erik wants to hold off on it for
now, so it stays pending for a future release.

Uploading the `v1.3.0` `.aab` to Play Console's closed testing track
failed: "Version code 2246 has already been used." Play tracks
versionCodes globally across every track (production, testing,
internal, even abandoned drafts) — Play Console's "Previous release"
panel only shows the last *live* release (2244/1.2.3), so this
conflict came from some other Play Console upload attempt outside
this repo's history, not from anything visible here. Since nothing in
the app actually changed, bumped **`versionCode` only, to `2247`**,
keeping `versionName '1.3.0'` — this deliberately breaks the usual
1:1 versionCode↔versionName pairing this project has followed for
every other release, but a Play-packaging-only retry doesn't warrant
a new public GitHub release/tag (`v1.3.0` already exists and is
public). Built via `build-and-release.yml` with `publish_release:
false` so it lands as a draft release rather than touching the
existing public `v1.3.0` tag/release — the `.aab` was pulled from
that run's `build-artifacts` CI artifact, same as always, and the
draft can be discarded.

## v2.x — Play Store release, obfuscation, and the traps found along the way

The app is live on Google Play as of the 2.x line. Current shipped
version is **`versionCode 2294` / `versionName '2.17.0'`**. (2.3.1 was
split across two versionCodes: the public GitHub release `v2.3.1`
carries 2259, and 2260 is the same tree with `minSdk` raised, built as a
draft for Play — see the minSdk note under Play Console notes.)
Everything between 1.3.2 and here was released through the normal
process above; what follows is the part worth carrying forward, not a
changelog.

### Obfuscation / R8 — why `proguard-rules.pro` looks the way it does

Play Console's Android vitals flagged "App optimization is below our
threshold — Obfuscation (1%)" with a **Feb 2027 deadline**. Root cause
was in `presentation/proguard-rules.pro`: a project-wide
`-dontobfuscate` plus a blanket `-keep class dev.octoshrimpy.quik.**
{ *; }`, which together meant R8 renamed essentially nothing
regardless of `minifyEnabled true`. Removing those took Play's number
1% → 19%, still under its 25% bar. A second pass removed three more
blanket keeps — `dagger.**`, `io.reactivex.**`,
`androidx.activity.result.**` — none of which were needed (Dagger 2
resolves at compile time into directly-referenced generated code;
RxJava and ActivityResultContracts are ordinary compiled calls, not
reflection). That took coverage to **93.5%**.

**Don't guess at this number again.** `.github/scripts/obfuscation_report.py`
computes it from R8's own `mapping.txt` during every release build and
writes it to the Actions job summary, along with a table of which
packages still hold unrenamed classes. Play's exact methodology isn't
published so their figure won't match exactly, but it makes the effect
of a keep-rule change visible in five minutes instead of a release
cycle.

Rules that must **stay**, each for a real reflection dependency:
- (Until 2.9.0: `dev.octoshrimpy.quik.model.**`, because Realm reflected
  on model classes by exact name. Room doesn't, so the rule was removed.)
- `PhotoViewAttacher`'s private scale fields — `GalleryPagerAdapter`
  writes them reflectively to get around the library's public setter.
- **`* extends androidx.work.Worker` plus its `(Context,
  WorkerParameters)` constructor** — `InjectionWorkerFactory` rebuilds
  every Worker via `Class.forName(workerClassName)`, using the name
  **WorkManager persisted in its own database when the work was
  enqueued**. Renaming Workers orphans any work a previous version
  scheduled: its stored class name no longer resolves and that work
  fails forever. This was found the hard way — removing the blanket
  keep silently broke background work.

### WorkManager traps (all three cost a full diagnostic cycle each)

1. **`doWork()` exceptions are invisible.** WorkManager catches
   anything thrown out of `doWork()` into its own logcat output, which
   nobody capturing the in-app file log ever sees. A worker that
   crashed instantly and one that hung forever produce **byte-identical
   logs** — "started", then silence. Wrap `doWork()` in try/catch with
   `Timber.e`. `ClassifyExistingMessagesWorker` does this now; do the
   same in any new Worker.
2. **`ExistingWorkPolicy.KEEP` silently discards new requests** while a
   previous run under the same unique name is unfinished — and an
   interrupted run stays unfinished indefinitely. One early hang left
   "Sort existing messages" permanently dead: every subsequent tap, on
   every subsequent build, was dropped before reaching any worker code.
   User-initiated work should use `REPLACE`.
3. **Never derive a unique-work name from `class.simpleName`** — R8
   renames it, WorkManager persists it, and the name then changes
   between builds, orphaning already-scheduled work and registering a
   duplicate beside it. `HousekeepingWorker`/`ClassifyExistingMessagesWorker`
   use string literals for exactly this reason.
4. **Periodic work re-registered at every app start must use `ExistingPeriodicWorkPolicy.KEEP`.**
   On WorkManager 2.8.0, `UPDATE` ran the work again on every start (checked on the S23+ with
   `RetentionWorker`). `HousekeepingWorker` uses `KEEP` too since #50.

All scheduled work is WorkManager now: `RetentionWorker` replaced the `AutoDeleteService`/
`OtpRetentionService`/`PurgeTrashService` JobServices after 2.6.2 (one worker, three unique-work
names). `QKApplication` cancels their old JobScheduler jobs (ids 8120235–8120237) at start and
schedules or cancels each retention job from its setting, which also covers upgrades.

### Room (2.8.0) — the database since #44

Realm was replaced by Room in 2.8.0 and removed from the app in 2.9.0 (no Realm library, plugin or
kapt). Realm notes elsewhere in this file are history; the batching and "look up once per address"
advice still applies.

- **Relations are not stored inside objects.** `Conversation.recipients/lastMessage`, `Message.parts/
  emojiReactions`, `Recipient.contact`, `Contact.numbers` and `ContactGroup.contacts` are `@Ignore`
  fields that `db/Relations.kt` fills after a query. A repository must fill them for every object it
  returns. Links are columns (`lastMessageId`, `contactLookupKey`, `targetMessageId`) and join tables
  (`ConversationRecipient`, `ContactGroupMember`). An MMS part belongs to the message whose
  `contentId` equals `MmsPart.messageId`.
- **Live lists use `database.observe(Tables.X) { query }`** (`db/Observe.kt`), not Room's own Flow
  DAO methods: Room only refreshes when a table named in the SQL changes, which misses relations
  (a renamed contact on the inbox).
- **Screens get database updates on the main thread.** Room's live lists send updates from a
  background thread; Realm used the main thread, and screens assume it. Collect a database Flow in a
  main-thread scope (`presenterScope`, `viewModelScope`, a view's `bindScope`), never in an IO scope;
  put only the blocking work in `withContext(Dispatchers.IO)`. `MainThreadDatabaseUpdatesTest`
  enforces it. Missing this crashed group threads in 2.8.0–2.9.1.
- **Main-thread reads (#71, closed 2026-11-21):** debug builds don't call `allowMainThreadQueries()`,
  so Room throws on any database read on the main thread during testing. Release builds keep it **on
  purpose**: the Note 10 isn't used for daily messaging, so a read the sweep missed would first show
  up on Justin's phone, where allowing it costs about 1 ms and flipping it would crash. Don't remove
  it from release without a way to catch misses first. Read in the background (`withContext(Dispatchers.IO)`,
  then back on the main thread for the screen). `newState {}`'s block runs on the main thread: read first, then pass the
  result in. Conversations carry `unreadCount`, filled by `Relations.conversations`.
- **App-only fields:** the full sync keeps `AppOnlyMessageFields` and `AppOnlyConversationFields`
  (`SyncRepositoryImpl.kt`); `SortingAndSyncDataTest` fails if a new field on either isn't classified.
- **The importer** (2.8.0 only, `RealmImporter`, removed in 2.9.0) copied the app-only data from
  `files/default.realm` once and set `fh_roomImportVersion`. From 2.9.0, `RealmFilesCleanup` deletes
  the old Realm files at launch when that marker is set. A phone that goes from 2.7.x straight to
  2.9.0 or later keeps its messages (rebuilt from the phone's store) but loses stars, Trash, sorting,
  drafts, tab moves and other app-only data; to recover them, install 2.8.0 first.
- **Schema changes:** raise `FoxholeDatabase`'s version, add an `AutoMigration` (or a `Migration` when
  Room can't work it out), commit the new `data/schemas/.../N.json`, and add a case to `MigrationTest`
  (version 2, #84, is the first). The first test run after a schema change can fail with "Missing
  file N.json", because the tests copied the schema folder before the compiler wrote it. Run it again.

### Material 3 colours (#152)

- **Take colours from theme roles** (`?attr/colorSurface`, `?attr/colorOutline`, …), not `@color/…`.
  On Android 12+ `QkThemedActivity` replaces the palette at runtime, built by `Colors.paletteOptions()`
  from the theme colour or the wallpaper. Below 12 that call does nothing, and the palette is
  `colors_material3.xml` (made from the default `#0097A7`, light and night), with picked colours
  still used for accents.
- **`colorPrimary` is the accent**, not the toolbar background (`colorSurface`). The window background
  must stay equal to `colorSurface`, because edge-to-edge pads the bars with it (`MaterialThemeTest`).
- **`Colors.Theme`**: `accent`/`onAccent` for icons, text and small fills; `container`/`onContainer`
  for bubbles, avatars and buttons. `theme` is the colour exactly as picked; it doesn't contrast with
  anything in particular, and is used for notifications and the Settings swatch.
- **Outside an activity** use `Colors.screenContext()` (the widget does). Drawables and layouts shown
  by the launcher can't use theme attributes, so `ripple.xml` stays fixed and `ripple_themed.xml` is
  for the app's screens.
- **Dialogs** get their look from `ThemeOverlay.Foxhole.Dialog`, so plain `AlertDialog.Builder`
  (androidx, not `android.app`) is right. `AppThemeDialog` copies AppCompat's dialog window settings
  for the QRF Reply popup.
- Unit tests need JDK 17 (Robolectric can't read newer class files) and, in `presentation`, run with a
  plain `Application` (`robolectric.properties`).

### Kotlin Flow, not RxJava (#34)

RxJava, RxBinding, AutoDispose and RxDogTag were removed in #34; `NoRxJavaTest` fails if any app
source imports them again. The conventions that replaced them:

- **Screens:** `QkViewModel` (activities) and `QkPresenter` (Conductor controllers) hold a `StateFlow`
  state; `newState {}` reducers are applied on the main thread, in call order. The bases post each
  render to the main thread (`launch(Dispatchers.Main)`), so a screen can bind in `onCreate` before
  every view `render` touches exists. Views implement `QkView`, whose `bindScope` is an activity's
  `lifecycleScope` or a controller's attach scope (attach to detach, `AttachScope`). Collect intents with
  `collectIn(view.bindScope)`; work that must outlive a detach (opening Contacts, saving a draft on
  pause) goes in `presenterScope`/`viewModelScope`.
- **View events:** `common/util/extensions/ViewFlows.kt` (`clicks`, `longClicks`, `textChanges`,
  `editorActions`, `drawerOpens`). `clicks()` sets the view's single click listener, as RxBinding did:
  two collectors on one view means the last one wins.
- **Subjects:** `events<T>()` (a `MutableSharedFlow` with an unlimited buffer) for one-off events;
  `MutableStateFlow` for a current value; a replay-1 `MutableSharedFlow` where equal values must still
  re-emit (selection lists, Compose's conversation stream, `QkActivity.menu`). `withLatestFrom` became a
  local variable or `state.value`.
- **Repositories** return `Flow`/`StateFlow` or plain blocking functions (call them with
  `withContext(Dispatchers.IO)`). Settings: `Preference.asFlow()`, `Preferences.keyChanges`.
- **Interactors:** `suspend fun perform`; `execute(params, onComplete, onTerminate)` runs it on IO and
  calls back on the main thread. `dispose()` cancels; screens call it from `onCleared()` where RxJava
  had `disposables += interactor`.
- **Receivers** that need background work use `goAsync()` plus `GlobalScope.launch(Dispatchers.IO)`,
  calling `finish()` in `finally`.

### Realm performance rule for anything batch-shaped

`MessageRepositoryImpl.getMessage(id)` opens a **fresh Realm instance
and calls `refresh()` on every single call**. That's fine one at a
time and catastrophic in a loop. The message-sorting backfill looked
up each pending message individually; over a full history it ground on
until WorkManager killed the worker, with no error — which is what
made "Sort existing messages" appear to do nothing across several
builds. Anything that touches a large set must do one query on one
Realm instance and write back in batched transactions, the way
`categorizeUnclassifiedMessages` / `tagOtpMessages` now do. Snapshot
with `.toList()` before writing: Realm queries are live, so writing the
field you filtered on drops rows out from under the iteration.

**Full sync speed (#195, measured on the S23+ 2026-12-04):** 75 s → 21 s for 19,370 messages. Each
picture message's sender is a provider query of its own (about 6 ms); the sync now does them 16 at a
time per batch (`fillMmsAddresses`), which is still most of the remaining time: 13.5 s for 8,411 MMS
(15.7 s at 8 at a time, one run each).
The emoji reparse reads each conversation's messages once instead of once per reaction (11 s → 1.3 s).
Both log a timing line at INFO (`Full sync: …`, `Reparsed emoji reactions …`), readable in a release
build's logcat.

Related: resolve per-address lookups **once per address, not once per
message** (`MessageCategorizer.bulkCategorizer()`). `categorize()`
issues a cross-process contacts query, and every message in a thread
shares one address.

### Framework class collisions — `com.google.android.mms.ContentType`

`android-smsmms/` vendors its own `com.google.android.mms.ContentType`,
and **some OEM Android builds ship an internal class with that exact
fully-qualified name in `framework.jar`**. Parent-first classloader
delegation resolves calls to the framework's incompatible copy, giving
`NoSuchMethodError` at runtime on those devices only. This crashed the
Conversation Details screen in 2.2.0 (fixed in 2.2.1). The String
constants are safe — Kotlin inlines compile-time constants — but any
**method** call on that class is not. All three call sites
(`MmsPartExtensions`, `PduPersister`, `SmilHelper`) now use inline
`startsWith()` checks instead. If anything else in the vendored library
ever needs a `ContentType` method, inline it rather than calling it.

Note this class of bug is invisible to R8: ProGuard rules only affect
classes shipped inside the APK and have no bearing on framework
classes.

### Other real bugs worth remembering

- **`ContactRepositoryImpl.isContact("")`** built
  `content://com.android.contacts/phone_lookup/` — a trailing slash
  with nothing after it — which the contacts provider rejects with
  `IllegalArgumentException` rather than returning no rows. MMS
  messages routinely carry a blank address. It now short-circuits on a
  blank address. Anything that appends a user-supplied value to a
  provider URI should assume it can be empty.
- **Bulk paths need per-item error isolation.** `ReceiveSmsWorker`
  always caught classification failures per message and fell back to
  `UNCLASSIFIED`; the backfill didn't, so one bad row abandoned the
  whole run and left every conversation in Personal. That asymmetry is
  why receiving kept working while backfilling didn't.
- **OTP retention never deleted anything** because the backfill only
  ever set `category`, never `isOtp` — so messages sorted before the
  OTP feature existed were invisible to retention forever regardless of
  the retention setting. `tagOtpMessages` closes that, and
  `ClassifyExistingMessagesWorker` now applies retention immediately
  after tagging rather than leaving it to the daily job (otherwise a
  re-sort appears to do nothing for up to a day).

### Play Console notes

- The app is distributed via `.aab`, so **Play App Signing is active**:
  Google re-signs with its own key. Sideloaded builds (signed with
  `my-release-key.keystore`) and Play-delivered builds therefore have
  different signatures and **cannot update over each other** — Play
  shows "didn't come from Google Play" and offers Uninstall rather than
  Update. Switching a device between the two requires uninstall +
  reinstall; back up first (raw SMS/MMS survive in the system provider,
  but the app's own Realm data — categories, starred, Trash, sender
  rules, settings — does not).
- **Play automatic protection requires `minSdk` 24.** The 2.3.1 bundle
  was rejected on upload at `minSdk` 23 (the value this fork inherited
  from QUIK). Raised to 24 in **all five modules**, which spell it two
  different ways — `minSdk` in `common`/`domain`/`data`,
  `minSdkVersion` in `presentation`/`android-smsmms` — so grepping for
  one spelling finds only half of them, and missing a module is what
  broke the first targetSdk 34 attempt. This drops Android 6.0;
  existing users below API 24 keep what they have and stop receiving
  updates. The alternative, if that ever matters more, is turning the
  protection enhancement off in Console rather than lowering minSdk
  back.
- versionCode collisions have now happened **twice** (2246, 2253) from
  uploads with no trace in this repo's history. The established fix is
  a versionCode-only bump keeping the same versionName, built with
  `publish_release: false` so it lands as a draft and doesn't disturb
  the existing public tag.
- The `.aab` embeds R8's mapping file automatically, so Play Console
  crash reports stay readable now that the app is genuinely obfuscated
  — nothing to upload manually.
- **Native debug symbols** (moot since 2.9.0: without Realm the app ships no native libraries, and
  the `ndk` block was removed): `ndk { debugSymbolLevel 'FULL' }` was added
  to `presentation/build.gradle` in 2.3.0, but **Play Console still
  showed the no-symbols warning afterwards**, so treat this as attempted
  rather than done. A successful build only proves Gradle accepted the
  config. Unverified leads if it's ever worth chasing: Realm may ship
  its `.so` files pre-stripped, and no `ndkVersion` is declared, which
  can make AGP skip symbol extraction entirely. Checking the `.aab` for
  a `BUNDLE-METADATA/com.android.tools.build.debugsymbols/` entry would
  settle it. Never blocking, only affects how readable native crashes
  are in vitals.
- **Inline Installs** (Play Console → Advanced settings) was
  investigated and deliberately skipped — it's for other apps/sites
  triggering an install of this one, which doesn't apply here.
- **App optimization** (Play-side APK post-processing, same settings
  page) is off; low risk to enable, just never got turned on.
- **Contacts Permission policy — declaration owed before any Play upload.**
  Google emailed about this on 2026-10-02. It enforces from **Jan 27,
  2027**, against apps that **target Android 17 / SDK 37+** and use
  `READ_CONTACTS` without a Play Console declaration. The fork targets 37
  since #39 (2026-11-30) but ships on GitHub only, so the declaration
  wasn't filed. **File it before uploading a 37 build to Play:** Play
  Console → Monitor and improve → Policy and programs → App content →
  Contacts Permission.

  **Declaring is the only viable option — migrating to the Android
  Contact Picker is not possible here**, and that is worth understanding
  before anyone suggests it as the "cleaner" route. The picker returns
  only contacts the user individually selects through a system UI. This
  app's central use of contacts is the reverse: a message arrives from a
  bare phone number and has to be resolved to a name and photo with no
  user interaction at all (`CursorToContactImpl`,
  `ContactRepositoryImpl`, the per-adapter `ContactCache`s). Recipient
  search when composing, conversation avatars, and the launcher
  shortcuts all need the whole address book too. There is no selective
  -access way to answer "who is this number?".

  The use case — a default SMS handler — is the canonical approved one,
  and Erik has already been through Play's *stricter* SMS/Call Log
  permissions declaration, which is the same shape of process. **Do not
  remove `READ_CONTACTS` from the manifest**; it would break name
  resolution across the entire app.

### Reflective Moshi + R8 — the emoji reaction outage (v2.3.1)

**Update (#32, after 2.6.2): Moshi no longer uses reflection.** The changelog and backup types are
`@JsonClass(generateAdapter = true)`, with adapters generated by `moshi-kotlin-codegen` through **KSP**
in `data` (Moshi's kapt path can't read Kotlin 2.2 metadata). `AppModule` no longer registers
`KotlinJsonAdapterFactory`, and `moshi-kotlin`/`kotlin-reflect` are gone from the app. Why: after the
Kotlin 2 upgrade, the R8-shrunk build quietly stopped using the reflective adapter for these types;
Moshi 1.8 fell back to its field adapter without a word, and Moshi 1.15 refused ("Couldn't read
backup file"). The unit tests now build Moshi exactly as `AppModule` does, so any type that still
needs reflection fails in `./gradlew test`. The keep rules below stay as a second line of defence.
Any **new** Kotlin type parsed with Moshi must be `@JsonClass(generateAdapter = true)`.


Removing the blanket keeps to satisfy Play's obfuscation threshold broke
three unrelated features at once, and all three failed **silently**. Any
type Moshi deserialises here goes through `KotlinJsonAdapterFactory`
(registered in `AppModule.provideMoshi`), which resolves properties
reflectively at runtime — so R8 decides what the JSON keys are. There is
no codegen: every one of these is `@JsonClass(generateAdapter = false)`
or unannotated, so the Moshi rules already in `proguard-rules.pro` (which
only keep generated `**JsonAdapter` classes) covered none of them.

- `EmojiPatternStrings` — every field nullable, every use null-safe, so
  an unresolved name yields an all-null object that registers **zero**
  patterns while logging exactly like a successful load. iPhone tapbacks
  arrived as plain "Liked …" text.
- `ChangelogManagerImpl.Changeset` — `versionName`/`versionCode` are
  non-null with no defaults, so it throws instead, and the what's-new
  dialog comes up empty.
- `BackupRepositoryImpl.Backup*` — no `@Json` names at all, so keys are
  the property names verbatim. Backups were written with renamed keys
  that aren't stable between builds, i.e. **unrestorable by any other
  version**. No visible symptom, because write and read inside one build
  agree with each other. Backups made by 2.2.0–2.3.0 are not restorable.

**Keeping the members was necessary but not sufficient**, and the reason
is worth remembering: `KotlinJsonAdapterFactory` only engages for a class
still carrying its `kotlin.Metadata` annotation. Without it Moshi quietly
falls back to its field-based adapter, which cannot see these `@Json`
names at all — Kotlin puts an annotation on a constructor `val` onto the
*parameter*, not the field. So the names are never consulted and the
object comes back null-filled no matter what the fields are called.
Hence `-keep class kotlin.Metadata { *; }`, which the changelog and
backup types still depend on.

`EmojiPatternStrings` no longer relies on any of that: the asset JSON is
read as a `Map<String, String>` and the patterns are pulled out by their
literal names (`parseEmojiPatternsJson`). String literals can't be
renamed. **Prefer this shape for anything parsed from a bundled asset** —
it removes the failure mode rather than warding it off with a keep rule.

Process notes, because this cost four build/sideload rounds:

- **A "loaded successfully" log proved nothing.** Twelve locales
  reporting as loaded was read as ruling obfuscation out; it only meant
  the files were *read*. Log a count of what actually landed, not that a
  step ran — `parseEmojiReaction` now prints the live pattern totals, and
  one integer (`reaction patterns=1`) ended days of speculation
  instantly.
- The reaction code was never at fault. It is untouched upstream code
  and worked exactly as written, with an empty pattern list handed to it.
- The one-shot reparse is driven by `EMOJI_REPARSE_VERSION` in
  `MainViewModel` + `Preferences.emojiReparseVersion`. Bump the constant
  to re-run it (the original `EmojiSyncNeeded` trigger is a migration row
  and fires once per install, permanently consumed). A preference rather
  than a schema bump, so rolling back to an earlier build stays possible.
  Fixing recognition does nothing for reactions already in threads
  without it. Verified: 30,099 messages scanned, 424 reactions parsed,
  422 matched to a target, 7.7s. The 2 misses are reactions whose
  original message is no longer in the thread — `findTargetMessage` only
  searches messages still present, so that's the floor, not a defect.

### Starring and pinning (v2.4.0)

Two asks that both turned out to be mostly built already — check before
rebuilding either.

**Pinning was already complete.** `Conversation.pinned` (indexed), the
`MarkPinned`/`MarkUnpinned` interactors, `markPinned`/`markUnpinned` on
the repo, and pinned-first sorting in `getConversationsBase` (the sort
array literally leads with `"pinned"`) are all upstream QKSMS and all
work. It was reachable by long-pressing a conversation and using the
toolbar pin icon; v2.4.0 only added a **Pin to top** row to the Details
screen so it's findable, and kept the long-press route.

**Starring was already per-message too** — `setStarred()` has always
written `isStarred` on exactly one message. What made it *look*
thread-wide was everything downstream: the Starred tab resolved each
starred message's `threadId` and listed the whole conversation, and
`MessagesAdapter` rendered no star at all, so a starred message was
visually identical to its neighbours. Worth remembering as a pattern:
the complaint was about presentation, and the data layer was innocent.

The fix makes **Starred the one inbox tab that isn't a conversation
list**, which is the thing to know before touching that area:

- `ConversationsPagerAdapter.TabPage` is a **sealed class**
  (`Conversations` / `Starred`), not the old data class that hardcoded
  `ConversationsAdapter`.
- `MainActivity` merges selection and swipe intents over
  `conversationTabPages` (the three category pages) only — the starred
  page has no selection mode, so `toggleSelectAll` no-ops on it rather
  than falling through to a conversation adapter.
- `MainState.starredMessages` is carried **separately from `tabData`**,
  since the types differ. It therefore needs merging into the live
  badge stream by hand; leaving it out means the Starred badge silently
  stops updating.
- `getStarredConversations`/`getUnreadStarredCount` moved off
  `ConversationRepository` onto `MessageRepository` as
  `getStarredMessages`/`getUnreadStarredCount` — neither was ever about
  conversations.
- **The Starred badge counts every starred message** (`getStarredCount`, #77) and shows even at 0;
  the other tabs count unread conversations and hide 0 (`Tab.badgeText`). The unread-only count was
  nearly always 0 because people star messages they've already read.

### Sending reactions (#162, verified on the S23+ 2026-11-30)

Long-press a message, its text or an attachment → a row of ❤️ 👍 👎 😂 ‼️ ❓ ＋ over it, lined up with
the bubble's side; on an attachment the row also has ⤓ Save, which opens the part's Save menu.
**Double-tap the text to select text** (long-press used to do that until 2.11.0). Android doesn't do
this by itself for selectable text: `MessagesAdapter` watches for the double-tap and asks the text
for a long-press, which its long-press listener then leaves to Android's word selection. Since #213 the
row also has a **Select text** button (messages with text only; icon: a T with a short cursor, long-press for a
"Select text" tooltip — the word "Select" didn't fit the row and would be cut off in longer languages), which selects the whole text with
Android's handles and Copy toolbar (`MessagesAdapter.selectText`, through the accessibility
`ACTION_SET_SELECTION`: a long-press from code enters drag mode and shows nothing until a finger lifts).
On the emulator, `uiautomator dump` while the row or a selection is showing made the app stop
responding; screenshots don't. Tapping an emoji sends the iPhone text form (`ReactionText`: `Loved “…”`,
`Reacted 🎉 to “…”`, `Loved an image`; quotes over 100 characters cut to 99 + `…`) through
`SendReaction`, with no signature and no send delay. Design and plan: `docs/superpowers/`.

**＋ opens an emoji sheet (#218):** a search box over `androidx.emoji2:emoji2-emojipicker` (keep its
version equal to `emoji2-bundled`'s). Typing searches English names and keywords (`EmojiSearch`, data
module): every word typed must match; the exact name first, then a whole word of the name, the start of
one, then keywords, shorter names first; a pasted emoji is its own result. The sheet can't be dragged
(`isDraggable = false`): it took the picker grid's vertical drags, so the grid couldn't scroll. The data is
`data/src/main/assets/emoji/search-en.json`, made by `scripts/emoji/build_search_data.py` from Unicode's
Emoji 15.0 list and CLDR 43 (what `emoji2-bundled` 1.4.0 draws); rerun it with newer versions when
emoji2 is upgraded. Other languages: add `search-<lang>.json` and pick it by locale (English only for
now). Recents: `Preferences.recentReactions` (`RecentReactions`, 16, newest first), fed through the
picker's `RecentEmojiProvider`. The grid shrinks to the space above the keyboard (landscape).
Checked on the S23+ with 2.15.0 (2026-12-24). The Select text icon with its tooltip, and About → What's new, were
checked there with 2.16.0.

**One-time tips (#223):** a card (`tip_card.xml`) teaches what's only reachable by long-press or swipe: in a
conversation, long-press a message (above the message box; not in a bubble, the new-message screen or while
selecting); in the inbox, the tabs and Move to, then on a later visit what the swipes do, worded from Settings →
Swipe actions (no swipe tip when both are off). `FeatureTips` (domain) picks the tip; closed tips are kept in
`Preferences.tipsSeen` (`fh_tipsSeen`), not the database, so syncs and restores don't bring them back. The permission
hint always comes first. "A later visit" means a new `MainViewModel` (the flag lives there because a wide screen
rebuilds the inbox after a cold start). Settings → **Show tips again** clears the list; the inbox redraws its tip in
`onResume`, because returning from Settings changes no state. `TipCard` shows the card on both screens (TalkBack
announces it by its pane title "Tip" and reads "Got it" as a button). The conversation card hides in landscape while
the keyboard is open, and in no-reply threads. The swipe tip takes the action names from the tip's own language: English
until the tip strings are translated, so it never mixes ("archivieren") or hits the 7-item translated lists that lack
Speak. Design and plan: `docs/superpowers/`. Checked on the S23+ with 2.17.0 (2026-12-27): the tabs tip, the swipe tip on the next
visit, the conversation tip and Show tips again.

- **Your reactions are stored with `senderAddress = EmojiReactionRepository.ME`** (`"foxhole:you"`),
  because a sent message only records its recipient; before this a reaction you typed by hand was
  credited to the other person and replaced their reaction. Not blank: incoming MMS often have a
  blank address. `EMOJI_REPARSE_VERSION` 5 re-credits old ones.
- **The sent reaction keeps the message you picked** (`saveSentReaction`); the sync's text lookup
  doesn't move it. A full reparse (every full sync and restore) can: to the newest of several
  messages with the same text, or the latest picture. Accepted, as for received reactions.
- **A failed reaction is shown** as an ordinary failed bubble (`markFailed` → `unhideFailedReaction`);
  a successful retry hides it again (`markSent` → `rehideSentReaction`).
- **No row** for reactions, sending/failed messages, undownloaded MMS, Trash, or groups with "send as
  group" off (`ReactionEligibility`). The reaction inherits the conversation's category, so reacting
  doesn't move a thread to Personal.
- **Suggested replies** (#169): the notification reply action allows generated replies, so Android and
  a paired watch can offer them (`NotificationRepliesTest`). Checked on the S23+ 2026-12-01 with
  "Suggest actions and replies" on: a question text showed three reply chips.
- Checked on the S23+ in a one-to-one thread: text and picture reactions sent, chips shown, "You" in
  the reactions list, Save menu from ⤓, row closes on a second selection.
- **On iPhones (checked 2026-11-30 with 2.11.0):** 👍, 👎 and ❤️ on text messages arrived as real
  tapbacks. A ❤️ on a picture arrived as the text "Loved an image": SMS can't say which picture,
  so the iPhone has nothing to attach it to. iPhones send the same text themselves, and no SMS
  wording is known that does better, so this is a limit, not a bug.
- **Also checked 2026-12-01 with 2.11.0:** a reaction showed as an emoji reaction for a Google
  Messages user, reactions worked in a group thread, and an emoji picked with ＋ (the
  `Reacted … to …` form) worked too.

### Conversation bubbles (#165, verified on the S23+ 2026-12-03)

Settings → Notifications → **Bubbles** (off by default, `fh_bubbles`, last row of the top section,
app-wide screen only, Android 11+). With it on, message notifications carry `BubbleMetadata`
(`Bubbles.metadata`), so Android can show a thread as a floating bubble. Design and plan:
`docs/superpowers/`.

- **Android's own setting decides whether anything bubbles.** Every app starts at "None", and
  Android then drops its bubble requests without a word. One UI doesn't list the setting on the
  app's notification page (it's under "Message settings"), so turning Bubbles on opens Android's
  bubble screen when it's "None" (`Bubbles.blockedByAndroid`, #180). "All": every new text arrives
  as a bubble. "Selected": the notification gets a bubble button (bottom right on One UI); tapping
  it makes that thread bubble from then on.
- **`BubbleActivity` is a separate manifest entry** subclassing `ComposeActivity`, because Android
  wants a bubble's activity resizeable, embeddable and `documentLaunchMode="always"`; on
  `ComposeActivity` that would open every notification, shortcut and share in a new window
  (`BubbleActivityTest`).
- **Reading in the bubble must not cancel its notification** (Android removes the bubble):
  with nothing unread, `update()` calls `Bubbles.clearThread`, which keeps a notification shown as
  a bubble and re-posts it silently with the notification hidden (`quietBubble`; tested with
  Robolectric's notification manager in `BubblesTest`). Reading the thread in the main window, or
  Mark read in the shade with the app in the background, clears the shade and keeps the bubble.
  Deleting the thread cancels its notification outright, which removes the bubble
  (`DeleteConversations`, found in QA of PR #185). A bubble opened on a thread that's gone anyway
  (`hasError`) cancels its own notification and finishes (`BubbleActivity.threadGone`, #187);
  folding would fold it again on every open.
- **Back folds the bubble** (`BubbleActivity.close()`): `moveTaskToBack` on Android 13+, but stock
  Android 11 and 12 ignore that for a bubble's task and fold it only when Back reaches the system
  at the task's root, so there the bubble passes Back on (`QkActivity.passBackToSystem`). Back calls
  `ComposeView.close()` directly: it used to set `hasError`, which stayed in the view model and
  left a folded bubble blank after Android rebuilt the screen (a Font size change, #182).
- **Picking a photo can restart the app** straight into the bubble (Android frees memory while the
  picker is open). That drew messages before emoji data loaded and crashed in `isEmojiOnly`;
  it now treats "not loaded" as "not emoji-only" (#181), and the thread redraws once loading
  finishes so emoji-only messages get their large size (`redrawWhenEmojiLoads`, #187).
- **Android 11 can't tell "Selected" from "None"** (only `areBubblesAllowed()` exists), so there
  someone who chose Selected is sent to Android's bubble screen each time they turn Bubbles on.
  Accepted; Android 12+ is exact.
- **Android controls** the bubble's position, its unread dot (no count), and the preview text next
  to it (follows the phone's font size). No app API for any of them (#183).
- **Show as bubble** (#184): the bubble icon left of Call in a thread's top bar (Android 11+, Bubbles
  on, not inside a bubble) posts the thread's notification hidden and auto-expanded
  (`NotificationManager.showBubble`), then closes the thread. Android drops it without a word when
  its setting is "Selected" and the conversation isn't, so `Bubbles.postAndConfirm` waits up to a
  second for `FLAG_BUBBLE`, removes the hidden notification otherwise, and the app opens Android's
  bubble screen. Checked on the Android 16 emulator (`fox_api36`) with All, Selected and None.
- Checked on the S23+ (One UI, Android 17): bubble from a new text, opens on the right thread,
  stays while reading, reply and picture sent from it, Back folds and reopens, dot on a new text,
  reading in the main window clears the shade but keeps the bubble, Font size change after Back
  keeps the messages, "Selected" bubble button, setting off gives a plain notification, Mark read
  from the shade with the bubble folded, deleting the thread removes the bubble. With 2.12.0: the
  Up arrow folds the bubble like Back, a link opens the browser full screen and folds the bubble,
  Details opens full screen. Turning the setting off leaves an open bubble until the next text in
  that thread, which arrives as a normal notification instead (accepted as the intended
  behaviour).
- **Android 11 and 12 checked on emulators** (2026-12-03, stock Google APIs images
  `fox_api30`/`fox_api31` in `~/.android/avd`): the toggle opens Android's bubble screen, a text
  sent with `adb emu sms send <number> "<text>"` arrives as a bubble that opens on the thread, and
  Back and Up fold it and reopen on the same thread. Real phones can't fake an incoming text, so an
  emulator is the way to test bubbles without a SIM. Not checked: stock Android 13–16.

### TalkBack (#171, checked on the Android 16 emulator 2026-12-05)

- **Every image needs a label or `importantForAccessibility="no"`.** Lint's `ContentDescription` is an
  error since #171 (the 61 old findings were fixed, not baselined). Lint can't see custom views like
  `QkImageView`, so check those by hand.
- **Messages** read "Alex, 12:43 PM: text" or "You, 1:12 PM, not sent: text" (`AccessibilityText.message`,
  set on the text's node by `MessagesAdapter`, so links stay reachable). Time and avatar are hidden; a
  message with no text is read from its row.
- **Inbox rows** say unread count, pinned and scheduled (`AccessibilityText.conversationState`) and offer
  the swipe actions from Settings in TalkBack's actions menu (`ConversationItemTouchCallback.offerSwipesToAccessibility`),
  read from the settings each time TalkBack asks, one action id per swipe action.
- **Settings rows with a switch** are one stop that reads as a switch with its state (`PreferenceView`).
- **Checking it:** `uiautomator dump --compressed` shows what TalkBack can reach. TalkBack itself can't be
  driven from adb (injected taps bypass it), but on a rooted emulator image setting `pref_log_level` to 2 in
  TalkBack's preferences logs every announcement as `ttsOutput=`.

### Share location (#172, checked on the Android 16 emulator 2026-12-05)

Attach menu → **Location** puts a maps link (`https://maps.google.com/?q=lat,lng`, `LocationShare.mapsLink`,
always decimal points) into the message box; nothing is sent until Send. No street address and no map in
the app (no `INTERNET` permission).

- **Permission is asked only when Location is tapped** (`ACCESS_FINE`/`COARSE_LOCATION`); one fix, no
  background location. The `uses-feature` location entries are `required="false"` so Play doesn't hide the
  app from phones without GPS.
- **Android's own location service, not Play services** (`LocationShare.current`), so the F-Droid build
  works the same. Source order: fused, network, GPS (GPS only with precise location). A fix Android already
  has is used if under 2 minutes old; otherwise it waits up to 30 seconds.
- **Android 12+ asks for high accuracy when precise location is allowed.** The default "balanced" request
  never turns GPS on, so with no Wi-Fi/network location (and on an emulator) no fix ever came.
- **Emulator:** `adb emu geo fix <lng> <lat>` while the request is waiting (repeat it a few times).
- **Before any Play upload:** location permissions change the Data Safety answers (location is shared only
  with the chosen recipient, by the user's action). Update the form first.

### Two-pane layout (#166, checked on the `fox_fold36` emulator 2026-12-05)

On wide windows (tablets, unfolded foldables, landscape) the inbox sits on the left (40%) and the open
conversation on the right, using Jetpack WindowManager Activity Embedding. Phone-width windows are
unchanged. Design and plan: `docs/superpowers/`.

- **The rules live in `TwoPane`** (`feature/twopane/`): a pair rule (inbox + conversation), a placeholder
  rule (`SplitPlaceholderActivity`, "Pick a conversation", shown on the right while nothing is open) and
  an always-expand rule for every other activity in the manifest (Settings, Details, Trash, Scheduled,
  photo viewer, ...), so a new activity fills the window without being listed. The inbox, conversation,
  placeholder, `BubbleActivity` and the QRF Reply popup are in no expand rule: Bubble and QRF open in
  their own windows (a bubble, an overlay), which the library doesn't split. Split and width limits are
  the library defaults.
- **The manifest property `PROPERTY_ACTIVITY_EMBEDDING_SPLITS_ENABLED` is required.** Without it the
  library refuses every rule (`ERROR_SPLIT_PROPERTY_NOT_DECLARED`) and nothing splits, with no error
  shown. `TwoPaneRulesTest` checks the manifest.
- **Open conversations from the inbox's own activity.** A split replaces the right pane only for
  launches from the primary (inbox) activity. `Navigator.showConversation`/`showCompose` start the
  activity from `ShownInbox.current` (the resumed `MainActivity`) when there is one. Starting from the
  application context or from the conversation itself stacks a second conversation instead.
- **Back goes to the top-resumed activity**, which in a split is the conversation or the placeholder,
  regardless of which side was touched last. From the conversation the order is: its own message selection or
  search bar, then the inbox's open drawer or selection (`MainActivity.consumeBackForSplit`), then the
  conversation closes and the inbox stays as it was (a search or Archived page stays showing). From the
  placeholder (nothing open) Back also leaves the inbox's Search and Archived pages, as it does on a phone. Checked on `fox_fold36`: Back
  with a conversation open closes the conversation whether the left or the right side was touched last.
- **A deleted conversation closes its pane** (`ThreadEmptiedTracker`, `ComposeViewModel.threadEmptiedEvents`).
  Deleting trashes the messages and keeps the row, so the thread never arrives as null; the tracker reads
  `lastMessageId`, which both delete paths set to null. (The loaded last message is briefly null while a
  delayed send is cancelled, so it is not used.) The pane skips its draft save before closing, or the typed
  draft would write the conversation back into the inbox. It acts only on the moment the thread empties,
  so an emptied thread at phone width doesn't close itself later on unfold.
  **At every width since #210**, not only beside the inbox: deleting a conversation from its Details screen
  closes Details and the conversation, back to the inbox (it used to leave Details open, then an empty
  thread), and so does deleting a thread's last remaining message. The conversation closes through
  `threadGone()`, so inside a bubble its notification (and the bubble) goes too. Details uses the same tracker.
- **Fold, unfold and rotation keep the draft**: the conversation fills the screen when folded and the
  split returns when unfolded.
- **The inbox is recreated about a second after a cold start on a wide screen**, as it moves into the
  split, so `MainViewModel.bindView` runs twice with the same view model. Anything that should happen
  once per launch must be guarded in the view model, not by a saved setting that's written later.
  "What's new" showed twice until #212 (the second box empty, as the first had already marked it seen);
  it now loads once (`changelogChecked`) and stays pending until its box is closed, so a recreated
  inbox shows it again. Settings → About → **What's new** reopens the box for the current version
  any time (`ChangelogManager.getLatestChangelog`); the Changelog row below it links to the releases page. Folding doesn't recreate the inbox; a system font size change does.
- **Accepted behaviour:**
  - A notification tap opens the conversation full width over the inbox, because the notification's
    `TaskStackBuilder` rebuilds the task (Main + Compose). Back then shows the split. Left as is.
    Tested, not adopted: starting `MainActivity` with `screen=compose` and a `threadId` splits when the
    app is already open, but on a cold start the conversation still opens full width. Probable cause, not
    proven: `ShownInbox.current` is still null when `Navigator` runs, so it launches from the application
    context.
  - The recipient picker (New message, widget "+") fills the window, then returns to the split. The
    widget's "+" stacks the new message on the right pane beside the open conversation.
  - Forward from the open conversation replaces it in the split (reported in review, not tried on the emulator).
  - Scroll position is not kept across fold and unfold: a thread scrolled to the top came back at the newest
    message (checked on `fox_fold36`). The draft is kept.
  - The QRF Reply popup is an overlay over the split. Its "Open conversation" item opens the conversation on
    the right pane (checked on `fox_fold36`). The popup's own expand button only expands the popup.
  - A conversation shortcut or widget row opens on the right pane. With a conversation already open, the
    shortcut stacks a second one over it (the first stays underneath).
  - The "Starred" tab label is cut off until the tab strip is scrolled; the strip scrolls, so nothing is lost.
- **Checked on `fox_fold36` (unfolded):** placeholder, open, replace, Back; + button; Settings, Details, Trash and
  Scheduled full window; search and Starred taps; fold and unfold with a draft, and rotation with
  a draft; Show as bubble from the right pane (bubble works, right pane returns to the placeholder).
  Phone width on `fox_api36`: open a conversation, Back, Settings, same as before. Not checked: the photo viewer (no picture message
  on the emulator).
- **Testing:** `fox_fold36`, `adb emu fold` / `adb emu unfold` (or the emulator toolbar). The fold emulator has
  two displays: use `screencap -d <display id>`, and the unfolded one is `4619827259835644672`.
  `dumpsys activity containers` shows the split bounds.

### Startup profile (#170, measured on the S23+ 2026-12-04)

A baseline profile tells Android which code to compile ahead of time. It is
`presentation/src/main/generated/baselineProfiles/baseline-prof.txt`, recorded by the `:baselineprofile`
module (benchmark 1.5.0 plugin) and committed; `androidx.profileinstaller` hands it to Android on
sideloaded installs. R8 rewrites its names for the shrunk build. Cold start to the inbox on the S23+:
median 415 ms without it, 354 ms with it (10 runs each). An emulator on the Mac showed no clear
difference: its processor is too fast for this to show.

- **Re-record it** after big changes to startup, the inbox or the thread screen: `BaselineProfileGenerator`
  (cold start, scroll the inbox, open and scroll a conversation). Measure with `StartupBenchmark`.
- **The benchmark builds are `com.foxhole.messages.benchmark`**, signed with the debug key, so they
  install next to the real app (`androidComponents` block in `presentation/build.gradle`).
- **The inbox needs the default SMS role**: without it the app asks for the role on every open and never
  syncs. The tests take the role only on an emulator. On a phone, make the benchmark app the default
  by hand for the run and give it back afterwards (`cmd role add-role-holder android.app.role.SMS …`).
- **On an emulator, texts must come from contacts**, or they sort into Promotions and the Personal tab
  the app opens on stays empty.
- **With a phone also plugged in**, Gradle's connected tasks (`generateReleaseBaselineProfile`,
  `connectedBenchmarkReleaseAndroidTest`) install on every device. Set `ANDROID_SERIAL`, or install the
  APKs with `adb -s` and run `am instrument` (how it was done here).
- Benchmark 1.5 writes only a startup profile (`…-startup-prof.txt`) when `includeInStartupProfile` is
  on; it was copied to `baseline-prof.txt`. The startup profile itself (DEX layout) needs
  `dexLayoutOptimization`, not turned on.

### Reactions to pictures (verified 2026-11-21)

Reported as "RCS emojis broke again", but it was never a regression:
reactions to **pictures have never worked**. The log proved it in one
line — `No reaction pattern matched (body length=14 ...)`, and 14 is
exactly `Loved an image`. That length also rules out Google Messages
formatting, which embeds invisible zero-width markers and could never be
that short, so it really is plain unquoted text.

Every pattern in all twelve locale files expects the message being
reacted to **in curly quotes**. React to a picture and there's nothing to
quote, so iOS sends `Loved an image` and the whole set misses.

The fix (commit `5f4dead0`) — **first shipped in v2.4.1, not v2.4.0**.
An earlier version of this note said "on master since v2.4.0", which was
wrong: the commit landed *after* the v2.4.0 tag, so no user had it until
2.4.1, and it went out unverified (see Status below). The 2.4.1 release
notes deliberately do not mention it, since they'd be claiming a fix
that was never confirmed:
- `en.json` patterns accept either the quoted message **or** a closed set
  of attachment phrases. Since 2026-11-18 that set is exactly Apple's, from
  `IMSharedUtilities.loctable` (iOS 17–27, via applelocalization.com):
  `an image`, `a movie`, `an audio message`, `an attachment`, `a contact`,
  `a location`, `an event`. The original guesses `a video` and `a sticker`
  were removed — Apple never sends them, and a person typing "Liked a video"
  would have had their message hidden. The quoted group then comes back
  empty, which sets `ParsedEmojiReaction.targetsAttachment`.
- **A closed set, not a catch-all, on purpose.** A match sets
  `isEmojiReaction`, which *hides* the message — so a false positive
  silently disappears someone's real text. `Loved that movie!` and
  `I loved an image of that` are verified not to match. Don't loosen
  these into `Loved (.+)` without understanding that.
- `findAttachmentTarget` replaces text matching for these: the most
  recent attachment in the thread at or before the reaction's own date.
  iOS names the *kind* of attachment but never *which one*, so this is
  the only available signal, and it can pick the wrong picture when
  several arrive close together.
- `findTargetMessage` now takes `(reactionMessage, reaction, realm)`
  rather than `(threadId, text, realm)`, since it needs the date and the
  flag. Three call sites: receive, sync, reparse.

**Update 2026-11-21: verified.** Justin confirmed on 2.9.x that a reaction to a picture shows as an
emoji on the picture in the thread. Notifications still showed the text ("Loved an image") until
they too led with the emoji (`Message.summaryWithReaction`, shared with the inbox preview).

**Earlier status: not device-verified.** Erik sideloaded and the `Loved an
image` message was still showing as text, but no log was captured, and
he chose to keep the change and stop rather than chase it — reactions on
text messages are the common case and those work. So treat this as
plausible-but-unproven. The most likely explanation is that the real
phrasing isn't in the closed set — though `Loved an image` is confirmed as
Apple's exact English text, so for that message the lookup step is the more
likely culprit. One log line
would settle it — `No reaction pattern matched` means the phrasing is
wrong, `No attachment found in thread to attach reaction to` means
parsing worked and only the lookup missed.

### Saving voice messages (v2.4.1)

There was no reachable way to save a voice message. Attachments are saved
from the part **long-press context menu** (`R.menu.mms_part_menu`), which
does have a Save item — but the audio player fills its whole 280x140dp
card with a seek bar, a play button and a focusable title, and those
swallow the long press, so the menu never opens on an audio part. Images
have no such problem, which is why Save and Save all worked there and the
gap went unnoticed.

- The player has its own save button (`AudioBinder`), routed through
  `PartBinder.saveClicks` → `PartsAdapter` → `MessagesAdapter.partSaveClicks`
  → `ComposeView.messagePartSaveIntent` → `ComposeViewModel`, into the same
  `SaveImage` interactor the menu uses. `saveClicks` lives on `PartBinder`
  rather than `AudioBinder` so another part type with the same problem can
  reuse it.
- Audio is written to **Downloads/FoxholeMessages**, not the gallery —
  `savePart` falls through to `MediaStore.Downloads` for anything that
  isn't an image or video. The toasts say so: `audio_toast_saved` for audio,
  `gallery_toast_saved` otherwise. The context-menu Save item is retitled
  per part in `ComposeActivity.onCreateContextMenu`, because one static
  menu resource serves every attachment type.
- **Wording is "Save audio file", and that was a deliberate choice.** MMS
  carries nothing that distinguishes a voice recording from any other audio
  clip, so every audio attachment gets the same label. "Save voice message"
  was tried and reverted for exactly that reason.

Two silent failures found on the way, both fixed and both older than this
feature:
- `savePart()` returned null when `MimeTypeMap` had no extension for the
  mime type — which is exactly the voice-message case (`audio/amr` and
  friends). It now falls back to the mime subtype, then `bin`.
- `SaveImage` ignored `savePart`'s return value, so **every caller showed
  its "Saved" toast for a file that was never written**, photos included. It
  now throws on null, which skips the toast and logs via `Interactor`.

Device-verified: a received `audio/amr` part saved to
`content://media/external/downloads`. The `audio_toast_saved` wording was
confirmed building but shipped without a separate on-device check.

### App-only message fields must survive sync

`Message.deletedAt`, `isStarred`, `category` and `isOtp` exist only in this
app's Realm copy; the system SMS/MMS provider has no such columns. Both sync
paths rebuild `Message` rows from the provider, so until this was fixed:

- **Full sync** (`syncMessages`: Settings → Sync, switching the default SMS
  app away and back, every backup restore) deleted every row and rebuilt it,
  so Trash emptied back into threads, every star vanished, every conversation
  fell back to Personal, and "Move to" choices (`Conversation.categoryOverride`,
  not in the preserved conversation fields) were lost.
- **Single-message sync** (`syncMessage`, run whenever another app or a car
  touches a message in the provider) replaced the row via `insertOrUpdate`,
  doing the same to that one message and also dropping its emoji reactions.

Both now go through `AppOnlyMessageFields` in `SyncRepositoryImpl.kt`, keyed by
provider identity (`type:contentId`; Realm ids are reassigned on full sync).
**Any new app-only `Message` field must be added there**, or every sync will
silently wipe it. In `syncMessage` the fields are applied *before* the first
write, because `saveEmojiReaction` writes the same object again. The full
sync's `lastMessage` also skips trashed messages, or a conversation deleted to
Trash reappears with a trashed snippet.

Device-verified on a Note 10: a star, a Trash item, tab counts and a "Move to"
choice all survived Settings → Sync messages.

Fixed in the same pass:
- **Duplicate removal** matched far too loosely (outgoing SMS have
  `dateSent` 0; MMS have an empty body) and hard-deleted. The hash now also
  covers type, thread and subject, falls back to `date` when `dateSent` is 0,
  and for MMS requires the same receive time and parts; matches go to Trash.
  Auto-dedupe used to run inside the sync's write transaction, where its own
  transaction threw, so it had never run at all; it now runs after the sync
  commits. Device run found 8 duplicates, all confirmed as identical-sent-time
  pairs in the provider (carrier double-delivery).
- **OTP retention** deleted anything tagged by the loose keyword match
  ("code"/"pin" + any 4-8 digit number), including sent, starred, locked and
  contacts' messages, permanently. Deletion is now limited to incoming, not
  starred, not locked, non-contact messages, enforced at deletion so it also
  covers messages tagged under the old rules. Device-verified (with Justin's
  OK to delete real codes on the test phone): of 11 old SMS the keyword rule
  matched, the old behaviour would have deleted all 11; the new one deleted
  only the single unstarred incoming non-contact code, keeping 8 from
  contacts, 1 outgoing and 1 starred (6 MMS codes were also deleted; they
  weren't snapshotted beforehand, so they can't be itemised). Picking a
  retention period both runs the deletion and schedules the daily job, which
  Android may start at the same moment; deletion re-queries by id inside its
  transaction so the second run doesn't throw on rows the first removed
  (verified: two concurrent runs, no error).

### Fix batch (2026-11-18) — things to know before changing these areas

- **okio is pinned to 3.4.0** (root `build.gradle`, `strictly` in `data`/`presentation`). OkHttp
  4.12.0 asks for 3.6.0, but okio 3.5+ is built with Kotlin 1.9, which this project's Kotlin 1.7.21
  can't read. Revisit when Kotlin is upgraded. `jcenter()` and the Sonatype snapshots repo are gone;
  JitPack is limited to `com.github.*`. All four JitPack libraries had to stay (no compatible Maven
  Central build; flexbox 3.0.0 changes default alignment).
- **Backups stream** one message at a time (`BackupJson`). Device-verified on a Note 10: a 766 MB
  backup of 13,178 messages (3,928 MMS) completed without running out of memory, and a restore from
  a one-message file worked. Restore skips messages already on the phone (`RestoreDuplicates`:
  type, folder, address, time, and text for SMS), so restoring onto the same phone no longer doubles
  everything.
- **QRF Reply popup** needs "Display over other apps" (`SYSTEM_ALERT_WINDOW`) on Android 10+, or
  Android silently blocks it ("Abort background activity starts"). Turning QRF Reply on opens that
  setting; without it only the notification shows (`OverlayPermission`).
- **Delivery reports** carry their outcome in the PDU, not the result code (always OK). The delivery
  PendingIntent must stay mutable or the PDU is dropped (`DeliveryReportStatus`). Not device-verified.
- **MMS download results** go straight to the manifest `MmsReceivedReceiver`, not a runtime receiver
  (Android 14+ holds those back for cached apps). Not device-verified.
- **Compose screen attachments**: only share intents were read, so Forward dropped pictures.
  `InternalIntent` marks this app's own compose intents with a per-process random value; those skip
  the outside-share safety check (`isSafeToAttachFromOtherApp`), everything else still gets it. Use
  `InternalIntent.mark()` for any new in-app path that passes attachments to `ComposeActivity`.
  **Android doesn't check the sending app when the receiver can already read a shared link**, and
  this app holds READ_SMS (and the photo/video permissions on 13+), so the check also refuses the
  SMS/MMS providers and a `0@` user prefix (security review, 2026-11-22). Gallery photos on 13+
  remain attachable by any app; refusing MediaStore would break sharing from gallery apps, and
  the user still sees the picture and must press Send. Compose's `mode`/`scheduleDateTime` extras
  are honoured only on internal intents; `threadId` isn't, because notifications and shortcuts
  made before a process restart carry an old token.
- **Attach pickers (#214):** "Attach a photo" uses Android's photo picker (`PickMultipleVisualMedia`,
  images only, as before; GIFs included), which asks no "which app?" question. Camera, contact and
  "Attach any file" launch their intents without `createChooser`, so Android can remember the app;
  a chooser never offers Always / Just once. Picker links are read when the message is sent (the
  parts are copied then), so no persistable grant is taken.
- **Sharing a picture back into the app (#215):** Share hands out this app's own `.mmspart` link, which
  comes back as an outside share and was refused. `Navigator.shareFile` now records each link it shares
  (`SharedLinks`, in memory, 10 minutes), and Compose accepts exactly those (`mayAttachFromShare`); any
  other link to this app's providers is still refused. A refused attachment shows "Couldn't attach N
  item(s). Use Forward instead." instead of disappearing (Android shows at most two toast lines).
- **Failed MMS downloads retry** after 1, 10 and 60 minutes once online (`MmsDownloadRetryWorker`).
  Not device-verified: needs a real failed picture download.
- **Scheduled messages**: overdue ones are sent once (no alarm), and exact alarms fall back to
  inexact when "Alarms & reminders" is off. Not device-verified across a reboot.

### Dead code removal (2026-11-18)

About 28,000 lines removed (22,500 of them Kotlin/Java) after a whole-codebase review; each item was checked for callers
across all modules, XML and tests first. Link-preview code was deliberately kept.

- **`android-smsmms` is down to what the app reaches** (94 files gone). MMS download now has one
  path: `PushReceiver` → `transaction.DownloadManager` → `SmsManager.downloadMultimediaMessage`. The
  old built-in HTTP downloader (`TransactionService`, klinker `Transaction`, `MmsHttpClient`, APN
  tables) only ran when the `system_mms_sending` pref was false, and nothing ever wrote that pref.
  `MmsReceivedReceiver`/`MmsSentReceiver` are now constants-only holders (the app's own receivers
  handle the broadcasts); `DownloadRequest` keeps only the static `persist()` that `ReceiveMmsWorker`
  uses; `Utils` keeps four methods. The shadow `android.database.sqlite.SqliteWrapper` is gone, so
  nothing can bind to the framework's hidden class of that name any more. Device-verified on an S23+
  (2026-11-18): pictures sent to and received from another phone.
- Plus/billing/`upgraded`, `ReferralManager`, `MigratePreferences` (QKSMS 2.7.3 prefs can't exist
  under this app id), the third-party call-blocker hooks and `com.callcontrol:datashare`.
- Unused resources were found by searching for `R.<type>.<name>`, `@<type>/<name>` and view-binding
  class names, repeated until nothing new appeared. Translations were trimmed to match.

### Known gaps / open items

- **Repo links point to the jloutsch fork** (`ExternalNavigator.REPO`: About's Source code, Changelog,
  Contact and License, Rate, Invite; `ForkLinksTest`), where these builds are published. The Venmo
  donation link stays Erik's. Anything sent upstream to Erik's repo needs these pointed back.
- **Android Auto**: two texts appeared in the car but never in the app's
  own thread. Unreproduced, no log captured yet. If it recurs, the
  in-app file logger is the tool (long-press About in Settings).
- **Per-category notification prefs**: notifications and previews are
  now honoured (`NotificationManagerImpl.categoryOf`, mirroring how the
  inbox tabs resolve a conversation's category). **Vibration and
  ringtone are still not wired** — per-conversation and per-category
  both exist and there's no reliable way to tell an explicitly-set
  per-conversation value from its default, so the precedence needs a
  product decision rather than a guess.
- **Empty `Conversation` rows** aren't cleaned up after all their
  messages are purged from Trash. Harmless — already invisible via the
  `lastMessage`/`draft` filter.
- **Predictive back** is on (the `enableOnBackInvokedCallback="false"` opt-out was removed after 2.6.2).
  Every screen handles Back through `OnBackPressedCallback` (`QkActivity.onBack` / `routeBackTo` for
  Conductor screens); nothing overrides `onBackPressed`, and with predictive back on the system never
  calls it or sends `KEYCODE_BACK`. Don't call `onBackPressed()` directly: use
  `onBackPressedDispatcher.onBackPressed()`. Screens whose callback is always enabled (Main, Compose,
  Scheduled, Contacts and the Conductor screens) don't show the back-to-home preview animation; Back
  itself works. Showing it would mean enabling each callback only while it has something to close.
- **Kotlin is 2.2.21** (K2 compiler) since #28, via 1.9.25. The root `build.gradle` sets `jvmTarget`
  1.8 and `-Xannotation-default-target=param-property` for every module (annotations on constructor
  `val`s go on the parameter and the property, Kotlin's future default). kapt and the Realm plugin
  work unchanged. Checked on a release-style build (R8, 93% renamed) on the Note 10: app loads,
  reactions render, a backup's field names match `backup-format-v1.json`. The old-Kotlin pins (okio,
  unfurl, `androidx.core`) are #29.
- **AGP 9.5.0 / Gradle 9.8.2** since #36 (KSP 2.3.13, which is versioned on its own now). AGP 9 builds
  Kotlin itself: no module applies `kotlin-android` (applying it fails the build). Under AGP 9:
  - the APK name comes from `base.archivesName` (it was `archivesBaseName` in `defaultConfig`);
  - `proguard-android.txt` is refused, so release uses `proguard-android-optimize.txt` with
    `-dontoptimize` at the top of `proguard-rules.pro`, keeping R8 as before. Turning optimization on
    is a separate change that needs a release build checked on a phone;
  - `resValues` must be switched on for the debug build's app name;
  - `android.nonFinalResIds=false` was removed: AGP 9's resource shrinking requires non-final ids.
  `android.enableJetifier` stays (some JitPack libraries still use the old support library) but AGP 10
  removes it. Gradle warns that module build files read root `ext` versions implicitly, which fails in
  Gradle 10. Checked on the Note 10: debug build, and an R8 release build that starts and loads.
- **Java 11 everywhere** since #31 (every module's `compileOptions` and Kotlin's `jvmTarget`): current
  AndroidX (WorkManager 2.12) ships Java 11 inline code. (Under Realm this meant no `val` fields Realm
  wrote; that no longer applies.)
- **Annotation processing is KSP** since #35 (Dagger, Glide, Moshi codegen). No module uses kapt since
  2.9.0 (it was only for Realm). Glide's KSP processor doesn't generate the `GlideApp`
  API, so the code calls `Glide.with(...)` directly. Glide 4.16's generated
  `GeneratedAppGlideModuleImpl` triggers one Kotlin warning ("will become an error"), outside our code:
  a later Glide is the fix. **If KSP reports "… could not be resolved" for a Dagger-generated type**
  (seen after changing a build type's settings), it's KSP's incremental processing: run a clean build.
- **Compiler warnings** were taken to zero in 2.6.2; the few deprecated calls
  kept on purpose each carry a one-line reason at the call site. ExoPlayer is
  now Media3 1.1.1 (same release line; the gallery video player wasn't
  re-checked on a phone). `androidx.core` is 1.10.1: its typed
  `getSerializableExtra` helpers only arrived in 1.13, which wasn't tried
  with Kotlin 1.7.21.
- **Custom inbox tabs** (roadmap item 4 above) remains deliberately
  deferred.
- **Conversation notifications and direct share** (#43): message notifications are already
  conversation notifications (`MessagingStyle` + `setShortcutInfo` with a long-lived per-thread
  shortcut). Android's people service lists Foxhole threads as conversations alongside WhatsApp. On
  Samsung One UI 9 there's no "Conversations" heading and long-press shows only Mute and settings,
  for WhatsApp too, so there's nothing more to do there. The thread shortcuts are now sharing
  shortcuts (`share-target` in every build type's `shortcuts.xml`, category
  `ShortcutManagerImpl.SHARE_TARGET_CATEGORY`), which puts recent threads in the share sheet;
  `ComposeActivityModule` takes the thread id from the shortcut id. Verified on the S23+. Bubbles
  were skipped then and added later as an opt-in setting (#165, see "Conversation bubbles").
- **Shortcut avatars and the Glide main-thread error**: fixed in `b3d98b10`. `SendNewMessage` used
  to build the thread's shortcut on the main thread, where Glide's blocking `.get()` throws
  `IllegalArgumentException: You must call this method on a background thread` and the shortcut fell
  back to initials. It now builds shortcuts before switching to the main thread. Not seen in the Note
  10's log on 2026-11-19.
