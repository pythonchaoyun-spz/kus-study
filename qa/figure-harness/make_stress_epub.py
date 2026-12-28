#!/usr/bin/env python3
"""Builds figure-stress-fixture.epub (EPUB 3, vertical-rl) + CASES.json. Pure stdlib + Pillow.
Book CSS deliberately carries the CSS that failed on device: img{max-width:90vw;max-height:75vh;break-inside:avoid}."""
import json, zipfile, io, sys
from PIL import Image, ImageDraw
NAT_H = 1600
RATIOS = [(1,6),(1,4),(1,3),(1,2),(2,3),(3,4),(4,5),(1,1),(5,4),(4,3),(3,2),(2,1),(4,1),(6,1)]
LONG = [220, 700, 1200]
CAPUNIT = '「這是一段很長的引文，用來測試圖說很長時圖片必須退讓，圖說必須完整顯示。」This long quotation must stay fully visible and horizontal under the figure. '
SHORT_CAP = 'Quote in English reads horizontally under the figure.'
BODY = '這是一段用來測試直排分頁與圖片版面的正文，內容要夠長，才能跨越好幾頁。' * 7
CSS = '''html{writing-mode:vertical-rl;-webkit-writing-mode:vertical-rl}body{margin:0}
h3{font-size:1.25em;margin:0 0 .6em 0}p{margin:0;text-indent:1em;line-height:1.8}
.hltr{writing-mode:horizontal-tb;-webkit-writing-mode:horizontal-tb}
img{max-width:90vw;max-height:75vh;break-inside:avoid}
figure{break-inside:avoid;margin:0}figure.fig-bare{writing-mode:horizontal-tb}
.hltr.wrapper{float:left;width:100%}p.caption{font-size:.8em;text-align:center;text-indent:0}
p.pagebreak{page-break-after:always;margin:0}'''
def png(w, h, label):
    im = Image.new('RGB', (w, h), '#eeeeee'); d = ImageDraw.Draw(im)
    d.rectangle([4, 4, w-5, h-5], outline='#cc0000', width=max(4, min(w, h)//100))
    d.line([0, 0, w, h], fill='#0066cc', width=max(3, min(w, h)//150)); d.line([w, 0, 0, h], fill='#0066cc', width=max(3, min(w, h)//150))
    d.ellipse([w/2-min(w,h)/4, h/2-min(w,h)/4, w/2+min(w,h)/4, h/2+min(w,h)/4], outline='#008800', width=max(4, min(w, h)//100))
    d.text((w/2-30, h/2-6), label, fill='black'); b = io.BytesIO(); im.save(b, 'PNG', optimize=True); return b.getvalue()
def cap(n):
    c = ''
    while len(c) < n: c += CAPUNIT
    return c[:n]
def fig(tmpl, img, caption):
    im = f'<img src="images/{img}" alt=""/>'
    if tmpl == 'T1_bare_img_caption': return im + (f'<p class="hltr caption">{caption}</p>' if caption else '')
    if tmpl == 'T2_wrapper_caption': return f'<div class="hltr wrapper">{im}' + (f'<p class="hltr caption">{caption}</p>' if caption else '') + '</div><p class="pagebreak"></p>'
    if tmpl == 'T3_bare_img_only': return im
    if tmpl == 'T4_figure_blank_figcaption': return f'<figure class="fig-bare">{im}<figcaption></figcaption></figure>'
    raise ValueError(tmpl)
cases, images, chapters = [], {}, []
def need(w, h, label):
    name = f'img_{w}x{h}.png'
    if name not in images: images[name] = png(w, h, label)
    return name
def add(cid, group, tmpl, ratio, capn, body_html, expect='must_pass', note=''):
    cases.append(dict(id=cid, group=group, template=tmpl, ratio=ratio, caption_chars=capn, expect=expect, note=note, file=f'ch{len(chapters)+1:03d}.xhtml'))
    chapters.append((cases[-1]['file'], cid, body_html))
def size(rw, rh):
    h = NAT_H; w = round(h*rw/rh)
    if w > 3000: w = 3000; h = round(w*rh/rw)
    return w, h
for rw, rh in RATIOS:                                    # A: ratio sweep x 3 templates
    w, h = size(rw, rh); img = need(w, h, f'{rw}:{rh}')
    for tmpl, c in (('T1_bare_img_caption', SHORT_CAP), ('T2_wrapper_caption', SHORT_CAP), ('T3_bare_img_only', '')):
        add(f'A_{tmpl[:2]}_{rw}x{rh}', 'ratio-sweep', tmpl, f'{rw}:{rh}', len(c), f'<h3>第一章　標題文字</h3>{fig(tmpl, img, c)}<p>{BODY}</p>')
for tmpl in ('T1_bare_img_caption', 'T2_wrapper_caption'):   # B: extreme long caption
    for n in LONG:
        for rw, rh in ((3,4), (1,2), (4,3)):
            w, h = size(rw, rh); img = need(w, h, f'{rw}:{rh}')
            add(f'B_{tmpl[:2]}_cap{n}_{rw}x{rh}', 'long-caption', tmpl, f'{rw}:{rh}', n, f'<h3>第一章　標題文字</h3>{fig(tmpl, img, cap(n))}<p>{BODY}</p>')
w, h = size(3, 4); i34 = need(w, h, '3:4'); w, h = size(1, 1); i11 = need(w, h, '1:1')
add('C_two_figures', 'structure', 'T1_bare_img_caption', '3:4+1:1', 55, f'<h3>第一章　標題文字</h3>{fig("T1_bare_img_caption", i34, SHORT_CAP)}{fig("T1_bare_img_caption", i11, SHORT_CAP)}<p>{BODY}</p>')
add('C_figure_mid_chapter', 'structure', 'T1_bare_img_caption', '3:4', 55, f'<h3>第一章　標題文字</h3><p>{BODY}</p>{fig("T1_bare_img_caption", i34, SHORT_CAP)}<p>{BODY}</p>')
add('C_figure_at_end', 'structure', 'T2_wrapper_caption', '3:4', 55, f'<h3>第一章　標題文字</h3><p>{BODY}</p>{fig("T2_wrapper_caption", i34, SHORT_CAP)}')
add('C_two_line_title', 'structure', 'T1_bare_img_caption', '3:4', 55, f'<h3>第一章　標題文字很長很長很長很長很長很長很長很長很長很長很長很長很長很長很長很長很長很長很長很長</h3>{fig("T1_bare_img_caption", i34, SHORT_CAP)}<p>{BODY}</p>')
t = need(80, 80, 'tiny'); add('C_tiny_image', 'structure', 'T3_bare_img_only', '1:1 80px', 0, f'<h3>第一章　標題文字</h3>{fig("T3_bare_img_only", t, "")}<p>{BODY}</p>', note='small natural size must stay untouched')
add('C_stacy_figure_blank_caption', 'structure', 'T4_figure_blank_figcaption', '3:4', 0, f'<h3>第一章　標題文字</h3>{fig("T4_figure_blank_figcaption", i34, "")}<p>{BODY}</p>')
big = need(2400, 3200, '3:4 big'); add('C_huge_natural_with_long_caption', 'structure', 'T1_bare_img_caption', '3:4 2400x3200', 700, f'<h3>第一章　標題文字</h3>{fig("T1_bare_img_caption", big, cap(700))}<p>{BODY}</p>')
add('D_caption_longer_than_page', 'documented-limit', 'T1_bare_img_caption', '3:4', 3000, f'<h3>第一章　標題文字</h3>{fig("T1_bare_img_caption", i34, cap(3000))}<p>{BODY}</p>', expect='documented_limit', note='caption text alone exceeds one page: no single-page layout exists; must degrade without clipping the image frame or overlapping text')
XH = '<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="zh-TW" xml:lang="zh-TW"><head><meta charset="utf-8"/><title>{t}</title><link rel="stylesheet" href="style.css"/></head><body><div class="sec">{b}</div></body></html>'
nav = '<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="zh-TW"><head><title>目錄</title></head><body><nav epub:type="toc"><ol>' + ''.join(f'<li><a href="{f}">{cid}</a></li>' for f, cid, _ in chapters) + '</ol></nav></body></html>'
manifest = '<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/><item id="css" href="style.css" media-type="text/css"/>' + ''.join(f'<item id="c{i}" href="{f}" media-type="application/xhtml+xml"/>' for i, (f, _, _) in enumerate(chapters)) + ''.join(f'<item id="i{i}" href="images/{n}" media-type="image/png"/>' for i, n in enumerate(sorted(images)))
opf = f'<?xml version="1.0" encoding="UTF-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="uid">urn:uuid:figure-stress-fixture-0001</dc:identifier><dc:title>Figure Stress Fixture</dc:title><dc:language>zh-TW</dc:language><meta property="dcterms:modified">2026-12-23T00:00:00Z</meta></metadata><manifest>{manifest}</manifest><spine page-progression-direction="rtl">' + ''.join(f'<itemref idref="c{i}"/>' for i in range(len(chapters))) + '</spine></package>'
out = sys.argv[1] if len(sys.argv) > 1 else 'figure-stress-fixture.epub'
with zipfile.ZipFile(out, 'w') as z:
    z.writestr(zipfile.ZipInfo('mimetype'), 'application/epub+zip', zipfile.ZIP_STORED)
    z.writestr('META-INF/container.xml', '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>', zipfile.ZIP_DEFLATED)
    z.writestr('OEBPS/content.opf', opf, zipfile.ZIP_DEFLATED); z.writestr('OEBPS/nav.xhtml', nav, zipfile.ZIP_DEFLATED); z.writestr('OEBPS/style.css', CSS, zipfile.ZIP_DEFLATED)
    for f, cid, b in chapters: z.writestr('OEBPS/' + f, XH.format(t=cid, b=b), zipfile.ZIP_DEFLATED)
    for n, d in images.items(): z.writestr('OEBPS/images/' + n, d, zipfile.ZIP_STORED)
json.dump(cases, open('CASES.json', 'w'), ensure_ascii=False, indent=1)
print(len(chapters), 'chapters,', len(images), 'images ->', out)
