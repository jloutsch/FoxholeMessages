# Sending Emoji Reactions Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Long-press a message → reaction row → send the iPhone-style reaction text, shown in the app's own thread as a reaction credited to "You" (fork issue #162).

**Architecture:** Pure text-building and eligibility rules in `domain` (unit-tested), a "from me" and "keep my target" rule in the existing reaction saver in `data` (Robolectric-tested against an in-memory Room database), a `SendReaction` interactor that reuses the normal send path, and a `PopupWindow` row in the compose screen.

**Tech Stack:** Kotlin 2.2, Room, Kotlin Flow (`events<T>()`), Robolectric 35, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-11-30-send-emoji-reactions-design.md` (approved 2026-11-30). Read it first.

## Global Constraints

- Fixed wording, curly quotes `“ ”` (U+201C/U+201D): ❤️ `Loved “Q”`, 👍 `Liked “Q”`, 👎 `Disliked “Q”`, 😂 `Laughed at “Q”`, ‼️ `Emphasized “Q”`, ❓ `Questioned “Q”`, anything else `Reacted E to “Q”`. Emoji strings exactly as in `EmojiReactionPatterns.kt:60-65`.
- Quote longer than 100 characters → first 99 characters + `…` (U+2026), cut on a grapheme boundary.
- Attachment-only target: `image/*` → `an image`, `video/*` → `a movie`, `audio/*` → `an audio message`, `text/x-vcard` or `text/vcard` → `a contact`, else `an attachment`. Text wins when both exist.
- A reaction from me is stored with `senderAddress = ""`. No database schema change.
- Reactions are sent with no signature and no send delay.
- No reaction row in groups (more than one recipient) when send-as-group is off.
- Never log message text (the in-app log goes to public Downloads); lengths and ids only.
- Unit tests run with JDK 17: `export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`.
- Work on branch `send-reactions` off `master`. Commit the spec and this plan in the first commit.

## Review Focus

1. Target text that itself contains curly quotes (`He said “hi”`) must still round-trip to the same target. (Test in Task 1.)
2. Target text with newlines or ending in an emoji, and a 99th character inside an emoji, must not produce broken text. (Tests in Task 1.)
3. The single-message sync parsing our own reaction before `saveSentReaction` runs must not leave two reaction rows. (Test in Task 2.)
4. A failed reaction must become visible in the thread, and a sync of the failed message must not hide it again. (Tests in Task 2.)
5. Long-press must keep selecting messages for Copy/Delete/Forward when the row is shown and when it isn't. (Device check in Task 5.)

---

### Task 1: Reaction text and the ＋ input (domain)

**Files:**
- Create: `domain/src/main/java/com/moez/QKSMS/util/ReactionText.kt`
- Test: `domain/src/test/java/com/moez/QKSMS/util/ReactionTextTest.kt`
- Test: `data/src/test/java/com/moez/QKSMS/repository/ReactionRoundTripTest.kt`

**Interfaces:**
- Produces (package `dev.octoshrimpy.quik.util`):
  - `object ReactionText`
  - `val ROW: List<String>` = `listOf("❤️","👍","👎","😂","‼️","❓")`
  - `const val MAX_QUOTE = 100`
  - `fun build(emoji: String, targetText: String, attachmentType: String?): String`: `targetText` already `getText(false)`; it's trimmed inside; if blank, `attachmentType` picks the phrase.
  - `fun firstEmoji(input: String): String?`: the first grapheme (`java.text.BreakIterator.getCharacterInstance()`) if it contains an emoji code point (`Character.getType` is `OTHER_SYMBOL`, or the code point is ≥ U+1F000, or is U+203C/U+2049/U+2764 etc.), else null.

- [ ] **Step 1: Write failing domain tests** in `ReactionTextTest`:
  - `fixedWording`: `build("❤️","hi",null) == "Loved “hi”"`, and one assertion per other fixed emoji from Global Constraints.
  - `genericWording`: `build("🎉","hi",null) == "Reacted 🎉 to “hi”"`.
  - `trimsTarget`: `build("👍","  hi \n",null) == "Liked “hi”"`.
  - `cutsLongQuote`: target = `"a".repeat(300)` → quote is `"a".repeat(99) + "…"`.
  - `exactlyMaxIsNotCut`: `"a".repeat(100)` stays whole.
  - `neverSplitsAnEmoji`: target = `"a".repeat(98) + "👍🏽" + "b".repeat(50)` → result's quote is `"a".repeat(98) + "…"` or `"a".repeat(98) + "👍🏽…"`, and contains no lone surrogate (`result.none { it.isSurrogate() && ... }`: check with `Character.codePoints` round-trip equals).
  - `attachmentPhrases`: `build("❤️","","image/jpeg")=="Loved an image"`, `"video/mp4"`→`Loved a movie`, `"audio/amr"`→`Loved an audio message`, `"text/x-vcard"`→`Loved a contact`, `"application/pdf"`→`Loved an attachment`; generic: `build("🎉","","image/png")=="Reacted 🎉 to an image"`.
  - `textWinsOverAttachment`: `build("❤️","look","image/jpeg") == "Loved “look”"`.
  - `firstEmoji`: `"😀"`→`"😀"`, `"👍🏽 ok"`→`"👍🏽"`, `"❤️"`→`"❤️"`, `"abc"`→null, `""`→null.
- [ ] **Step 2:** Run `./gradlew :domain:testDebugUnitTest --tests '*ReactionTextTest'`. Expected: compile failure (no `ReactionText`).
- [ ] **Step 3:** Implement `ReactionText` with the signatures above.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5: Write the round-trip test** `ReactionRoundTripTest` (plain JUnit; load `data/src/main/assets/emojis/en.json` from disk the way `EmojiReactionPatternsTest` does, into `EmojiReactionPatterns().addLocale(...)`). For each emoji in `ROW + "🎉"` and each target in `listOf("hi", "two\nlines", "He said “hi”", "ends with 😀", "x".repeat(300))`: `val parsed = patterns.parse(ReactionText.build(e, t, null))!!`; assert `parsed.emoji == e`, `!parsed.isRemoval`, and that `parsed.originalMessage` matches `t` the way `EmojiReactionRepositoryImpl.parseTruncatedMessages` does (exact, or prefix before `…`). For each attachment type above: `parsed.targetsAttachment` is true.
- [ ] **Step 6:** Run `./gradlew :data:testDebugUnitTest --tests '*ReactionRoundTripTest'`. Expected: PASS. If the curly-quote target fails, fix `build` (not the patterns) and say so in the commit.
- [ ] **Step 7:** Commit: spec, this plan, `ReactionText`, both tests. Message `Build the text for sending a reaction (#162)`.

### Task 2: "From me", keeping my target, failed reactions (data)

**Files:**
- Modify: `data/src/main/java/com/moez/QKSMS/repository/EmojiReactionRepositoryImpl.kt` (`saveEmojiReaction`, `removeEmojiReaction`)
- Modify: `domain/src/main/java/com/moez/QKSMS/repository/EmojiReactionRepository.kt`
- Modify: `data/src/main/java/com/moez/QKSMS/repository/MessageRepositoryImpl.kt` (`markFailed`)
- Modify: `presentation/src/main/java/com/moez/QKSMS/feature/main/MainViewModel.kt:116` (`EMOJI_REPARSE_VERSION` 4 → 5, comment: re-credit reactions you sent by hand to "You")
- Test: `data/src/test/java/com/moez/QKSMS/repository/SentReactionsTest.kt`

**Interfaces:**
- Consumes: `EmojiReactionDao.forReactionMessage(id)`, `forTargets(ids)`, `delete(ids)`, `upsert(r)`; `Message.isMe()`, `Message.isFailedMessage()`.
- Produces on `EmojiReactionRepository`:
  - `fun saveSentReaction(reactionMessageId: Long, targetMessageId: Long, emoji: String, quotedText: String)`: deletes any row for `reactionMessageId` and any row from `""` on `targetMessageId`, inserts one with `senderAddress = ""` and the message's `threadId`, sets `isEmojiReaction = true` on the reaction message. One transaction.
  - `fun unhideFailedReaction(messageId: Long)`: deletes rows for `messageId`, sets `isEmojiReaction = false`. No-op if the message isn't flagged.
  - `const val ME = ""` in a companion of the interface (the "you" sender value).
- Changed rules in `saveEmojiReaction(reactionMessage, parsed, target)`:
  - sender key = `if (reactionMessage.isMe()) ME else reactionMessage.address`, used for the stored row, the "one per sender" replace, and `removeEmojiReaction`'s match.
  - if `reactionMessage.isFailedMessage()` → return without writing anything.
  - if not a removal and `forReactionMessage(reactionMessage.id)` already exists → keep that row, only set `isEmojiReaction = true` and upsert the message.
- `markFailed`: after the box update, if the message `isEmojiReaction`, call `reactions.unhideFailedReaction(messageId)`.

- [ ] **Step 1: Write failing tests** in `SentReactionsTest` (`@RunWith(RobolectricTestRunner::class) @Config(sdk = [35])`, `inMemoryDatabase()`, `EmojiReactionRepositoryImpl(ApplicationProvider.getApplicationContext(), KeyManagerImpl(db), Moshi.Builder().build(), db, Relations(db))`, fixtures from `DbFixtures.kt`; sent message = `message(...)` with `boxId = Sms.MESSAGE_TYPE_SENT`, `address = "5551"`):
  - `sentReactionIsCreditedToMe`: `saveEmojiReaction(sent, ParsedEmojiReaction("❤️","hi"), target)` → stored row's `senderAddress == ""`.
  - `myReactionDoesNotReplaceTheirs`: their received 👍 (`address "5551"`, inbox) on the target, then my sent ❤️ on the same target → `forTargets(target)` has both.
  - `syncKeepsMyExplicitTarget`: `saveSentReaction(r, targetA, "❤️","ok")`, then `saveEmojiReaction(rMsg, parsed("❤️","ok"), targetB)` → one row for `r`, pointing at `targetA`.
  - `explicitSaveReplacesASyncRow` (Review Focus 3): `saveEmojiReaction` first (sync won the race) to `targetB`, then `saveSentReaction(r, targetA, …)` → exactly one row for `r`, at `targetA`.
  - `failedReactionIsVisible` (Review Focus 4): after `saveSentReaction`, set the message's box to `Sms.MESSAGE_TYPE_FAILED`, `unhideFailedReaction(r)` → `db.messageDao().thread(threadId)` contains `r`; no rows for `r`.
  - `syncDoesNotRehideAFailedReaction`: then `saveEmojiReaction(failedMsg, …)` → still visible, still no rows.
  - `retrySucceedsHidesItAgain`: set box to SENT, `saveEmojiReaction` → hidden again, one row from `""`.
- [ ] **Step 2:** Run `./gradlew :data:testDebugUnitTest --tests '*SentReactionsTest'`. Expected: compile failure, then failures on the rules.
- [ ] **Step 3:** Implement the interface additions, the rule changes and the `markFailed` call. Check `ParsedEmojiReaction`'s real constructor and adjust the test calls if needed.
- [ ] **Step 4:** Run the same command, then `./gradlew :data:testDebugUnitTest`. Expected: all PASS (existing reaction tests unchanged).
- [ ] **Step 5:** Bump `EMOJI_REPARSE_VERSION` to 5 with its one-line reason.
- [ ] **Step 6:** Commit `Credit sent reactions to you and keep them hidden only while sent (#162)`.

### Task 3: Sending a reaction (domain + data)

**Files:**
- Modify: `domain/src/main/java/com/moez/QKSMS/repository/MessageRepository.kt` (`sendNewMessages`: add `signature: Boolean = true` as the last parameter)
- Modify: `data/src/main/java/com/moez/QKSMS/repository/MessageRepositoryImpl.kt:526-529` (pass `if (signature) prefs.signature.get() else ""` to `QkTransaction.createMessage`)
- Create: `domain/src/main/java/com/moez/QKSMS/interactor/SendReaction.kt`
- Create: `domain/src/main/java/com/moez/QKSMS/util/ReactionEligibility.kt`
- Test: `domain/src/test/java/com/moez/QKSMS/util/ReactionEligibilityTest.kt`

**Interfaces:**
- Consumes: `ReactionText.build` (Task 1), `EmojiReactionRepository.saveSentReaction` (Task 2).
- Produces:
  - `object ReactionEligibility { fun canReact(message: Message, recipientCount: Int, sendAsGroup: Boolean): Boolean }`: false when `isEmojiReaction`, `isSending()`, `isFailedMessage()`, an MMS with `messageType == 130` (not downloaded), `deletedAt != null`, no text and no non-text/non-SMIL part, or `recipientCount > 1 && !sendAsGroup`.
  - `fun ReactionEligibility.attachmentType(message: Message): String?`: the first part type that isn't `text/plain` or `application/smil`, else null.
  - `class SendReaction @Inject constructor(messageRepo: MessageRepository, conversationRepo: ConversationRepository, reactions: EmojiReactionRepository, markRead: MarkRead) : Interactor<SendReaction.Params>()` with `data class Params(val subId: Int, val threadId: Long, val targetMessageId: Long, val emoji: String)`. `perform` returns `Boolean`: loads target and conversation (false if either is missing), builds the text, `messageRepo.sendNewMessages(subId, recipients' addresses, text, listOf(), sendAsGroup = true, delayMs = 0, signature = false)`; takes `.firstOrNull()` (false if none); `reactions.saveSentReaction(first.id, target.id, emoji, quoted)` where `quoted` is the text between the quotes (or "" for attachments); then `conversationRepo.updateConversations(threadIds)` and `markRead.execute(threadIds)`. Logs ids and lengths only.

- [ ] **Step 1: Write failing tests** in `ReactionEligibilityTest` using plain `Message()` objects: one assertion per false case above, plus true for a sent SMS with body, a received MMS with only an `image/jpeg` part, and a group with `sendAsGroup = true`; `attachmentType` returns `"image/jpeg"` for parts `[application/smil, text/plain, image/jpeg]`.
- [ ] **Step 2:** Run `./gradlew :domain:testDebugUnitTest --tests '*ReactionEligibilityTest'`. Expected: compile failure.
- [ ] **Step 3:** Implement `ReactionEligibility`, the `signature` parameter and `SendReaction`.
- [ ] **Step 4:** Run `./gradlew :domain:testDebugUnitTest :data:testDebugUnitTest`. Expected: PASS. Nothing else calls `sendNewMessages` with positional args past `delayMs` (check with grep).
- [ ] **Step 5:** Commit `Send a reaction through the normal send path, without signature or delay (#162)`.

`SendReaction` itself has no unit test: every collaborator is a large repository interface with no fakes in this project. Task 5 checks it on a phone.

### Task 4: The reaction row (presentation)

**Files:**
- Create: `presentation/src/main/java/com/moez/QKSMS/feature/compose/ReactionPopup.kt`
- Create: `presentation/src/main/res/layout/reaction_popup.xml`
- Modify: `presentation/src/main/java/com/moez/QKSMS/feature/compose/MessagesAdapter.kt:203-209` (message long-press) and the part long-press (where `partContextMenuRegistrar` is used, `:189`)
- Modify: `presentation/src/main/java/com/moez/QKSMS/feature/compose/ComposeView.kt`, `ComposeActivity.kt`, `ComposeViewModel.kt` (`:827-839` reactions dialog, plus the new intent)
- Modify: `presentation/src/main/res/values/strings.xml` (new strings only; no translations)

**Interfaces:**
- Consumes: `ReactionText.ROW`, `ReactionText.firstEmoji` (Task 1), `ReactionEligibility.canReact` (Task 3), `SendReaction` (Task 3), `EmojiReactionRepository.ME` (Task 2).
- Produces:
  - `data class ReactionRequest(val messageId: Long, val anchor: View, val partsList: RecyclerView?, val part: View?)`, emitted by `MessagesAdapter.reactionRequests = events<ReactionRequest>()` when a long-press leaves exactly one message selected (`part` set when the press was on an attachment), and `MessagesAdapter.reactionDismiss = events<Unit>()` when the selection becomes anything other than that one message.
  - `class ReactionPopup(context: Context)` with `fun show(anchor: View, showSave: Boolean, onEmoji: (String) -> Unit, onMore: () -> Unit, onSave: () -> Unit)` and `fun dismiss()`. Above the anchor, below if there's no room. Colours from theme roles only.
  - `ComposeView.reactionSelectedIntent: MutableSharedFlow<Pair<Long, String>>` (message id, emoji).
- Strings: `reaction_more_title` "React with any emoji", `reaction_more_hint` "Emoji", `reaction_not_emoji` "That isn't an emoji", `reaction_save` "Save", `reactions_you` "You".

- [ ] **Step 1:** Long-press on an attachment part: toggle that message's selection (same as the bubble) and emit a `ReactionRequest` with `part`/`partsList`, instead of opening the context menu. ⤓ Save calls `partsList.showContextMenuForChild(part)`, which opens the existing Save menu with its current `menuInfo`.
- [ ] **Step 2:** `ComposeActivity` collects `reactionRequests`: looks up the message's eligibility through the view model state (`canReact(message, state.conversation recipients size, state.sendAsGroup)`); if eligible, shows the popup. It dismisses on `reactionDismiss`, on any scroll of `messageList`, in `onPause`, and when Back clears the selection. Emoji tap → `reactionSelectedIntent.tryEmit(id to emoji)`, dismiss, `clearSelection()`. ＋ → `AlertDialog` with a one-line `EditText` and the keyboard shown; OK → `firstEmoji(text)` → emit, or a `reaction_not_emoji` toast if null.
- [ ] **Step 3:** `ComposeViewModel` collects `reactionSelectedIntent` and runs `sendReaction.execute(SendReaction.Params(subId, threadId, messageId, emoji))`, with `subId` chosen as `sendCurrentMessage` chooses it. In the reactions dialog, a `senderAddress == EmojiReactionRepository.ME` row shows `getString(R.string.reactions_you)`.
- [ ] **Step 4:** Run `./gradlew :presentation:assembleDebug lint test`. Expected: BUILD SUCCESSFUL, with no new lint errors and all tests passing.
- [ ] **Step 5:** Commit `Long-press a message to react to it (#162)`.

### Task 5: Phone check, notes, PR

**Files:**
- Modify: `CLAUDE.md` ("Tests" list: `ReactionTextTest`, `ReactionRoundTripTest`, `SentReactionsTest`, `ReactionEligibilityTest`; a short "Sending reactions (#162)" note under the v2.x section covering the "you" sender value, failed reactions and the accepted re-sync limit)

- [ ] **Step 1:** Install the debug build on the Note 10 (`adb -s <note10> install -r`; never press Home/Back from its main screen; read screens by uiautomator labels).
- [ ] **Step 2:** One-to-one thread: long-press a text → row shows above it; tap ❤️ → the bubble gets a ❤️ chip, and tapping the chip lists "You". No "Loved …" bubble remains.
- [ ] **Step 3:** Long-press a picture → row with ⤓; ⤓ opens Save; ❤️ sends `Loved an image`.
- [ ] **Step 4:** Long-press two messages: the row hides after the second; Copy/Delete/Forward still work.
- [ ] **Step 5:** Group thread (send as group on): reaction goes out as one group message.
- [ ] **Step 6:** Ask Justin to check on an iPhone and in Google Messages that ❤️ shows as a reaction, and whether `Reacted 🎉 to …` does.
- [ ] **Step 7:** Update `CLAUDE.md`, push, open a PR in the plain-English format (what was wrong / what the fix does / tested), merge when CI is green with no comments.
