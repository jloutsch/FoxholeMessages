# Search emoji by name when reacting with ＋ (#218) — short design

## Why
The reaction row's ＋ opens a one-line dialog ("React with any emoji"): the user has to find the emoji
on the keyboard's own panel, and many keyboards search it badly or not at all. Justin wants Slack-style
search: type `check`, see ✅ ☑️ ✔️, tap one, it's sent.

## Goals
- ＋ opens a bottom sheet: search box at the top (focused, keyboard up), Android's emoji picker below.
- Typing replaces the picker with a grid of matches; tapping any emoji (picker or results) sends the
  reaction through the existing `sendReaction` and closes the sheet.
- Matches: start of any word in the name or keywords first ("thu" → 👍), then inside a word.
  "No emoji found" when nothing matches.
- Typing or pasting an emoji itself still works (`ReactionText.firstEmoji`).
- Recently used: the picker's recent row, fed by every reaction sent from the sheet (search results
  too), newest first, no duplicates, 16 kept, stored in a preference.
- Skin tones: long-press in the picker (built into the library).

## Non-goals
- **Languages other than English** (Justin, 2026-12-24: "English only for now"). The asset format is
  per language (`emoji/search-en.json`) so others can be added later by running the script for them.
- Skin-tone choice in search results: results show the base emoji; skin tones are in the picker.
- Changing the fixed ❤️ 👍 👎 😂 ‼️ ❓ buttons.

## Approaches
1. **`androidx.emoji2:emoji2-emojipicker` 1.4.0 for browsing + our own search grid** (picked). The
   library gives categories, skin tones and recents; 1.4.0 is built against emoji2 1.4.0, which the app
   already bundles. We add only search.
2. Fully custom grid from Unicode's emoji list: full control, but categories, skin-tone popups and
   recents would all be rebuilt by hand. Rejected: more code for the same result.
3. Keep the dialog and add a suggestion list under it: smaller, but no browsing; the issue asks for a
   sheet. Rejected.

## Data
- `scripts/emoji/build_search_data.py` (checked in) downloads Unicode's `emoji-test.txt` (Emoji 15.0,
  what emoji2-bundled 1.4.0 draws) and CLDR's English `annotations/en.xml` + `annotationsDerived/en.xml`,
  and writes `data` asset `emoji/search-en.json`: an ordered list of `[emoji, name, keywords]` for
  fully-qualified emoji without skin-tone variants. The output is checked in; the script is rerun only
  to update.
- Read as plain JSON (`org.json`), not Moshi (CLAUDE.md: assets are read by literal names).

## Builder's calls
- Search logic lives in a plain Kotlin class (`EmojiSearch`) with unit tests; the sheet is thin.
- Recents through the library's `RecentEmojiProvider` interface, backed by a `Preferences` string.
- TalkBack: check the picker's emoji have names; give search results the CLDR name as their label.
