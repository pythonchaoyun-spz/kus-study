# Figure harness (desktop Blink)

Run from this folder: `npm install`, then
`python3 extract.py ../../app/src/main/java/com/example/einkreader/ReaderHtml.kt ../../app/src/main/java/com/example/einkreader/ReaderHtml.kt`,
generate the fixture with `python3 make_stress_epub.py fixture/figure-stress-fixture.epub` (needs Pillow; writes CASES.json in the current folder, move it to `fixture/CASES.json`),
unzip the epub into `fx/` and copy `fixture/CASES.json` to `fx/CASES.json`, then
`FIX=1 node m.mjs`, `FIX=1 node fixture.mjs`, `FIX=1 MODE=grid node grid.mjs`, `FIX=1 node ext.mjs`.
JSON results land in `out/`. The fixture epub is not committed; CI generates it.

## Local baseline (Ku decision, 2026-12-26)

Environment: puppeteer-core 26.3.0, @sparticuz/chromium 158.0.1, Muse VM fonts.
G1 gate in this environment: matrix 28/28, fixture >= 57/68, grid 27/27, ext 6/12.
Known non-passes (11): C_two_figures, C_figure_mid_chapter, C_figure_at_end,
D_caption_longer_than_page (known limits), plus 7 bare-img long-caption cases
(B_T1_cap700_3x4/1x2/4x3, B_T1_cap1200_3x4/1x2/4x3, C_huge_natural_with_long_caption)
and the 6 yi_longcap ext cases. Claudia's original run measured fixture 64/68 and
ext 12/12 in her environment; the same harness (minimal b0/zoom/longcap diff only)
reproduces 57/68 here, so the gap is environmental, not a harness rewrite artefact.
