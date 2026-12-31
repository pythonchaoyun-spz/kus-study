#!/usr/bin/env bash
# Download the font and OpenCC assets that CI fetches and .gitignore keeps out of the repo.
#
# Ku's batch-1 report said "Wenkai font file missing from repo". That is intentional -- the CJK
# faces are several MB and are not stored here (see README). But without them a local build silently
# falls back to system fonts, so run this once before building a debug APK you intend to read with:
#
#   scripts/fetch-assets.sh
#
# The reader and the settings panel both detect a missing face and fall back instead of failing.
set -euo pipefail

cd "$(dirname "$0")/.."
FONTS=app/src/main/assets/fonts
OPENCC=app/src/main/assets/opencc
mkdir -p "$FONTS" "$OPENCC"

# 思源宋體 (Source Han Serif TC subset) -> @font-face 'EinkSerif'
if [ ! -s "$FONTS/NotoSerifCJKtc-Regular.otf" ]; then
  echo "fetching NotoSerifCJKtc-Regular.otf"
  curl -fL --retry 3 -o "$FONTS/NotoSerifCJKtc-Regular.otf" \
    https://raw.githubusercontent.com/notofonts/noto-cjk/f8d157532fbfaeda587e826d4cd5b21a49186f7c/Serif/SubsetOTF/TC/NotoSerifTC-Regular.otf
fi

# 全字庫正楷體 -> @font-face 'TW-Kai' (cursive passages, 圖說)
if [ ! -s "$FONTS/TW-Kai-98_1.ttf" ]; then
  echo "fetching TW-Kai-98_1.ttf"
  curl -fL --retry 3 -o /tmp/Fonts_Kai.zip https://www.cns11643.gov.tw/opendata/Fonts_Kai.zip
  unzip -o -j /tmp/Fonts_Kai.zip '*/TW-Kai-98_1.ttf' 'TW-Kai-98_1.ttf' -d "$FONTS/" \
    || unzip -o -j /tmp/Fonts_Kai.zip '*TW-Kai-98_1.ttf' -d "$FONTS/"
fi

# OpenCC dictionaries for 繁簡转换
for f in STCharacters STPhrases TSCharacters TSPhrases; do
  if [ ! -s "$OPENCC/$f.txt" ]; then
    echo "fetching opencc/$f.txt"
    curl -fL --retry 3 -o "$OPENCC/$f.txt" \
      "https://raw.githubusercontent.com/BYVoid/OpenCC/master/data/dictionary/$f.txt"
  fi
done

test -s "$FONTS/NotoSerifCJKtc-Regular.otf"
test -s "$FONTS/TW-Kai-98_1.ttf"
test -s "$OPENCC/STPhrases.txt"
echo "assets OK: $(ls "$FONTS" | tr '\n' ' ')"
