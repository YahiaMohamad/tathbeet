#!/bin/sh
# بيانات المصحف للقطات الشاشة في الاختبارات
set -e
d="$1"; mkdir -p "$d/fonts"
get() { curl -sfL --retry 3 -A Tathbeet-Android -o "$2" "$1"; }
get "https://api.quran.com/api/v4/chapters?language=ar" "$d/chapters.json"
for p in 2 3 4 50 376 604; do
  get "https://api.quran.com/api/v4/verses/by_page/$p?words=true&per_page=50&mushaf=2&word_fields=code_v1,text_qpc_hafs,page_number&fields=text_qpc_hafs" "$d/page_$p.json"
  get "https://verses.quran.foundation/fonts/quran/hafs/v1/ttf/p$p.ttf" "$d/fonts/p$p.ttf"
done
get "https://verses.quran.foundation/fonts/quran/hafs/uthmanic_hafs/UthmanicHafs1Ver18.ttf" "$d/fonts/UthmanicHafs.ttf"
