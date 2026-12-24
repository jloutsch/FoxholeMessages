# Emoji search for ＋ reactions (#218) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The reaction row's ＋ opens a bottom sheet where emoji can be searched by English name or browsed, and a tap sends the reaction.

**Architecture:** A checked-in script turns Unicode data into `data/src/main/assets/emoji/search-en.json`. `EmojiSearch` (data module, plain JVM) loads it and ranks matches. `EmojiSheet` (presentation) shows a search box over `androidx.emoji2:emoji2-emojipicker`'s `EmojiPickerView`, swapping in a results grid while text is typed. Recents are a preference, fed through the picker's `RecentEmojiProvider`.

**Tech Stack:** Kotlin, Moshi (already in `data`), Material `BottomSheetDialog`, `emoji2-emojipicker` 1.4.0, Robolectric/JUnit.

**Spec:** `docs/superpowers/specs/2026-12-24-emoji-search-design.md`

## Global Constraints

- English only; asset name `emoji/search-en.json`; Emoji 15.0 data (what `emoji2-bundled` 1.4.0 draws).
- `androidx.emoji2:emoji2-emojipicker` version `$androidx_emoji2_version` (1.4.0), no other new library.
- No Moshi reflection: parse with a standard collection type (`List<List<String>>`).
- Recents: 16 kept, newest first, no duplicates, preference key `fh_recentReactions`.
- Sending goes through `ComposeActivity.sendReaction(messageId, emoji)` unchanged.
- Run tests with JDK 17 (`JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`).

## Review Focus

- Query with surrounding spaces or capitals ("  Heart ") → same results as "heart" (Task 1 test).
- A pasted emoji with a skin tone or ZWJ ("👍🏽", "👩‍💻") → that exact emoji is the only result (Task 1 test).
- A query that matches nothing ("zzzz") → empty list, sheet shows "No emoji found" (Task 1 test + Task 3 check).
- Recents holding an emoji the picker can't draw, or a corrupt preference → ignored, no crash (Task 2 test: blank lines dropped).
- Rotating or dismissing the sheet mid-search → no reaction sent, no crash (Task 3 emulator check).

---

### Task 1: Search data and `EmojiSearch`

**Files:**
- Create: `scripts/emoji/build_search_data.py`
- Create: `data/src/main/assets/emoji/search-en.json` (script output, checked in)
- Create: `data/src/main/java/com/moez/QKSMS/util/EmojiSearch.kt`
- Modify: `data/build.gradle` (test inputs: add `inputs.dir("src/main/assets/emoji")`)
- Test: `data/src/test/java/com/moez/QKSMS/util/EmojiSearchTest.kt`

**Interfaces:**
- Produces: `class EmojiSearch(entries: List<Entry>)` with `data class Entry(val emoji: String, val name: String, val keywords: List<String>)`, `fun search(query: String): List<Entry>`, `fun nameOf(emoji: String): String?`, and `companion fun parse(json: String): EmojiSearch`.

- [ ] **Step 1: Write the script.** Downloads `https://unicode.org/Public/emoji/15.0/emoji-test.txt` and CLDR `release-43` `common/annotations/en.xml` + `common/annotationsDerived/en.xml` from `raw.githubusercontent.com/unicode-org/cldr`. Keeps `fully-qualified` lines in file order, skips any containing U+1F3FB–U+1F3FF. Name = the `type="tts"` annotation; keywords = the `|`-separated plain annotation. Looks up annotations with and without U+FE0F. Writes a JSON array of `[emoji, name, [keywords…]]`, one entry per line. Drops entries with no name and prints how many.
- [ ] **Step 2: Run it** → `python3 scripts/emoji/build_search_data.py data/src/main/assets/emoji/search-en.json`. Expected: about 1,870 entries, 0 to a few dropped, file under 200 KB.
- [ ] **Step 3: Write the failing tests** (read the real asset, `File("src/main/assets/emoji/search-en.json")`):
  - `checkFindsCheckMarks`: `search("check").map { it.emoji }` contains ✅, ☑️ and ✔️.
  - `thumbsPutsThumbsUpFirst`: `search("thumbs").first().emoji == "👍"`.
  - `wordStartBeatsInsideWord`: in `search("thu")`, 👍 comes before every entry whose words don't start with "thu".
  - `heartAndLaugh`: `search("heart")` contains ❤️ and 🧡; `search("laugh")` contains 😂.
  - `queryIsTrimmedAndCaseFolded`: `search("  Heart ") == search("heart")`.
  - `noMatchIsEmpty`: `search("zzzz").isEmpty()`, and `search("").isEmpty()`.
  - `pastedEmojiIsItsOwnResult`: `search("👍🏽").map { it.emoji } == listOf("👍🏽")` and the same for "👩‍💻".
  - `everyEntryIsAnEmojiFirstEmojiAccepts`: for each entry, `ReactionText.firstEmoji(entry.emoji) == entry.emoji`, and the name isn't blank.
- [ ] **Step 4: Run** `./gradlew :data:testDebugUnitTest --tests '*EmojiSearchTest'` → fails (class missing).
- [ ] **Step 5: Implement `EmojiSearch`.** `search`: trim and lowercase the query. If `ReactionText.firstEmoji(query) == query`, return that emoji alone (its entry if known, else `Entry(query, "", emptyList())`). Otherwise rank 0 = the name, a keyword, or any word of either (split on whitespace and `-:,`) starts with the query; rank 1 = the name or a keyword contains it. Keep file order within a rank. `parse` uses `Moshi.Builder().build().adapter<List<List<Any>>>(Types.newParameterizedType(...))`.
- [ ] **Step 6: Run the tests** → PASS.
- [ ] **Step 7: Commit** "Emoji search data and matching (#218)".

### Task 2: Recently used reactions

**Files:**
- Modify: `domain/src/main/java/com/moez/QKSMS/util/Preferences.kt` (add `val recentReactions = store.getString("fh_recentReactions", "")`)
- Create: `domain/src/main/java/com/moez/QKSMS/util/RecentReactions.kt`
- Test: `domain/src/test/java/com/moez/QKSMS/util/RecentReactionsTest.kt`

**Interfaces:**
- Produces: `object RecentReactions { const val MAX = 16; fun decode(stored: String): List<String>; fun add(stored: String, emoji: String): String }`. Stored form: emoji joined by `"\n"`.

- [ ] **Step 1: Write the failing tests:** `newestFirst` (add 😀 then 😂 → decode is [😂, 😀]); `noDuplicates` (add 😀, 😂, 😀 → [😀, 😂]); `cappedAt16` (add 20 different → 16, newest first); `blankLinesIgnored` (`decode("\n😀\n\n")` == [😀]).
- [ ] **Step 2: Run** `./gradlew :domain:test --tests '*RecentReactionsTest'` → FAIL.
- [ ] **Step 3: Implement** `RecentReactions` and the preference.
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** "Remember recent ＋ reactions (#218)".

### Task 3: The emoji sheet

**Files:**
- Modify: `presentation/build.gradle` (add `implementation "androidx.emoji2:emoji2-emojipicker:$androidx_emoji2_version"`)
- Create: `presentation/src/main/java/com/moez/QKSMS/feature/compose/EmojiSheet.kt`
- Create: `presentation/src/main/res/layout/emoji_sheet.xml`
- Modify: `presentation/src/main/java/com/moez/QKSMS/feature/compose/ComposeActivity.kt:540-565` (replace `askForAnyEmoji`'s dialog body with `EmojiSheet(...).show()`)
- Modify: `presentation/src/main/res/values/strings.xml` (add `reaction_search_hint` "Search emoji", `reaction_no_results` "No emoji found"; remove `reaction_more_hint`, `reaction_more_title` and `reaction_not_emoji` if no longer used, translations too)
- Modify: `CLAUDE.md` ("Sending reactions" section: one paragraph on the sheet)

**Interfaces:**
- Consumes: `EmojiSearch.parse`, `search`, `nameOf` (Task 1); `RecentReactions.decode`/`add`, `Preferences.recentReactions` (Task 2).
- Produces: `class EmojiSheet(context: Context, prefs: Preferences, onPick: (String) -> Unit)` with `fun show()`.

- [ ] **Step 1: Layout:** a vertical layout with an `EditText` (`@+id/search`, hint `reaction_search_hint`, single line), `EmojiPickerView` (`@+id/picker`, `emojiGridColumns` 8), a `RecyclerView` (`@+id/results`, 8-column grid, gone) and a `TextView` (`@+id/noResults`, gone).
- [ ] **Step 2: `EmojiSheet`:** a `BottomSheetDialog`, expanded, keyboard shown with focus on the search box. Load `EmojiSearch` once per process from the `emoji/search-en.json` asset, off the main thread. While the text is blank, show the picker; otherwise show the results (each cell an emoji `TextView`, `contentDescription` = the entry's name) or `noResults`. The picker uses a `RecentEmojiProvider` backed by `RecentReactions`. Tapping in either place calls `onPick(emoji)`, records it in recents, and dismisses the sheet.
- [ ] **Step 3: Wire it:** `askForAnyEmoji(messageId)` shows `EmojiSheet(this, prefs) { sendReaction(messageId, it) }`.
- [ ] **Step 4: Build, all tests, lint:** `./gradlew :presentation:assembleDebug testDebugUnitTest :presentation:lintDebug` → EXIT 0, no new lint errors.
- [ ] **Step 5: Emulator check (`fox_api36`, screenshots only, no `uiautomator dump` while the sheet shows):** ＋ → "check" → ✅ is sent and shown on the message; "zzzz" shows "No emoji found"; reopening ＋ shows ✅ in recents; long-press 👍 in the picker offers skin tones; rotate with the sheet open, then dismiss → nothing sent, no crash.
- [ ] **Step 6: Commit** "Search emoji by name when reacting with ＋ (#218)", push, open the PR (plain-English format).
