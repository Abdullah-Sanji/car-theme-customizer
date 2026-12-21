#!/usr/bin/env python3
"""Regenerates dist/QUOTES.md: keeps the English and Arabic sections, rebuilds the Quran section from QuranVerses.kt."""
import re
p = "dist/QUOTES.md"
s = open(p, encoding="utf-8").read()
s = s.split("\n## Quran verses")[0].rstrip("\n")
kt = open("app/src/main/java/app/songhome/launcher/quotes/QuranVerses.kt", encoding="utf-8").read()
vs = re.findall(r'QuranVerse\((\d+), (\d+), "([^"]+)", "([^"]+)"\)', kt)
s = re.sub(r"^60 quotes\..*$", f"{60 + len(vs)} quotes ({len(vs)} of them Quran verses). One is shown per day, the same all day. The proverbs live in `app/src/main/java/app/songhome/launcher/quotes/Quotes.kt`, the verses in `QuranVerses.kt`.", s, count=1, flags=re.M)
s += f"\n\n## Quran verses ({len(vs)})\n\nArabic only, shown whole with the reference below. Text: Tanzil Project (tanzil.net), Tanzil Quran Text (Simple, Version 1.1), unchanged.\n\n"
for i, (su, ay, name, text) in enumerate(vs, 1):
    s += f"{i}. {text}  \n   سورة {name} {su}:{ay}\n"
open(p, "w", encoding="utf-8").write(s)
