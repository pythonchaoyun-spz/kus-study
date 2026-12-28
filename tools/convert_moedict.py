#!/usr/bin/env python3
"""Convert Ku's Taiwan MOE dictionary MOBI to a compact TSV asset.

Input MOBI properties (verified 2026-12-14):
  PalmDB BOOK/MOBI, compression=1 (none), encryption=0, UTF-8,
  entries separated by <hr/>, each:
    word <strong>pinyin</strong> <ol><li>definition</li>...</ol>

Each text record carries trailing MOBI extra data after the nominal
record size, so only the first `record_size` bytes of each text record
are text; concatenation is truncated to the header's text length.

Output: gzip TSV, one line per word:  word<TAB>pinyin<TAB>definition
Exact duplicate (word, pinyin) entries keep the longest definition.
Polyphonic words (same word, different pinyin) are merged into one line
with pinyin joined by " / " and each reading's definition prefixed
with its pinyin in brackets, so no reading is lost to dedupe.

Usage:
  convert_moedict.py [input.mobi] [output.tsv.gz]
Defaults: ~/workspace/user/files/moedict_051205_11_vuvp.mobi and
app/src/main/assets/dict/moedict.tsv.gz relative to the repo root
(parent of this script's directory).
"""
import gzip
import html
import re
import struct
import sys
from pathlib import Path

ENTRY_RE = re.compile(r"^\s*(.+?)\s*<strong>(.*?)</strong>(.*)$", re.S)
TAG_RE = re.compile(r"<[^>]+>")
LI_RE = re.compile(r"<li[^>]*>(.*?)</li>", re.S)
POS_RE = re.compile(r'<font color="#d3d3d3">(.*?)</font>', re.S)
WS_RE = re.compile(r"\s+")


def read_mobi_text(path):
    data = path.read_bytes()
    if data[60:68] != b"BOOKMOBI":
        raise ValueError("not a MOBI file: type/creator=%r" % (data[60:68],))
    n_records = struct.unpack(">H", data[76:78])[0]
    offsets = [
        struct.unpack(">I", data[78 + i * 8:82 + i * 8])[0]
        for i in range(n_records)
    ]
    rec0 = data[offsets[0]:offsets[1]]
    compression = struct.unpack(">H", rec0[0:2])[0]
    text_length = struct.unpack(">I", rec0[4:8])[0]
    text_records = struct.unpack(">H", rec0[8:10])[0]
    record_size = struct.unpack(">H", rec0[10:12])[0]
    encryption = struct.unpack(">H", rec0[12:14])[0]
    encoding = struct.unpack(">I", rec0[28:32])[0]
    if compression != 1:
        raise ValueError("unsupported compression %d (expected 1=none)" % compression)
    if encryption != 0:
        raise ValueError("encrypted MOBI (encryption=%d)" % encryption)
    if encoding != 65001:
        raise ValueError("unsupported encoding %d (expected 65001=UTF-8)" % encoding)
    raw = b"".join(
        data[offsets[i]:offsets[i] + record_size]
        for i in range(1, 1 + text_records)
    )[:text_length]
    return raw.decode("utf-8")


def plain(fragment):
    # Part-of-speech markers are grey <font> spans; keep them visible.
    fragment = POS_RE.sub(lambda m: "\u3010" + m.group(1) + "\u3011", fragment)
    fragment = re.sub(r"</(div|p|span|li|ol)>", " ", fragment)
    fragment = re.sub(r"<br\s*/?>", " ", fragment)
    text = html.unescape(TAG_RE.sub("", fragment))
    return WS_RE.sub(" ", text).strip()


def parse_entries(text):
    entries = []
    for chunk in text.split("<hr/>"):
        chunk = re.sub(r"^.*?<mbp:frameset>", "", chunk, flags=re.S)
        chunk = chunk.replace("</mbp:frameset>", " ")
        chunk = re.sub(r"<mbp:pagebreak/>.*$", "", chunk, flags=re.S).strip()
        if not chunk:
            continue
        m = ENTRY_RE.match(chunk)
        if not m:
            raise ValueError("unparsable entry: %r" % (chunk[:200],))
        word = plain(m.group(1))
        pinyin = plain(m.group(2))
        senses = [plain(li) for li in LI_RE.findall(m.group(3))]
        senses = [s for s in senses if s]
        if len(senses) > 1:
            definition = " ".join(
                "%d. %s" % (i, s) for i, s in enumerate(senses, 1)
            )
        elif senses:
            definition = senses[0]
        else:
            definition = plain(m.group(3))
        if word and definition:
            entries.append((word, pinyin, definition))
    return entries


def dedupe(entries):
    # Exact (word, pinyin) duplicates: keep longest definition.
    best = {}
    order = []
    for word, pinyin, definition in entries:
        key = (word, pinyin)
        if key not in best:
            best[key] = definition
            order.append(key)
        elif len(definition) > len(best[key]):
            best[key] = definition
    # Merge polyphonic readings of the same word into a single line.
    by_word = {}
    word_order = []
    for word, pinyin in order:
        if word not in by_word:
            by_word[word] = []
            word_order.append(word)
        by_word[word].append((pinyin, best[(word, pinyin)]))
    lines = []
    for word in word_order:
        readings = by_word[word]
        if len(readings) == 1:
            pinyin, definition = readings[0]
        else:
            pinyin = " / ".join(p for p, _ in readings)
            definition = " ".join(
                "\u3010%s\u3011%s" % (p, d) for p, d in readings
            )
        lines.append((word, pinyin, definition))
    return lines


def main():
    repo = Path(__file__).resolve().parent.parent
    if len(sys.argv) > 1:
        src = Path(sys.argv[1])
    else:
        src = Path.home() / "workspace/user/files/moedict_051205_11_vuvp.mobi"
    if len(sys.argv) > 2:
        dst = Path(sys.argv[2])
    else:
        dst = repo / "app/src/main/assets/dict/moedict.tsv.gz"
    entries = parse_entries(read_mobi_text(src))
    lines = dedupe(entries)
    dst.parent.mkdir(parents=True, exist_ok=True)
    with gzip.open(dst, "wt", encoding="utf-8", compresslevel=9) as f:
        for word, pinyin, definition in lines:
            f.write("%s\t%s\t%s\n" % (word, pinyin, definition))
    print("parsed entries: %d" % len(entries))
    print("output lines (unique words): %d" % len(lines))
    print("output: %s (%s bytes gz)" % (dst, format(dst.stat().st_size, ",")))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
