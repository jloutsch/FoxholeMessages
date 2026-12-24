#!/usr/bin/env python3
"""Builds the emoji search list for the ＋ reaction sheet (#218).

Usage: python3 scripts/emoji/build_search_data.py data/src/main/assets/emoji/search-en.json

Reads Unicode's emoji list (Emoji 15.0, what emoji2-bundled 1.4.0 draws) for the emoji and their
order, and CLDR's English annotations (release 43, also Emoji 15.0) for names and search keywords.
Writes a JSON array of [emoji, name, [keywords...]], one entry per line, without skin-tone variants
(the picker offers those). Rerun only to update the data; the output is checked in.
"""
import json
import sys
import urllib.request
import xml.etree.ElementTree as ET

EMOJI_TEST = "https://unicode.org/Public/emoji/15.0/emoji-test.txt"
CLDR = "https://raw.githubusercontent.com/unicode-org/cldr/release-43/common/{}/en.xml"
SKIN_TONES = {chr(c) for c in range(0x1F3FB, 0x1F400)}
VS16 = "\uFE0F"


def fetch(url):
    with urllib.request.urlopen(url, timeout=60) as response:
        return response.read().decode("utf-8")


def emoji_in_order():
    out = []
    for line in fetch(EMOJI_TEST).splitlines():
        if not line or line.startswith("#") or "; fully-qualified" not in line:
            continue
        emoji = line.split("#", 1)[1].split()[0]
        if not SKIN_TONES & set(emoji):
            out.append(emoji)
    return out


def annotations():
    names, keywords = {}, {}
    for folder in ("annotations", "annotationsDerived"):
        root = ET.fromstring(fetch(CLDR.format(folder)))
        for node in root.iter("annotation"):
            cp, text = node.get("cp"), (node.text or "").strip()
            if not cp or not text:
                continue
            if node.get("type") == "tts":
                names.setdefault(cp, text)
            else:
                keywords.setdefault(cp, [k.strip() for k in text.split("|") if k.strip()])
    return names, keywords


def main(path):
    names, keywords = annotations()
    entries, dropped = [], []
    for emoji in emoji_in_order():
        key = emoji if emoji in names else emoji.replace(VS16, "")
        name = names.get(key)
        if not name:
            dropped.append(emoji)
            continue
        entries.append([emoji, name, [k for k in keywords.get(key, []) if k != name]])
    with open(path, "w", encoding="utf-8") as f:
        f.write("[\n")
        f.write(",\n".join(json.dumps(e, ensure_ascii=False) for e in entries))
        f.write("\n]\n")
    print(f"{len(entries)} emoji written to {path}; {len(dropped)} without an English name dropped: {' '.join(dropped)}")


if __name__ == "__main__":
    main(sys.argv[1])
