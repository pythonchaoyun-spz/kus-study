#!/usr/bin/env python3
"""Extract the reader CSS/JS from ReaderHtml.kt for the desktop harness.
usage: extract.py ReaderHtml.base.kt ReaderHtml.fixed.kt   (writes reader.* = base, reader.fixed.* = fixed)
A test-only hook (window.__dbg: page starts/widths/hint pages) is injected into the extracted COPY; it is not in the app."""
import re, sys
def grab(s, n): return re.search(r'private val ' + n + r' = """(.*?)"""\n', s, re.S).group(1)
def write(kt, css_name, js_name):
    s = open(kt, encoding='utf-8').read()
    css = grab(s, 'CSS'); js = grab(s, 'JS').replace('${PAGE_OFFSET_END}', '2147483647')
    js = js.replace('window.Reader={', 'window.__dbg=function(){return JSON.stringify({starts:starts,pageWidths:pageWidths,hintPages:hintPages,pw:pw,ph:ph,total:total})};\nwindow.Reader={', 1)
    open(css_name, 'w', encoding='utf-8').write(css); open(js_name, 'w', encoding='utf-8').write(js)
write(sys.argv[1], 'reader.css', 'reader.js'); write(sys.argv[2], 'reader.fixed.css', 'reader.fixed.js'); print('ok')
