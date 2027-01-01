package com.example.einkreader

import org.json.JSONObject

/** Builds the HTML page loaded into the WebView: CSS, column/vertical pagination engine and JS bridge calls. */
object ReaderHtml {
    const val ORIGIN = "https://appassets.androidplatform.net"

    private val CSS = """
html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;background:#fff!important;color:#000!important;
 -webkit-user-select:none;user-select:none;-webkit-tap-highlight-color:transparent;-webkit-touch-callout:none;
 writing-mode:horizontal-tb!important}
*{scroll-behavior:auto!important;animation:none!important;transition:none!important}
#vp{position:absolute;overflow:hidden;background:#fff;clip-path:inset(0)}
#figHint{position:fixed;display:none;width:30px;text-align:center;color:#888;pointer-events:none;z-index:50;background:transparent}
#figHint svg{display:block;margin:0 auto}
#content{position:absolute;top:0;background:#fff;text-align:justify;line-break:strict;word-break:normal;overflow-wrap:break-word;orphans:2;widows:2}
#content,#content *{color:#000!important;background-color:transparent!important}
#content a{text-decoration:none}
#content a.nref{border-bottom:1px solid #000}
#content img,#content svg{max-width:var(--cw,var(--pw));max-height:var(--ph);object-fit:contain}
#content h1,#content h2,#content h3{break-after:avoid;font-weight:bold}
#content p,#content div,#content li,#content blockquote,#content section,#content article,#content figure{margin:0!important;padding:0!important;line-height:var(--lh,1.8)!important;font-size:var(--fs,22px)!important}
#content p{text-indent:2em!important}
#content p.eink-drop{text-indent:0!important;display:flow-root}
#content p.eink-drop+*{clear:inline-start}
/* Drop-cap, probe B (verified on BOOX, Chrome 146): float:inline-start
   spanning exactly 2 measured pitches, so following columns start below
   the cap. Inline-block only thickened one column and left the space
   under the cap empty (second line ran to its left). Book-marked
   span.dropcaps already floats inline-start in Ku's CSS: respect it,
   do not override its size/float. BUT the book rule is
   .vrtl span.dropcaps and CjkTextProcessor inserts only body.innerHTML,
   so a .vrtl class on <body> is stripped and that selector can never
   match (likewise if book CSS is set to 忽略). Build 27 regression:
   唐/安 stayed body size. So the app must supply the sizing itself:
   .eink-dropcap-book gets the same probe-B geometry as .eink-dropcap.
   Short first paragraph: without containment the float leaks into the
   next paragraph, which then wraps under/beside the cap instead of
   starting fresh. display:flow-root above makes p.eink-drop contain
   its float, so the paragraph's block size spans at least the cap's
   two pitches and the next paragraph starts in a new column
   (vertical) or below the cap (horizontal); clear:inline-start on
   the following sibling states the same for the immediate next block.
   A long first paragraph is unaffected: the float has already ended
   inside it. */
body.v .eink-dropcap,body.v .eink-dropcap-book{float:inline-start;width:calc(var(--pitch,39.6px)*2 - .5px);height:calc(var(--pitch,39.6px)*2);font-size:calc(var(--pitch,39.6px)*1.9)!important;line-height:1!important;text-align:center;text-indent:0!important;margin:0!important;padding:0!important}
body:not(.v) .eink-dropcap,body:not(.v) .eink-dropcap-book{float:left;font-size:calc(var(--fs,22px)*2.8)!important;line-height:1!important;text-indent:0!important;margin:.04em .12em 0 0}
#content span.dropcaps,#content span.dropcap{float:inline-start}
#content h1,#content h2,#content h3,#content h4{margin:0!important;padding:0!important;line-height:var(--lh,1.8)!important;text-indent:0}
#content figure,#content .hfig{break-inside:avoid;page-break-inside:avoid}
.tcy{text-combine-upright:all;-webkit-text-combine:horizontal;text-indent:0}
.eink-fn-tcy{text-combine-upright:all;-webkit-text-combine:horizontal;text-indent:0}
::highlight(tts){background-color:#8a8a8a;color:#000;text-decoration:none}
::highlight(dict){background-color:#000;color:#fff}
h1,h2,h3,h4{text-indent:0!important;margin-left:0!important}img.eink-cover{position:fixed!important;left:0!important;top:0!important;right:auto!important;bottom:auto!important;width:100vw!important;height:100vh!important;min-width:100vw!important;min-height:100vh!important;max-width:none!important;max-height:none!important;object-fit:cover!important;object-position:center!important;margin:0!important;padding:0!important;border:0!important;z-index:999!important;display:block!important;float:none!important;transform:none!important}
img.eink-cover-fallback{position:static!important;display:block;margin:0 auto;max-width:calc(var(--pw,100vw)*.96)!important;max-height:calc(var(--ph,100vh)*.96)!important;width:auto;height:auto;object-fit:contain}
body.v #content{writing-mode:vertical-rl;-webkit-writing-mode:vertical-rl;text-orientation:mixed;}
body.v #content img,body.v #content svg{max-width:var(--pw)!important;max-height:var(--ph)!important;display:block;margin:0 auto}
body.v #content img,body.v #content div[style*="float"]{float:none!important}
#content figure,#content .hfig,#content .hbox{box-sizing:border-box;max-width:100%}
#content figcaption,#content .caption,#content .eink-cap,#content .kai{font-family:'TW-Kai','EinkSerif',cursive!important}
#content figcaption{box-sizing:border-box;max-width:100%;white-space:normal;overflow-wrap:break-word;word-break:break-word;text-indent:0!important}
body.v .hfig,body.v figure{display:block;box-sizing:border-box;max-width:var(--pw);width:fit-content;text-align:center;text-indent:0;margin:0;float:none!important;break-inside:avoid;overflow:hidden}
body.v .hbox{display:inline-block;box-sizing:border-box;writing-mode:horizontal-tb!important;-webkit-writing-mode:horizontal-tb!important;
 text-orientation:mixed;text-align:center;text-indent:0;max-width:var(--pw);width:fit-content;max-height:var(--ph);vertical-align:top;margin:0;overflow:hidden;break-inside:avoid;page-break-inside:avoid}
body.v .hbox img,body.v .hfig img{display:block;margin:0 auto;max-width:100%!important;max-height:var(--ph)!important;width:auto;height:auto}
/* Unified figure+caption unit at the book's own size: only page-overflow
   prevention (max-width: page width, height auto). Caption wraps inside
   the same box and vPaginate treats the whole unit as one uncuttable
   interval, so caption can never split onto the next page. */
.eink-fig{display:inline-block;box-sizing:border-box;writing-mode:horizontal-tb!important;-webkit-writing-mode:horizontal-tb!important;
 text-orientation:mixed;text-align:center;text-indent:0;vertical-align:top;margin:0;max-width:var(--pw,100%);break-inside:avoid;overflow:hidden}
body.v .eink-fig{float:none!important;width:auto!important}
body.v .eink-fig img,.eink-fig img{display:block;margin:0 auto;width:auto!important;height:auto!important;max-width:100%!important;max-height:var(--ph)!important;object-fit:contain}
.eink-fig figcaption,.eink-fig .eink-cap{display:block;box-sizing:border-box;width:100%;writing-mode:horizontal-tb!important;
 text-indent:0!important;text-align:center;white-space:normal;overflow-wrap:break-word;word-break:break-word;
 font-size:.85em;line-height:1.5;margin:.35em 0 0}
/* Claude figure patch (Ku approved trial, rollback if fails): book
   .hltr.wrapper{float:left;width:100%} is an orthogonal horizontal block
   whose width:100% consumes the whole vertical flow -> single figure
   leaves huge blank, text pushed next page. Put wrapper back into
   vertical flow; children in horizontal .hbox whose width JS fixes by
   measurement to the image width, so caption wraps inside image width
   and cannot be cut. Uncuttable pagination item is .hbox, not wrapper. */
body.v .hltr.wrapper{float:none!important;display:block!important;width:auto!important;height:auto!important;
 max-width:none!important;writing-mode:vertical-rl!important;-webkit-writing-mode:vertical-rl!important;text-align:center;text-indent:0;margin:0}
body.v .hltr.wrapper .hbox{display:inline-block;writing-mode:horizontal-tb!important;-webkit-writing-mode:horizontal-tb!important;vertical-align:top;box-sizing:border-box;overflow:hidden}
body.v .hltr.wrapper img{display:block;margin:0 auto;float:none!important}
body.v .hltr.wrapper .caption{display:block;width:100%;box-sizing:border-box;text-indent:0!important;text-align:center;
 margin:.3em 0 0;overflow-wrap:anywhere;font-size:.85em!important;letter-spacing:normal!important;padding:0 .5em}
.eink-hidden-footnote{display:none!important}
/* Centred lone figure: xform widens #vp to the full page so the
   shifted figure+caption is not clipped, which would otherwise
   reveal next-page columns in the left blank. A thick white
   outline on the centred unit masks that peek; the page holds no
   text of its own, so nothing real is covered. */
#content .eink-centred{outline:400px solid #fff!important;background-color:#fff!important}
#content figure+p,#content .hbox+p,#content .wrapper+p{font-size:inherit!important}
body.v figure figcaption{writing-mode:horizontal-tb!important;-webkit-writing-mode:horizontal-tb!important}
body.v .hbox figcaption,body.v .hbox p,body.v .hbox div,#content figure+p,#content .hbox+p,#content .wrapper+p{font-size:inherit!important}
body.v figure figcaption{box-sizing:border-box;max-width:100%;writing-mode:horizontal-tb!important;text-indent:0!important;text-align:center;
 white-space:normal;overflow-wrap:break-word;word-break:break-word;font-size:.85em!important;letter-spacing:normal!important;padding:0 .5em;margin:.35em 0 0;float:none!important}
/* Figure fit (generic, vertical): width comes from --fig-w (set by fitFigureUnits), height follows the image
   ratio. No vh/vw, no book max-height: the budget already reserves title, caption and body columns. */
body.v #content [data-eink-fit]{width:var(--fig-w)!important;max-width:var(--fig-w)!important;text-align:center}
body.v #content [data-eink-fit] img{width:var(--fig-img-w,100%)!important;height:auto!important;max-width:100%!important;max-height:none!important;object-fit:contain}
"""

    // Pagination + bridge. CFG (settings) is injected before this script.
    private val JS = """
(function(){
var C=window.CFG,vp=document.getElementById('vp'),ct=document.getElementById('content');
var page=0,total=1,pw=0,ph=0,gap=0,stride=0,colw=0,nodes=[],ready=false,starts=[0],colEdges=[],pageWidths=[],hintPages={},boundaryIntervals=[],figCentres={};
var lastHl=null,searchHl=null,coverImg=null;
function normalizeBrackets(){var w=document.createTreeWalker(ct,NodeFilter.SHOW_TEXT);var n;while(n=w.nextNode()){if(n.nodeValue.indexOf('\uFE5D')>=0||n.nodeValue.indexOf('\uFE5E')>=0)n.nodeValue=n.nodeValue.replace(/\uFE5D/g,'\u3014').replace(/\uFE5E/g,'\u3015')}}
// Footnote markers: the book's marker text is rendered AS WRITTEN (①..㊿, "[51]",
// "註1", ...) and is never renumbered from an id or href (build 80 turned an
// empty marker into "[0]"). Only two things are touched:
//  1. vertical mode: a bracketed marker "[n]" (<= TCY_MAX_CHARS) becomes ONE
//     horizontal tate-chu-yoko unit (.eink-fn-tcy);
//  2. a note reference that shows NOTHING at all (no text, no <img>/<svg>, no
//     CSS ::before/::after content) gets a constant, unnumbered mark so the
//     tap target stays visible. The mark carries no number.
var TCY_MAX_CHARS=4,FN_BRACKETED=/^\[\d{1,4}\]$/,FN_FALLBACK_MARK='\u203B';
function hasGeneratedMarker(a){return ['::before','::after'].some(function(p){
 var c=getComputedStyle(a,p).content;return !!c&&c!=='none'&&c!=='normal'&&c!=='""'&&c!=="''";});}
function setFootnoteLabel(a,label){a.textContent='';
 if(C.vertical&&label.length<=TCY_MAX_CHARS){var g=document.createElement('span');g.className='eink-fn-tcy';g.textContent=label;a.appendChild(g);}
 else a.appendChild(document.createTextNode(label));}
function fixFootnoteMarkers(){document.querySelectorAll('a[href*="#"]').forEach(function(a){
 if(a.querySelector('img,svg'))return;
 var t=a.textContent.trim();
 if(t){if(C.vertical&&FN_BRACKETED.test(t))setFootnoteLabel(a,t);return;}
 if(hasGeneratedMarker(a)||!isNote(a))return;
 setFootnoteLabel(a,FN_FALLBACK_MARK);})}
function collect(){nodes=[];var w=document.createTreeWalker(ct,NodeFilter.SHOW_TEXT,{acceptNode:function(n){var t=n.parentNode.nodeName;if(t==='SCRIPT'||t==='STYLE')return NodeFilter.FILTER_REJECT;if(n.parentElement&&n.parentElement.closest&&n.parentElement.closest('.eink-hidden-footnote'))return NodeFilter.FILTER_REJECT;return NodeFilter.FILTER_ACCEPT}});var n;while(n=w.nextNode())nodes.push(n)}
function layout(){
 var W=window.innerWidth,H=window.innerHeight,m=C.margin,fs=C.fontPx,pitch=fs*C.lineHeight;
 document.body.classList.toggle('v',C.vertical);
 ct.style.fontSize=fs+'px';ct.style.lineHeight=C.lineHeight;ct.style.setProperty('--lh',C.lineHeight);ct.style.setProperty('--fs',fs+'px');ct.style.setProperty('--pitch',pitch+'px');ct.style.letterSpacing=C.letterSpacing+'em';
 pw=W-2*m;ph=H-2*m;
 if(C.vertical){ph=Math.floor(ph/fs)*fs;gap=0;stride=pw;}
 else{gap=Math.max(24,m);if(C.twoColumn){/* two cols fill pw */}stride=pw+gap;}
 vp.style.left=Math.round((W-pw)/2)+'px';vp.style.top=Math.round((H-ph)/2)+'px';vp.style.width=pw+'px';vp.style.height=ph+'px';
 ct.style.width=pw+'px';ct.style.height=ph+'px';
 ct.style.setProperty('--pw',pw+'px');ct.style.setProperty('--ph',ph+'px');
 if(C.vertical){ct.style.right='0';ct.style.left='auto';ct.style.columnCount='auto';ct.style.columnWidth='auto';ct.style.columnGap='normal';ct.style.removeProperty('--cw');}
 else{var cols=C.twoColumn?2:1;colw=(pw-gap*(cols-1))/cols;ct.style.left='0';ct.style.right='auto';
  // MUST stay count:auto + explicit width. A fixed column-count with a definite
  // height does NOT create overflow columns: Blink balances/clips the whole chapter
  // into exactly `cols` columns, so #content scrollWidth stays ~pw, total computes
  // as 1 page, and everything past the first screen is invisible inside
  // #vp{overflow:hidden}. That is the 切橫排白屏 bug: the restored page after a
  // direction change was a clipped column with nothing in the viewport.
  // Width-driven columns overflow instead, and because
  // cols*(colw+gap) === pw+gap === stride, CSS column j lands on page
  // floor(j/cols) with no drift, so page pairs stay aligned.
  ct.style.columnCount='auto';ct.style.columnWidth=colw+'px';ct.style.columnGap=gap+'px';ct.style.columnFill='auto';
  ct.style.setProperty('--cw',colw+'px');}
 ct.style.transform='translateX(0px)';var _h=document.getElementById('figHint');if(_h)_h.style.display='none';
 if(C.vertical){resetFigureFit();sizeFigureHboxes();fitFigureUnits();vPaginate();shrinkFigureOverflow();}
 else{adjustFigures();var sw=ct.scrollWidth;total=Math.max(1,Math.ceil((sw+gap)/stride-0.02));}
 if(coverImg)sizeCover(coverImg);
 if(searchHl)applyHl(searchHl[0],searchHl[1],false,true);else if(lastHl)applyHl(lastHl[0],lastHl[1],false);
 try{Bridge.onDebug(window.dbg());}catch(e){}
}
function vPaginate(){
 // Measured page breaks with VARIABLE page width: starts are strictly
 // monotonic and each page shows exactly [starts[p], starts[p+1]) via a
 // narrowed #vp, so consecutive pages can never overlap/repeat columns.
 // A figure that does not fit the remaining page moves whole to the next
 // page; the blank left behind gets a picture icon hint (hintPages).
 var pitch=C.fontPx*C.lineHeight,R=ct.getBoundingClientRect().right,rg=document.createRange(),it=[];
 colEdges=[];hintPages={};
 // Figure centring is a visual transform applied AFTER pagination;
 // always clear it before measuring so intervals stay truthful.
 figCentres={};ct.querySelectorAll('.eink-centred').forEach(function(el){
  el.style.transform='';el.classList.remove('eink-centred');});
 nodes.forEach(function(n){
  if(!n.nodeValue.trim()||/^(RT|RP)$/.test(n.parentNode.nodeName))return;
  if(n.parentElement&&n.parentElement.closest&&n.parentElement.closest('.eink-fig,.hbox'))return; // caption bound to figure unit
  rg.selectNodeContents(n);
  Array.prototype.forEach.call(rg.getClientRects(),function(r){
   if(r.width<1)return;
   var c=R-(r.left+r.right)/2,h=Math.max(pitch,r.width)/2;
   it.push({s:c-h,e:c+h});colEdges.push(Math.round((R-r.right)*10)/10);});});
 ct.querySelectorAll('img,svg,.hbox,figure,.hfig,.eink-fig,.eink-dropcap,.eink-dropcap-book').forEach(function(el){
  if(el.closest&&el.closest('.eink-fig,.hbox')&&!el.classList.contains('eink-fig')&&!el.classList.contains('hbox'))return; // inner parts: unit interval only
  if(el.closest&&el.closest('.eink-hidden-footnote'))return;
  // Drop-cap column is wider than pitch: measure the box itself so a page
  // cut never slices through it (not fig:true -- no figure hint).
  var r=el.getBoundingClientRect();if(r.width>0)it.push({s:R-r.right,e:R-r.left,fig:!(el.classList.contains('eink-dropcap')||el.classList.contains('eink-dropcap-book')),el:el,top:r.top-ct.getBoundingClientRect().top,h:r.height});});
 colEdges=Array.from(new Set(colEdges)).sort(function(a,b){return a-b});
 if(document.querySelector('img.eink-cover')){starts=[0];pageWidths=[pw];total=1;hintPages={};return;}
 if(!it.length){starts=[0];pageWidths=[pw];total=1;return;}
 it.sort(function(a,b){return a.s-b.s});
 var maxE=0;for(var i=0;i<it.length;i++)if(it[i].e>maxE)maxE=it[i].e;
 var B=0;starts=[0];
 while(B+pw<maxE-1){
  var Bn=B+pw,cut=null;
  // ONE cut adjustment only (build 64, 白痴 p5 blank): text intervals
  // are expanded to pitch width around the glyph centre, and some
  // rects sit on a grid offset by ~7.9px (colRightEdges 990.5/998.4),
  // so neighbouring expanded intervals overlap. Re-searching after
  // moving Bn to the crossing interval's start finds the offset
  // neighbour crossing the new Bn, moves again, and walks the cut
  // back column by column (pageWidths 790.8/830.4 = 2-3 columns
  // eaten, blank at the page foot/left). The glyph boxes themselves
  // (22px in a 39.6 pitch) do not overlap, so one move puts the
  // crossing column whole on the next page with nothing sliced.
  {cut=null;
   // Measured boat-page cut (Ku debug fs24: pw912, starts
   // 0/151.2/1063.2): the figure unit starts at the page start
   // (151.2) and the old search took the FIRST interval crossing
   // Bn -- that page-start unit -- then hard-cut at B+pw,
   // discarding the text column crossing Bn (figure 768 + 144
   // left = 3 whole columns + a sliced 4th at 22-24/30sp).
   // A page-start interval is already on this page and cannot
   // move the boundary; skip it and keep searching so the
   // crossing text column moves Bn to its own start. One
   // change only: intervals, tolerances and geometry untouched
   // (the multi-change pagination batch blanked every book).
   for(var k=0;k<it.length;k++){var q=it[k];if(q.s>=Bn-2)break;
    if(q.s<=B+pitch*.5)continue;
    if(q.e>Bn+2){cut=q;break;}}
   if(cut)Bn=cut.s;}
  if(Bn<=B)Bn=B+pw; // absolute monotonicity guard
  starts.push(Bn);B=Bn;}
 total=starts.length;
 // Hint derivation (post-hoc): the old in-loop test lost the figure flag
 // whenever the final cut landed on a text column before the figure, so
 // the blank showed but the hint never did. Instead: any page whose
 // usable width fell short by >1.2 pitches AND whose next page begins
 // with (or near) a figure gets the hint on the blank page.
 hintPages={};
 var figStarts=it.filter(function(q){return q.fig}).map(function(q){return q.s});
 for(var hp=0;hp+1<starts.length;hp++){
  var blankHp=(starts[hp]+pw)-starts[hp+1];
  if(blankHp<=pitch*1.2)continue;
  for(var fi=0;fi<figStarts.length;fi++){
   if(figStarts[fi]>=starts[hp+1]-pitch&&figStarts[fi]<starts[hp+1]+pw){hintPages[hp]=true;break;}}}
 pageWidths=[];
 for(var j=0;j<starts.length;j++)pageWidths.push(j+1<starts.length?Math.min(pw,starts[j+1]-starts[j]):pw);
 // Figure+caption centring (Ku: boat figure alone on a page with
 // large blank looks odd unless centred). ONLY a page with exactly
 // one figure interval and NO text intervals: text-flow pages are
 // untouched, and starts/pageWidths (pagination) never change --
 // xform() applies a visual translate to the figure unit alone.
 figCentres={};
 for(var cp=0;cp<starts.length;cp++){
  var cEnd=cp+1<starts.length?starts[cp+1]:Infinity;
  var figs=it.filter(function(q){return q.fig&&q.el&&q.s>=starts[cp]-2&&q.s<cEnd;});
  var texts=it.filter(function(q){return !q.fig&&q.s>=starts[cp]-2&&q.s<cEnd;});
  if(figs.length!==1||texts.length)continue;
  var fq=figs[0],fw=fq.e-fq.s;
  if(pw-fw<=pitch&&ph-fq.h<=C.fontPx*2)continue; // no large blank
  // Content coords: s = distance from right edge, larger = lefter.
  // Shift figure centre to page centre; screen dx is the negation.
  // Page centre uses FULL pw, never pageWidths[cp]: on Ku's boat
  // page that variable width was 754.34 (< figure 769), giving
  // dx=+7 and leaving the figure stuck right, blank column left.
  // Full pw 912 gives dx=-72, ~71.5px each side (ReaderRules
  // .figureCentreDx mirrors this and is unit-tested on her numbers).
  var shift=(starts[cp]+pw/2)-(fq.s+fw/2);
  var dy=Math.round((ph-fq.h)/2-fq.top);
  figCentres[cp]={el:fq.el,dx:Math.round(-shift),dy:dy};}
 // Read-only probe for Ku's debug screenshot: intervals crossing a
 // page boundary (should be none for text columns after the fix;
 // a page-start figure unit may still cross). No layout effect.
 boundaryIntervals=[];
 for(var bi=1;bi<starts.length&&boundaryIntervals.length<12;bi++)
  for(var bk=0;bk<it.length;bk++){var bq=it[bk];
   if(bq.s<starts[bi]-2&&bq.e>starts[bi]+2)
    boundaryIntervals.push({at:Math.round(starts[bi]*10)/10,
     s:Math.round(bq.s*10)/10,e:Math.round(bq.e*10)/10,fig:!!bq.fig});}
}

var dropProbeCache=null;
function dropCapProbe(){
 // One-time measured probe (Claude second opinion, Ku approved): does this
 // WebView wrap text under a vertical drop cap via initial-letter (A) or
 // float:inline-start (B)? No strategy is applied to the book yet; results
 // only go to dbg() for the debug overlay. Pass = first glyph of column 2
 // top >= cap bottom - 1px. Column 3 top also reported raw.
 if(dropProbeCache)return dropProbeCache;
 var ua=navigator.userAgent||'',m=ua.match(/Chrome\/([0-9.]+)/);
 var out={ua:ua,chrome:m?m[1]:null,
  supportsInitialLetter:!!(window.CSS&&CSS.supports&&CSS.supports('initial-letter','2')),
  supportsFloatInlineStart:!!(window.CSS&&CSS.supports&&CSS.supports('float','inline-start'))};
 var fs=C.fontPx,pitch=fs*C.lineHeight;
 var txt='安史之亂後帝國勉強支撐宦官專權朝臣內訌胡人添堵藩鎮割據唐帝國勉力維持局面動盪不安人心惶惶';
 function trial(name,capCss){
  try{
   var host=document.createElement('div');
   host.style.cssText='position:fixed;left:-9999px;top:0;visibility:hidden;'
    +'writing-mode:vertical-rl;-webkit-writing-mode:vertical-rl;'
    +'height:'+(fs*14)+'px;width:'+(pitch*8)+'px;'
    +'font-size:'+fs+'px;line-height:'+C.lineHeight+';text-align:justify;';
   var para=document.createElement('p');
   para.style.cssText='margin:0;padding:0;text-indent:0;';
   var cap=document.createElement('span');cap.textContent=txt.charAt(0);
   cap.style.cssText=capCss;
   para.appendChild(cap);
   var rest=document.createTextNode(txt.slice(1));
   para.appendChild(rest);host.appendChild(para);document.body.appendChild(host);
   var capR=cap.getBoundingClientRect();
   var rg=document.createRange(),cols={};
   for(var i=0;i<rest.nodeValue.length;i++){
    rg.setStart(rest,i);rg.setEnd(rest,i+1);
    var rs=rg.getClientRects();if(!rs.length)continue;var r=rs[0];
    var key=Math.round(r.left/4)*4; // cluster glyphs into columns by x
    if(!cols[key])cols[key]={left:r.left,right:r.right,firstTop:r.top,firstCh:rest.nodeValue.charAt(i)};
    else if(r.top<cols[key].firstTop){cols[key].firstTop=r.top;cols[key].firstCh=rest.nodeValue.charAt(i);}}
   document.body.removeChild(host);
   // Columns run right-to-left: sort by left descending. Column 1 holds
   // text under the cap; column 2 is the next one to its left.
   var arr=Object.keys(cols).map(function(k){return cols[k];})
    .sort(function(a,b){return b.left-a.left;});
   function col(n){return arr[n-1]?{firstCh:arr[n-1].firstCh,
    top:Math.round(arr[n-1].firstTop*10)/10,
    topMinusCapBottom:Math.round((arr[n-1].firstTop-capR.bottom)*10)/10}:null;}
   var c2=col(2);
   return{strategy:name,cap:{width:Math.round(capR.width*10)/10,
     height:Math.round(capR.height*10)/10,bottom:Math.round(capR.bottom*10)/10},
    pitch:Math.round(pitch*10)/10,columns:arr.length,
    col1:col(1),col2:c2,col3:col(3),
    pass:!!(c2&&c2.top>=capR.bottom-1)};
  }catch(e){return{strategy:name,error:String(e&&e.message||e),pass:false};}}
 out.A_initialLetter=trial('initial-letter:2','initial-letter:2;');
 out.B_floatInlineStart=trial('float:inline-start',
  'float:inline-start;width:'+(pitch*2-0.5)+'px;height:'+(pitch*2)+'px;'
  +'font-size:'+(pitch*1.9)+'px;line-height:1;text-align:center;text-indent:0;');
 out.verdict=out.A_initialLetter.pass?'A':(out.B_floatInlineStart.pass?'B':'neither');
 dropProbeCache=out;return out;}
window.dbg=function(){
 function rect(el){var r=el.getBoundingClientRect();return{left:r.left,top:r.top,right:r.right,bottom:r.bottom,width:r.width,height:r.height};}
 var p=ct.querySelector('p'),edges=colEdges.slice(0,15),diffs=[];
 for(var i=1;i<edges.length;i++)diffs.push(Math.round((edges[i]-edges[i-1])*10)/10);
 return JSON.stringify({probe:window.__probe||null,dpr:window.devicePixelRatio,innerWidth:window.innerWidth,innerHeight:window.innerHeight,
  build:"79",
  vp:rect(vp),ct:rect(ct),pw:pw,ph:ph,stride:stride,fs:C.fontPx,
  lineHeight:p?getComputedStyle(p).lineHeight:null,
  colRightEdges:edges,colDiffs:diffs,scrollWidth:ct.scrollWidth,
  startsLen:starts.length,startsHead:starts.slice(0,15),page:page,total:total,vertical:!!C.vertical,hintPages:Object.keys(hintPages),pageWidths:pageWidths.slice(0,15),probeEls:pageWidths.map(function(w,i){return i+":"+w}).filter(function(s,i){return pageWidths[i]<pw}).concat([].slice.call(ct.querySelectorAll("img,figure,div,p")).filter(function(e){var r=e.getBoundingClientRect();return Math.abs(r.width-pw)>40}).slice(0,20).map(function(e){var r=e.getBoundingClientRect();return e.tagName+"."+(e.className||"")+"#"+(e.id||"")+" "+Math.round(r.width)+"x"+Math.round(r.height)+"@"+Math.round(r.left)+","+Math.round(r.top)})),boundaryIntervals:boundaryIntervals,figCentred:Object.keys(figCentres),
  figCentreShift:Object.keys(figCentres).map(function(k){return{page:+k,dx:figCentres[k].dx,dy:figCentres[k].dy};}),
  dropcap:(function(){var d=ct.querySelector('.eink-dropcap,.eink-dropcap-book');return d?{ch:d.textContent,fontSize:getComputedStyle(d).fontSize,rect:rect(d)}:null;})(),
  // Drop-cap grid measurement (read-only, Ku 2026-12-16): cap box
  // vs column grid after a figure. No layout effect; decides the
  // general fix from numbers instead of guessing.
  dropGrid:(function(){var pitch=C.fontPx*C.lineHeight,cr=ct.getBoundingClientRect();
   var caps=[];ct.querySelectorAll('.eink-dropcap,.eink-dropcap-book').forEach(function(d){
    var r=d.getBoundingClientRect(),cs=getComputedStyle(d),para=d.closest('p');
    var pr=para?para.getBoundingClientRect():null;
    caps.push({ch:d.textContent,book:d.classList.contains('eink-dropcap-book'),
     s:Math.round((cr.right-r.right)*10)/10,e:Math.round((cr.right-r.left)*10)/10,
     w:Math.round(r.width*10)/10,h:Math.round(r.height*10)/10,
     paraS:pr?Math.round((cr.right-pr.right)*10)/10:null,
     paraE:pr?Math.round((cr.right-pr.left)*10)/10:null,
     computed:{width:cs.width,height:cs.height,marginLeft:cs.marginLeft,
      marginRight:cs.marginRight,paddingLeft:cs.paddingLeft,
      paddingRight:cs.paddingRight,fontSize:cs.fontSize,float:cs.cssFloat}});});
   var figs=[];ct.querySelectorAll('img,figure,.eink-fig,.hbox,.hfig').forEach(function(el){
    var r=el.getBoundingClientRect();if(r.width>0)figs.push({cls:el.className,
     s:Math.round((cr.right-r.right)*10)/10,e:Math.round((cr.right-r.left)*10)/10,
     w:Math.round(r.width*10)/10,h:Math.round(r.height*10)/10});});
   return{mode:{vertical:!!C.vertical,twoColumn:!!C.twoColumn,pw:pw,ph:ph,
     pitch:Math.round(pitch*10)/10,fs:C.fontPx},
    startsModPitch:starts.slice(0,15).map(function(x){
     return Math.round((x%pitch)*10)/10;}),
    caps:caps.slice(0,4),figures:figs.slice(0,8)};})(),
  dropCapProbe:dropCapProbe()});
};
function adjustFigures(){
 if(C.vertical)return; // vertical: images are uncuttable columns in vPaginate
 var figs=ct.querySelectorAll('.hfig');
 for(var i=0;i<figs.length;i++){figs[i].style.marginRight='';figs[i].style.marginTop='';}
 for(var pass=0;pass<3;pass++){
  var cr=ct.getBoundingClientRect(),moved=false;
  for(var k=0;k<figs.length;k++){var el=figs[k],r=el.getBoundingClientRect();
   {var cs=(pw+gap)/(C.twoColumn?2:1),st2=r.left-cr.left,en2=r.right-cr.left;
    if(en2-st2<cs&&Math.floor(st2/cs)!==Math.floor((en2-1)/cs)){
     el.style.marginTop=((parseFloat(el.style.marginTop)||0)+ph)+'px';moved=true;}}}
  if(!moved)break;}}
function xform(p){
 if(!C.vertical){ct.style.transform='translate('+(-p*stride)+'px,'+(window.__hlDy||0)+'px)';
  var _hh=document.getElementById('figHint');if(_hh)_hh.style.display='none';return;}
 p=Math.max(0,Math.min(starts.length-1,p));
 var w=pageWidths[p]||pw,baseLeft=Math.round((window.innerWidth-pw)/2),blank=pw-w;
 // Centred lone-figure page: vp stays FULL page width, else the
 // left-shifted figure+caption is clipped by the shrunken vp.
 // Next-page peek into the blank is masked by .eink-centred's
 // white outline (see CSS); pagination starts/pageWidths unchanged.
 if(figCentres[p]){vp.style.width=pw+'px';vp.style.left=baseLeft+'px';}
 else{vp.style.width=w+'px';vp.style.left=(baseLeft+blank)+'px';}
 ct.style.transform='translateX('+(starts[p]||0)+'px)';
 ct.querySelectorAll('.eink-centred').forEach(function(el){
  el.style.transform='';el.classList.remove('eink-centred');});
 var fc=figCentres[p];
 if(fc&&fc.el){fc.el.classList.add('eink-centred');
  fc.el.style.transform='translate('+fc.dx+'px,'+fc.dy+'px)';}
 var hint=document.getElementById('figHint');
 if(hint){
  // Icon must sit wholly inside the blank, never over the
  // figure (Ku: 蛙女神 page icon overlapped the centred figure
  // edge when blank was narrow). Blank < icon+margin -> hide.
  if(hintPages[p]&&!figCentres[p]&&blank>=44){
   hint.style.display='block';
   hint.style.left=Math.round(baseLeft+Math.max(2,(blank-30)/2))+'px';
   hint.style.top=Math.round(window.innerHeight/2-24)+'px';
  }else hint.style.display='none';}
}
function pageAtX(x){var cr=ct.getBoundingClientRect();
 // Vertical: starts[] are distances from #content's UNtransformed right
 // edge (vPaginate measures with transform reset). xform() shifts content
 // by +starts[page], so cr.right already includes that shift and the
 // distance of a screen point x from the original right edge is simply
 // cr.right-x. Subtracting starts[page] again (old code) underestimated
 // d by a whole page offset on every page>0: firstOffsetOnPage saved a
 // wrong progress offset, relayout/gotoOffset and TTS highlight landed
 // on a random earlier page -- Ku's tap-previous random jump.
 if(C.vertical){var d=cr.right-x,p=0;
  for(var i=0;i<starts.length;i++){if(starts[i]<=d)p=i;else break;}
  return Math.max(0,Math.min(total-1,p));}
 return Math.max(0,Math.min(total-1,Math.floor((x-cr.left)/stride)));}
function rectAt(n,i){var r=document.createRange();var len=n.nodeValue.length;for(var k=i;k<Math.min(len,i+6);k++){r.setStart(n,k);r.setEnd(n,k+1);var rs=r.getClientRects();if(rs.length)return rs[0];}return null;}
function cx(r){return(r.left+r.right)/2}
function pageOfRect(r){return pageAtX(cx(r))}
function firstOffsetOnPage(p){
 // Page 0 starts at offset 0 by definition. The old search returned
 // the first TEXT offset on/after the page: on an image-only chapter
 // (卅三劍客圖: 34 image paragraphs, only nbsp text) that is the
 // first paragraph AFTER all the images, so the image-load relayout
 // gotoOffset() jumped straight past every image page (build 64).
 if(p<=0)return 0;
 var off=0;
 for(var a=0;a<nodes.length;a++){var n=nodes[a],len=n.nodeValue.length;
  if(len){var lr=null;for(var k=len-1;k>=Math.max(0,len-6)&&!lr;k--)lr=rectAt(n,k);
   if(lr&&pageOfRect(lr)>=p){var lo=0,hi=len-1;
    while(lo<hi){var mid=(lo+hi)>>1,r=rectAt(n,mid);if(r&&pageOfRect(r)>=p)hi=mid;else lo=mid+1;}
    // No text actually ON page p (image-only page): report -1 so
    // callers preserve the page number instead of jumping to the
    // next text after the images.
    var cr=rectAt(n,lo);
    return (cr&&pageOfRect(cr)===p)?off+lo:-1;}}
  off+=len;}
 return -1;}
var OFFSET_END=${PAGE_OFFSET_END};
// Exclusive end of page p's text span: the first text offset of the next
// page that has text (image-only pages report -1 and are skipped), or
// OFFSET_END when no later page has text. Together with firstOffsetOnPage
// this gives the exact [start,end) span the bookmark check needs.
function endOffsetOnPage(p){for(var q=p+1;q<total;q++){var o=firstOffsetOnPage(q);if(o>=0)return o;}return OFFSET_END;}
function setPage(p,byUser){page=Math.max(0,Math.min(total-1,p));xform(page);
 try{Bridge.onPage(page,total,firstOffsetOnPage(page),endOffsetOnPage(page),!!byUser);}catch(e){}}
function turn(d){searchHl=null;document.querySelectorAll('.eink-hl-box').forEach(function(b){b.remove();});var np=page+d;if(np<0){Bridge.onEdge(-1);return}if(np>=total){Bridge.onEdge(1);return}setPage(np,true);}
function gotoOffset(o){if(o<=0){setPage(0,false);return;}
 var off=0;for(var a=0;a<nodes.length;a++){var n=nodes[a],len=n.nodeValue.length;
 if(o<off+len){var r=rectAt(n,Math.max(0,o-off));if(r){setPage(pageOfRect(r),false);return}break}off+=len}setPage(0,false);}
function findAnchorOffset(id){var tx=ct.textContent||'';var at=tx.indexOf(id);if(at>=0)return at;
 // Build 68 root cause (搜两个小傢跳章首): preview snippet comes from
 // Jsoup text() (whitespace normalised) but ct.textContent keeps raw
 // newlines/indent, so indexOf(snippet) failed and gotoAnchor fell
 // back to setPage(0). Whitespace-insensitive search with index map.
 var map=[],norm='';for(var i=0;i<tx.length;i++){if(!/\s/.test(tx[i])){map.push(i);norm+=tx[i];}}
 var nid=id.replace(/\s+/g,'');var k=norm.indexOf(nid);
 if(k<0){for(var L=Math.min(nid.length,20);L>=4&&k<0;L-=2)k=norm.indexOf(nid.slice(0,L));}
 return k>=0?map[k]:-1;}
function centerHit(at,len){var r=rangeFor(at,at+Math.max(1,len));if(!r)return;
 var rects=r.getClientRects();if(!rects.length)return;var rc=rects[0];
 if(C.vertical){var hitS=ct.getBoundingClientRect().right-(rc.left+rc.right)/2; // cr.right already includes xform shift (pageAtX invariant)var pg=0;
  for(var i=0;i<starts.length;i++){if(starts[i]<=hitS)pg=i;}
  var delta=Math.round(hitS-(starts[pg]+pw/2));
  if(delta){starts=starts.map(function(x){return x+delta;});
   pageWidths=starts.map(function(x,j){return j+1<starts.length?Math.min(pw,starts[j+1]-x):pw;});
   total=starts.length;}
  setPage(pg,false);}
 else{var dy=Math.round(window.innerHeight/2-(rc.top+rc.bottom)/2);
  window.__hlDy=dy;setPage(pageOfRect(rc),false);}}
function gotoNormOffset(normOff,hl){
 // Map normalized (non-whitespace) offset to nodes coordinate:
 // nodes excludes script/style/hidden-footnote, same text the
 // reader sees; script conversion does not move positions.
 var count=0,at=-1;
 for(var a=0;a<nodes.length&&at<0;a++){var tx=nodes[a].nodeValue;
  for(var i=0;i<tx.length;i++){if(!/\s/.test(tx[i])){if(count===normOff){at=0;for(var b=0;b<a;b++)at+=nodes[b].nodeValue.length;at+=i;break;}count++;}}}
 var totalNonWs=0,normText='';
 nodes.forEach(function(n){for(var i=0;i<n.nodeValue.length;i++)if(!/\s/.test(n.nodeValue[i])){totalNonWs++;normText+=n.nodeValue[i];}});
 var boxed='';if(at>=0){var rr=rangeFor(at,at+(hl>0?hl:4));boxed=rr?rr.toString():'';}
 var previewNorm=((C.restore&&C.restore.anchor)||'').replace(/\s+/g,'');
 window.__probe={searchNormOff:normOff,nodesTotalNonWs:totalNonWs,boxed:boxed,
  jsPreviewNormOff:previewNorm?normText.indexOf(previewNorm.slice(0,hl>0?hl:4)):-1,at:at};
 try{Bridge.onDebug(window.dbg());}catch(e){}
 if(at<0){setPage(0,false);return;}
 gotoOffset(at);centerHit(at,hl>0?hl:4);
 searchHl=[at,at+(hl>0?hl:4)];try{applyHl(at,at+(hl>0?hl:4),false,true)}catch(e){}}
function gotoAnchor(id){var el=document.getElementById(id)||document.getElementsByName(id)[0];if(!el){var at=findAnchorOffset(id);if(at>=0){var hl=(C.restore&&C.restore.highlightLength>0)?C.restore.highlightLength:Math.min(id.length,20);gotoOffset(at);centerHit(at,hl);try{applyHl(at,at+hl,false,true)}catch(e){}return}setPage(0,false);return}
 var r=el.getClientRects()[0]||el.getBoundingClientRect();setPage(pageAtX(C.vertical?r.right-1:r.left+1),false);}
function rangeFor(s,e){var off=0,sn,so,en,eo;
 for(var a=0;a<nodes.length;a++){var n=nodes[a],len=n.nodeValue.length;
  if(sn===undefined&&s<off+len){sn=n;so=s-off}
  if(sn!==undefined&&e<=off+len){en=n;eo=e-off;break}
  off+=len}
 if(sn===undefined)return null;if(en===undefined){en=nodes[nodes.length-1];eo=en.nodeValue.length}
 var r=document.createRange();r.setStart(sn,so);r.setEnd(en,Math.max(eo,0));return r;}
function drawHlBoxes(r){return;document.querySelectorAll('.eink-hl-box').forEach(function(b){b.remove();});
 // Grey fill (::highlight) + black box around exact term only,
 // overlay divs so layout never moves (build 68).
 Array.prototype.forEach.call(r.getClientRects(),function(rc){
  if(rc.width<1)return;var b=document.createElement('div');b.className='eink-hl-box';
  b.style.cssText='position:fixed;pointer-events:none;border:2px solid #000;z-index:50;left:'+(rc.left-1)+'px;top:'+(rc.top-1)+'px;width:'+(rc.width)+'px;height:'+(rc.height)+'px';
  document.body.appendChild(b);});}
function applyHl(s,e,jump,box){
 var r=rangeFor(s,e);if(!r)return false;if(box)drawHlBoxes(r);else document.querySelectorAll('.eink-hl-box').forEach(function(b){b.remove();});
 if(window.CSS&&CSS.highlights&&window.Highlight){
  // Force repaint: some WebViews (BOOX) keep showing the old Highlight
  // when the same name is simply re-set, e.g. after an Edge disconnect
  // the voice moved on but the grey block stayed put. Delete first.
  try{CSS.highlights.delete('tts');}catch(err){}
  CSS.highlights.set('tts',new Highlight(r));}
 if(jump){
  var rects=r.getClientRects(),rc=null;
  // Sentence may span a page break: use the first rect on/after the
  // current page so we never jump back to the previous page.
  for(var i=0;i<rects.length;i++){if(pageOfRect(rects[i])>=page){rc=rects[i];break;}}
  if(!rc&&rects.length)rc=rects[rects.length-1];
  if(rc){var p=pageOfRect(rc);if(p!==page)setPage(p,false);}}
 return true;}
function highlight(s,e){lastHl=[s,e];applyHl(s,e,true);}
// After a TTS disconnect/reconnect the native side can call this (or just
// highlight() again) to force the grey block back onto the spoken sentence.
function resyncHighlight(s,e){if(typeof s==='number'&&typeof e==='number')lastHl=[s,e];
 if(lastHl)applyHl(lastHl[0],lastHl[1],true);}
function clearHl(){lastHl=null;document.querySelectorAll('.eink-hl-box').forEach(function(b){b.remove();});if(window.CSS&&CSS.highlights){try{CSS.highlights.delete('tts');}catch(e){}}}
var NOTE_RE=/^[\[\(（［【]?\s*\d{1,3}\s*[\]\)）］】]?$|^[\u2460-\u2473\u24EA\u3251-\u325F\u32B1-\u32BF\u2776-\u277F]$|^[註注]\s*\d+$|^\*+$/;
function isNote(a){var t=(a.getAttribute('epub:type')||'')+' '+(a.getAttribute('role')||'')+' '+(a.className||'');
 if(/noteref|doc-noteref/.test(t))return true;var h=a.getAttribute('href')||'';if(h.indexOf('#')<0)return false;
 if(NOTE_RE.test((a.textContent||'').trim()))return true;
 // Bi-directional anchor fallback (build 65): no aside/noteref markup,
 // but the target links back to this marker's id (or the target is
 // itself marked footnote/doc-footnote).
 try{var id=decodeURIComponent(h.slice(h.indexOf('#')+1)),el=id&&document.getElementById(id);
  if(el){var et=(el.getAttribute('epub:type')||'')+' '+(el.getAttribute('role')||'');
   if(/footnote|doc-footnote/.test(et))return true;
   var mid=a.id||a.getAttribute('name');
   if(mid){var backs=el.querySelectorAll('a[href]');
    for(var i=0;i<backs.length;i++){var bh=backs[i].getAttribute('href')||'';
     if(bh.slice(bh.indexOf('#')+1)===mid)return true;}}}}catch(e){}
 return false;}
// Long-press dictionary lookup: hold ~550ms without moving -> take up to 4
// CJK chars starting at the pressed glyph -> Bridge.onDict. The click that
// follows touchend is suppressed so it cannot also turn the page. Images and
// links (footnote markers) are excluded: their tap/double-tap stays intact.
var lpTimer=null,lpX=0,lpY=0,lpSuppressUntil=0,lpSelecting=false,lpStart=null,lpEnd=null;
function isCjk(ch){var c=ch.charCodeAt(0);return (c>=0x3400&&c<=0x9FFF)||(c>=0xF900&&c<=0xFAFF);}
function isWordCh(ch){return isCjk(ch)||/[A-Za-z0-9]/.test(ch);}
function caretAt(x,y){
 var r=null;try{r=document.caretRangeFromPoint(x,y);}catch(e){}
 if(!r||!r.startContainer||r.startContainer.nodeType!==3)return null;
 var node=r.startContainer,off=r.startOffset,txt=node.nodeValue||'';
 // CJK glyph or Latin letter/digit (English read-from-here, Ku).
 if(off>=txt.length||!isWordCh(txt.charAt(off))){if(off>0&&isWordCh(txt.charAt(off-1)))off--;}
 if(off>=txt.length||!isWordCh(txt.charAt(off)))return null;
 return{node:node,off:off};}
function globalOff(c){
 var idx=nodes.indexOf(c.node);
 if(idx>=0){var o=c.off;for(var i=0;i<idx;i++)o+=(nodes[i].nodeValue||'').length;return o;}
 // Fallback: pressed node was not in the collected list (relayout /
 // hidden footnote). Walk the same text nodes collect() would take,
 // in document order, so the offset still matches Reader.text().
 var w=document.createTreeWalker(ct,NodeFilter.SHOW_TEXT,{acceptNode:function(n){var t=n.parentNode.nodeName;if(t==='SCRIPT'||t==='STYLE')return NodeFilter.FILTER_REJECT;if(n.parentElement&&n.parentElement.closest&&n.parentElement.closest('.eink-hidden-footnote'))return NodeFilter.FILTER_REJECT;return NodeFilter.FILTER_ACCEPT}});
 var total=0,n;while(n=w.nextNode()){if(n===c.node)return total+c.off;total+=(n.nodeValue||'').length;}
 return -1;}
function dictTextAt(x,y){
 var c=caretAt(x,y);if(!c)return '';
 var txt=c.node.nodeValue||'';
 if(!isCjk(txt.charAt(c.off))){
  // Latin: the whole pressed word.
  var a=c.off,b=c.off;
  while(a>0&&/[A-Za-z0-9'\-]/.test(txt.charAt(a-1)))a--;
  while(b<txt.length&&/[A-Za-z0-9'\-]/.test(txt.charAt(b)))b++;
  return txt.substring(a,b);}
 var out=txt.substring(c.off);
 if(out.length<4){var idx=nodes.indexOf(c.node);
  for(var i=idx+1;idx>=0&&i<nodes.length&&out.length<8;i++)out+=nodes[i].nodeValue||'';}
 var res='';
 for(var j=0;j<out.length&&res.length<4;j++){var ch=out.charAt(j);if(!isCjk(ch))break;res+=ch;}
 return res;}
function lpHighlight(){
 if(!lpStart||!lpEnd)return;
 var a=globalOff(lpStart),b=globalOff(lpEnd);if(a<0||b<0)return;
 if(b<a){var t=a;a=b;b=t;}
 var r=rangeFor(a,b+1);
 if(r&&window.CSS&&CSS.highlights&&window.Highlight)CSS.highlights.set('dict',new Highlight(r));}
function lpSelectedText(){
 if(!lpStart||!lpEnd)return '';
 var a=globalOff(lpStart),b=globalOff(lpEnd);if(a<0||b<0)return '';
 if(b<a){var t=a;a=b;b=t;}
 b=Math.min(b,a+11); // cap lookup at 12 chars
 var all=nodes.map(function(n){return n.nodeValue}).join('');
 return all.substring(a,b+1).replace(/[^\u3400-\u9FFF\uF900-\uFAFFA-Za-z0-9' \-]/g,'').trim();}
document.addEventListener('touchstart',function(e){
 if(e.touches.length!==1)return;
 var t=e.touches[0];lpX=t.clientX;lpY=t.clientY;lpSelecting=false;lpStart=null;lpEnd=null;
 var el=e.target;
 if(el&&el.closest&&(el.closest('img')||el.closest('a')))return;
 clearTimeout(lpTimer);
 lpTimer=setTimeout(function(){lpTimer=null;
  var c=caretAt(lpX,lpY);if(!c)return;
  lpSelecting=true;lpStart=c;lpEnd=c;lpHighlight();},550);
},{passive:true});
document.addEventListener('touchmove',function(e){
 var t=e.touches[0];
 if(lpSelecting){var c=caretAt(t.clientX,t.clientY);if(c){lpEnd=c;lpHighlight();}return;}
 if(!lpTimer)return;
 if(Math.abs(t.clientX-lpX)>12||Math.abs(t.clientY-lpY)>12){clearTimeout(lpTimer);lpTimer=null;}
},{passive:true});
function lpFinish(){
 if(lpTimer){clearTimeout(lpTimer);lpTimer=null;}
 if(!lpSelecting)return;
 lpSelecting=false;lpSuppressUntil=Date.now()+900;
 var txt=(lpStart&&lpEnd&&globalOff(lpEnd)!==globalOff(lpStart))?lpSelectedText():dictTextAt(lpX,lpY);
 var off=lpStart?globalOff(lpStart):-1;
 // Selection highlight stays while the native menu is open (Ku):
 // it used to vanish 600ms after touchend, before she could see
 // what she selected. Native side clears it on cancel / dict /
 // read-from-here / tap elsewhere via Reader.clearDictHighlight().
 // Native side owns the menu: narration on = pause + 從這裡朗讀/
 // 查詞典/取消 (cancel resumes); off = straight to dictionary.
 if(txt)try{Bridge.onDict(txt,lpX,lpY,off);}catch(err){}}
document.addEventListener('touchend',lpFinish,{passive:true});
document.addEventListener('touchcancel',function(){lpSelecting=false;lpCancel2();},{passive:true});
function clearDictHighlight(){if(window.CSS&&CSS.highlights)try{CSS.highlights.delete('dict');}catch(e){}}
function lpCancel2(){if(lpTimer){clearTimeout(lpTimer);lpTimer=null;}clearDictHighlight();}
document.addEventListener('contextmenu',function(e){e.preventDefault();},true);
var imgTapTimer=null,imgTapSrc=null;
document.addEventListener('click',function(e){
 if(Date.now()<lpSuppressUntil){e.preventDefault();e.stopPropagation();return;}
 var img=e.target.closest?e.target.closest('img'):null;
 if(img){
  e.preventDefault();e.stopPropagation();
  var src=img.currentSrc||img.src;
  if(imgTapTimer&&imgTapSrc===src){ // second tap on same image: zoom, no page turn
   clearTimeout(imgTapTimer);imgTapTimer=null;imgTapSrc=null;Bridge.onImage(src);return;}
  // first tap on an image: wait briefly in case it is a double-tap, else treat as normal tap
  var x=e.clientX/window.innerWidth,y=e.clientY/window.innerHeight;
  imgTapSrc=src;
  imgTapTimer=setTimeout(function(){imgTapTimer=null;imgTapSrc=null;Bridge.onTap(x,y);},350);
  return;}
 if(e.target.closest&&e.target.closest('figure,figcaption,img,.hbox,.wrapper')){e.preventDefault();Bridge.onTap(e.clientX/window.innerWidth,e.clientY/window.innerHeight);return;}
 var a=e.target.closest?e.target.closest('a'):null;
 if(a&&a.getAttribute('href')&&a.textContent.trim().length>0&&a.textContent.trim().length<=12){e.preventDefault();e.stopPropagation();var href=a.getAttribute('href');
  if(isNote(a)){var r=a.getBoundingClientRect();
   try{Bridge.onFootnote(href,r.left,r.top,r.width,r.height);}
   catch(err){Bridge.onLink(href,true);}}
  else Bridge.onLink(href,false);
  return}
 e.preventDefault();Bridge.onTap(e.clientX/window.innerWidth,e.clientY/window.innerHeight);},true);
function normalizeIndent(){
 // Source paragraphs often already carry indent (2 half-width spaces, full-width
 // space(s), nbsp). CSS adds text-indent:2em on top -> 4-space over-indent.
 // Strip leading indent chars and let CSS provide the single 2-char indent.
 // Drop-cap first char (enlarged): no indent at all after it.
 var ps=ct.querySelectorAll('p');
 for(var i=0;i<ps.length;i++){var el=ps[i];
  if(el.closest&&el.closest('.hbox,.wrapper,figcaption'))continue;
  var drop=false,cls=(el.className||'')+' '+((el.firstElementChild&&el.firstElementChild.className)||'');
  if(/drop|initial|first-?letter|shouzi/i.test(cls))drop=true;
  if(!drop){var fe=el.querySelector('*');
   while(fe&&(fe.textContent||'').trim().length<=2){
    var fz=parseFloat(getComputedStyle(fe).fontSize)||0;
    if(fz>=C.fontPx*1.5){drop=true;break;}
    fe=fe.firstElementChild;}}
  if(!drop){try{var pf=parseFloat(getComputedStyle(el,'::first-letter').fontSize)||0;
   if(pf>=C.fontPx*1.5)drop=true;}catch(e){}}
  if(drop){el.classList.add('eink-drop');el.style.textIndent='0';
   // Book-marked span.dropcaps (Ku's CSS: float:inline-start, 2.5em):
   // respect it as-is -- keep the span and its float, only tag it so
   // pagination/fallback know a drop-cap exists. Extracting the char
   // into our inline-block span was what broke the wrap-under.
   var bookCap=el.querySelector('span.dropcaps,span.dropcap'),span=null;
   if(bookCap&&(bookCap.textContent||'').trim().length<=2){
    bookCap.classList.add('eink-dropcap-book');span=bookCap;}
   else{
   // Otherwise extract the first char into our own floated .eink-dropcap
   // span (probe B, see CSS) as the paragraph's first child. Empty
   // wrappers are removed; a wrapper still holding following text at
   // drop-cap size is reset so the rest reads normally.
   var dw=document.createTreeWalker(el,NodeFilter.SHOW_TEXT),dn;
   while((dn=dw.nextNode())){var dv=dn.nodeValue,di=dv.search(/\S/);
    if(di<0)continue;
    var ch=String.fromCodePoint(dv.codePointAt(di));
    var rest=dv.slice(di+ch.length).replace(/^[ \t\u00A0\u2000-\u200A\u3000\uFEFF]+/,'');
    span=document.createElement('span');span.className='eink-dropcap';span.textContent=ch;
    dn.nodeValue=rest;
    var anc=dn.parentNode;
    while(anc&&anc!==el){var nxt=anc.parentNode;
     if(!(anc.textContent||'').trim()&&!(anc.querySelector&&anc.querySelector('img,svg'))){
      if(anc.parentNode)anc.parentNode.removeChild(anc);}
     else if((parseFloat(getComputedStyle(anc).fontSize)||0)>=C.fontPx*1.5){
      anc.style.fontSize='inherit';anc.style.lineHeight='inherit';
      anc.style.float='none';anc.style.width='auto';anc.style.height='auto';}
     anc=nxt;}
    el.insertBefore(span,el.firstChild);break;}}
   // No indent gap after the drop-cap, even across node boundaries.
   if(span){var sw=document.createTreeWalker(el,NodeFilter.SHOW_TEXT),sn,seen=false;
    while((sn=sw.nextNode())){
     if(sn.parentNode===span){seen=true;continue;}
     if(!seen)continue;
     var sm=sn.nodeValue.match(/^[ \t\u00A0\u2000-\u200A\u3000\uFEFF]+/);
     if(sm){sn.nodeValue=sn.nodeValue.slice(sm[0].length);if(sn.nodeValue.length)break;}
     else if(sn.nodeValue.length)break;}}}
  var w=document.createTreeWalker(el,NodeFilter.SHOW_TEXT),n,done=false;
  while(!done&&(n=w.nextNode())){
   var v=n.nodeValue,m=v.match(/^[ \t\u00A0\u2000-\u200A\u3000\uFEFF]+/);
   if(m){n.nodeValue=v.slice(m[0].length);if(n.nodeValue.length)done=true;}
   else if(v.length)done=true;}
 }
 // Fallback (Ku: 金庸傳 first char 自 not enlarged -- book marking missed):
 // if no drop-cap was detected, enlarge the first CJK char of the first
 // substantial paragraph near the chapter start. Headings, captions,
 // figure boxes and short paragraphs are skipped.
 if(!ct.querySelector('.eink-dropcap,.eink-dropcap-book')){
  var cand=ct.querySelectorAll('p'),seen=0;
  for(var ci=0;ci<cand.length&&seen<6;ci++){var cp=cand[ci];
   if(cp.closest&&cp.closest('.hbox,.wrapper,figure,figcaption,.eink-hidden-footnote'))continue;
   var ctxt=(cp.textContent||'').replace(/\s+/g,'');
   if(ctxt.length<20)continue;
   seen++;
   var cm=ctxt.match(/[\u3400-\u9FFF\uF900-\uFAFF]/);
   if(!cm||cm.index!==0)continue; // first real char itself must be CJK
   cp.classList.add('eink-drop');cp.style.textIndent='0';
   var cw=document.createTreeWalker(cp,NodeFilter.SHOW_TEXT),cn;
   while((cn=cw.nextNode())){var cv=cn.nodeValue,cidx=cv.search(/[^ \t\u00A0\u2000-\u200A\u3000\uFEFF]/);
    if(cidx<0)continue;
    var cch=String.fromCodePoint(cv.codePointAt(cidx));
    cn.nodeValue=cv.slice(cidx+cch.length).replace(/^[ \t\u00A0\u2000-\u200A\u3000\uFEFF]+/,'');
    var cspan=document.createElement('span');cspan.className='eink-dropcap';cspan.textContent=cch;
    cp.insertBefore(cspan,cp.firstChild);break;}
   break;}}
}
function hideFootnoteLists(){
 // Chapter-end footnote/endnote lists are redundant now that tapping a
 // marker pops the note up. Hide the list containers (and individual
 // footnote targets) with display:none. The popup is unaffected: it is
 // extracted natively from the epub file (EpubRepository.footnoteHtml),
 // not from this DOM; hidden nodes also stay in the DOM if ever read.
 var hide=function(el){if(el&&el!==ct)el.classList.add('eink-hidden-footnote');};
 var sels=['[epub\\:type~="footnotes"]','[epub\\:type~="endnotes"]','[epub\\:type~="footnote"]',
  '[role="doc-footnotes"]','[role="doc-endnotes"]','[role="doc-footnote"]',
  'section[class*="footnote" i]','aside[class*="footnote" i]','div[class*="footnote" i]',
  'ol[class*="footnote" i]','ul[class*="footnote" i]',
  'section[class*="endnote" i]','aside[class*="endnote" i]','div[class*="endnote" i]',
  'ol[class*="endnote" i]','ul[class*="endnote" i]',
  'section[id*="footnote" i]','aside[id*="footnote" i]','div[id*="footnote" i]',
  'ol[id*="footnote" i]','ul[id*="footnote" i]',
  'section[id*="endnote" i]','aside[id*="endnote" i]','div[id*="endnote" i]',
  'ol[id*="endnote" i]','ul[id*="endnote" i]'];
 sels.forEach(function(sel){try{ct.querySelectorAll(sel).forEach(hide);}catch(e){}});
 // Targets of noteref anchors: hide the target, or its whole list when
 // siblings are footnote targets too (the usual chapter-end <ol>).
 var targets={};
 ct.querySelectorAll('a[href]').forEach(function(a){
  if(!isNote(a))return;var h=a.getAttribute('href')||'',i=h.indexOf('#');
  if(i>=0&&i<h.length-1)targets[decodeURIComponent(h.slice(i+1))]=true;});
 Object.keys(targets).forEach(function(id){
  var el=document.getElementById(id);if(!el||!ct.contains(el))return;
  if(el.closest&&el.closest('.eink-hidden-footnote'))return;
  var par=el.parentElement;
  if(par&&(par.nodeName==='OL'||par.nodeName==='UL')){
   var kids=Array.prototype.filter.call(par.children,function(c){return c.id&&targets[c.id];});
   if(kids.length>=Math.max(1,par.children.length-1)){hide(par);return;}}
  if(/^(LI|P|DIV|ASIDE|SECTION|SPAN)$/.test(el.nodeName))hide(el);});
 // A bare <hr> or a 註釋 heading directly before a hidden list goes too.
 ct.querySelectorAll('.eink-hidden-footnote').forEach(function(el){
  var prev=el.previousElementSibling;
  if(prev&&(prev.nodeName==='HR'||(/^(H1|H2|H3|H4)$/.test(prev.nodeName)&&/註|注釋|footnotes|endnotes/i.test(prev.textContent||''))))hide(prev);});
}
function sizeFigureHboxes(){
 // Claude patch step 3: fix .hbox width by measurement to image width,
 // so the caption wraps inside it and cannot be cut. Floor of half the
 // page width (Ku): a narrow image squeezed its caption into vertical-
 // looking columns; caption gets at least pw/2 and wraps normally, the
 // image stays centred (margin:0 auto). Reset to auto first so a
 // previous fixed width cannot constrain the image measurement on
 // relayout/font-size change.
 if(!C.vertical)return;
 ct.querySelectorAll('.hltr.wrapper .hbox').forEach(function(hb){
  var im=hb.querySelector('img');if(!im)return;
  hb.style.width='auto';
  var w=im.getBoundingClientRect().width;
  if(w>0){var cap=parseFloat(hb.dataset.einkCap||'0');
   hb.style.width=Math.ceil(Math.min(pw,cap>0?cap:Math.max(w,pw/2)))+'px';}});}
function captionContentE(el,R){
 // Caption CONTENT right edge in content coords (build 66): the
 // caption line-box can be wider than the unit box (centred
 // overflow), so unit rect alone under-measures the crossing.
 var e=-Infinity;
 el.querySelectorAll('figcaption,.caption,.eink-cap').forEach(function(c){
  var rg=document.createRange();rg.selectNodeContents(c);
  Array.prototype.forEach.call(rg.getClientRects(),function(r){
   if(r.width>0)e=Math.max(e,R-r.left);});
  var over=c.scrollWidth-c.clientWidth;
  if(over>0)e=Math.max(e,R-c.getBoundingClientRect().left+over/2);});
 return e;}
// ---- Figure fit (vertical paged layout) ---------------------------------------------------------
// Page = pw wide (block axis, columns run right to left) x ph tall. A figure unit must share its page
// with the heading column(s) before it, its own caption block(s) and at least FIG_BODY_MIN_COLUMNS body
// columns. Width budget = pw - headings - captions - body minimum; the unit is the widest size that is
// <= natural width and whose total height (image + wrapped caption) is <= ph. Image ratio is never
// changed (width:100%, height:auto), nothing is cropped, no vh/vw is used.
var FIG_KEEP_COLUMNS=1,FIG_BODY_MIN_COLUMNS=2,FIG_MIN_WIDTH_COLUMNS=1,FIG_SCAN_STEPS=48,FIG_REFINE_STEPS=10;
function figFlowAnchor(el){var e=el;while(e.parentElement&&e.parentElement!==ct&&!e.previousElementSibling&&!e.nextElementSibling)e=e.parentElement;return e;}
function figBlocksWidth(a,dir){var w=0,e=dir<0?a.previousElementSibling:a.nextElementSibling;
 while(e){var tag=e.tagName,isHead=/^H[1-6]$/.test(tag),isCap=e.matches&&e.matches('figcaption,.caption,.eink-cap,p.hltr');
  if(dir<0?!isHead:!isCap)break;w+=e.getBoundingClientRect().width;e=dir<0?e.previousElementSibling:e.nextElementSibling;}
 return w;}
// Solve one figure unit for a maximum unit width `budget`: unit width U (image + caption column) and image
// width w <= U such that  w/ratio + wrapped caption(U)  <= ph.  The image ratio is never changed.
function fitUnit(u,budget){var im=u.querySelector('img');if(!im)return;var nw=im.naturalWidth,nh=im.naturalHeight;if(!(nw>0&&nh>0))return;
 var pitch=C.fontPx*C.lineHeight,hi=Math.min(nw,budget),lo=Math.min(hi,FIG_MIN_WIDTH_COLUMNS*pitch);
 var hasCap=!!u.querySelector('figcaption,.caption,.eink-cap,p');
 function set(U,w){u.style.setProperty('--fig-w',Math.floor(U)+'px');u.style.setProperty('--fig-img-w',Math.floor(w)+'px');}
 function used(U,w){set(U,w);return Math.max(u.getBoundingClientRect().height,u.scrollHeight);}
 u.setAttribute('data-eink-fit','1');
 if(hi<=lo){set(Math.max(1,hi),Math.max(1,hi));return;}
 if(used(hi,hi)<=ph+0.5)return;
 var step=Math.max(2,(hi-lo)/FIG_SCAN_STEPS),w1=-1,bestH=Infinity,bestW=hi;
 for(var w=hi-step;w>=lo;w-=step){var h=used(w,w);if(h<bestH){bestH=h;bestW=w;}if(h<=ph+0.5){w1=w;break;}}
 if(w1>=0){var a1=w1,b1=Math.min(hi,w1+step);for(var k=0;k<FIG_REFINE_STEPS;k++){var m1=(a1+b1)/2;if(used(m1,m1)<=ph+0.5)a1=m1;else b1=m1;}w1=a1;}
 var w2=-1,U2=budget;
 if(hasCap&&U2>lo){var capH=used(U2,hi)-hi*nh/nw;w2=Math.min(hi,(ph-capH-1)*nw/nh);if(!(w2>=lo&&used(U2,w2)<=ph+0.5))w2=-1;}
 if(w2>w1&&w2>=0){set(U2,w2);return;}
 if(w1>=0){set(w1,w1);return;}
 u.setAttribute('data-eink-fit','nofit');set(bestW,bestW);}   // physically impossible: smallest unit, reported
function setUnitWidth(el,w){if(el.hasAttribute('data-eink-fit'))fitUnit(el,w);else el.style.width=Math.floor(w)+'px';}
function resetFigureFit(){ct.querySelectorAll('[data-eink-fit]').forEach(function(u){delete u.dataset.einkCap;u.removeAttribute('data-eink-fit');u.style.removeProperty('--fig-w');u.style.removeProperty('--fig-img-w');});}
function fitFigureUnits(){var pitch=C.fontPx*C.lineHeight;
 ct.querySelectorAll('.hbox,.eink-fig').forEach(function(u){
  if(u.closest&&u.closest('.eink-hidden-footnote'))return;
  if(u.querySelectorAll('img').length!==1)return;
  u.removeAttribute('data-eink-fit');u.style.removeProperty('--fig-w');u.style.removeProperty('--fig-img-w');
  var a=figFlowAnchor(u),pre=figBlocksWidth(a,-1),post=figBlocksWidth(a,1);
  // Already fine in the reader's own layout (title + unit + a body column fit the page width, unit fits the
  // page height)? Then change nothing: proven books keep their exact layout.
  var r=u.getBoundingClientRect();
  if(pre+post+r.width+FIG_KEEP_COLUMNS*pitch<=pw+0.5&&Math.max(r.height,u.scrollHeight)<=ph+0.5)return;
  fitUnit(u,pw-pre-post-FIG_BODY_MIN_COLUMNS*pitch);});}
function shrinkFigureOverflow(){
 // Figure unit crossing a page boundary shrinks into its page
 // (build 65); build 66 measures caption content too: cross-check
 // max(unit e, caption content e), shrink by that excess, then
 // verify caption scrollWidth<=unit clientWidth, shrinking more
 // if needed. Title+figure+caption stay together; a unit that
 // would shrink below half a page moves whole to the next page.
 var pitch=C.fontPx*C.lineHeight,changed=false,R=ct.getBoundingClientRect().right;
 ct.querySelectorAll('.hbox,.eink-fig,figure,.hfig').forEach(function(el){
  if(el.closest&&el.closest('.eink-hidden-footnote'))return;
  var r=el.getBoundingClientRect();if(r.width<=0)return;
  var s=R-r.right,e=Math.max(R-r.left,captionContentE(el,R));
  // Build 67: page-based boundary. A unit starting at/near a page
  // boundary (chapter figure, page-break-before wrapper) was skipped
  // by the old s<starts[i]-2 gate and overflowed (射鵰黑條/caption不).
  var pg=0;for(var i=0;i<starts.length;i++){if(starts[i]<=s+2)pg=i;}
  var boundary=(pg+1<starts.length)?starts[pg+1]:starts[pg]+pw;
  {var i=pg+1;
   if(e>boundary+2){
    var excess=Math.ceil(e-boundary)+2,newW=Math.floor(r.width-excess);
    if(newW>=r.width)newW=Math.floor(boundary-s-2);
    if(newW<40)return;
    el.dataset.einkCap=newW;setUnitWidth(el,newW);
    el.querySelectorAll('img').forEach(function(im){
     im.style.maxWidth='100%';im.style.height='auto';});
    // Verify caption content fits the shrunk unit; shrink more
    // by any remaining scrollWidth overflow (max 3 rounds).
    for(var k=0;k<3;k++){
     var over=0;
     el.querySelectorAll('figcaption,.caption,.eink-cap').forEach(function(c){
      over=Math.max(over,c.scrollWidth-c.clientWidth);});
     if(over<=1||newW-over<pw/2)break;
     newW-=Math.ceil(over);el.dataset.einkCap=newW;
     setUnitWidth(el,newW);}
    changed=true;}}});
 if(changed)vPaginate();}
function markKaiElements(){
 // 詩楷體保留 (build 66): book CSS specifying cursive/kai/楷/
 // STKaiti/BiauKai/TW-Kai (linked, inline or <style>) keeps the
 // 楷體 slot; imported 宋體 only replaces serif body text.
 // Mark BEFORE force-inherit is injected, using computed style.
 ct.querySelectorAll('*').forEach(function(el){
  var f='';try{f=getComputedStyle(el).fontFamily||'';}catch(e){}
  if(/cursive|kai|楷|biaukai/i.test(f))el.classList.add('eink-kai');});
 var st=document.createElement('style');
 st.textContent="#content *:not(code):not(pre):not(kbd):not(samp)"+
  ":not(.kai):not(.eink-kai):not(figcaption):not(.caption)"+
  ":not(.eink-cap):not(blockquote){font-family:inherit!important}"+
  "#content .eink-kai{font-family:'TW-Kai','EinkSerif',cursive!important}";
 document.head.appendChild(st);}
function wrapFigures(){
 // Bind each image and its caption into one .eink-fig unit so pagination
 // can never split caption from image (俠客行 caption 那小 cut to next page).
 if(C.vertical){
  // .hltr.wrapper own case (Claude): generic wrapping skipped it because
  // p.caption is not an img/br/a/span child. Wrap ALL children in .hbox;
  // wrapper itself stays in vertical flow (see CSS), .hbox is the
  // uncuttable interval. No resizing, book order unchanged.
  ct.querySelectorAll('.hltr.wrapper').forEach(function(wr){
   if(wr.querySelector(':scope > .hbox')||!wr.querySelector('img'))return;
   var hb=document.createElement('div');hb.className='hbox';
   while(wr.firstChild)hb.appendChild(wr.firstChild);
   wr.appendChild(hb);
   hb.querySelectorAll('figcaption,.caption').forEach(function(c){c.classList.add('eink-cap');});});}
 ct.querySelectorAll('img').forEach(function(im){
  if(im.classList.contains('eink-cover')||im.closest('.eink-fig')||im.closest('.hltr.wrapper .hbox'))return;
  var box=im.closest('figure,.hfig,.hbox,.wrapper');
  if(!box){
   box=document.createElement('div');box.className='eink-fig';
   im.parentNode.insertBefore(box,im);box.appendChild(im);
   // Pull an immediately following caption-like sibling into the unit.
   var nx=box.nextElementSibling;
   if(nx&&/^(FIGCAPTION|P|DIV)$/.test(nx.nodeName)){
    var nt=(nx.textContent||'').trim(),nc=((nx.className||'')+' '+(nx.id||'')).toLowerCase();
    if(nt&&nt.length<220&&(/caption|cap|圖說|图说/.test(nc)||nx.nodeName==='FIGCAPTION')){
     nx.classList.add('eink-cap');box.appendChild(nx);}}
   return;}
  box.classList.add('eink-fig');
  box.querySelectorAll('figcaption,.caption').forEach(function(c){c.classList.add('eink-cap');});});
}
function sizeCover(im){
 // Explicit pixel size from the live viewport: 100vw/100vh alone left the
 // cover right-aligned with white space on BOOX (俠客行). Inline !important
 // via setProperty beats book CSS; reapplied on every layout/resize.
 var W=window.innerWidth,H=window.innerHeight;
 im.removeAttribute('width');im.removeAttribute('height');
 im.style.setProperty('position','fixed','important');
 im.style.setProperty('left','0px','important');
 im.style.setProperty('top','0px','important');
 im.style.setProperty('width',W+'px','important');
 im.style.setProperty('height',H+'px','important');
 im.style.setProperty('max-width','none','important');
 im.style.setProperty('max-height','none','important');
 im.style.setProperty('object-fit','cover','important');
 im.style.setProperty('margin','0','important');
 im.style.setProperty('z-index','999','important');}
function markCover(){
 // Cover page: lone image with almost no text (or labelled cover) fills
 // whole page. Regression fix: position:fixed inside #vp/#content was
 // clipped by ancestors (clip-path/transform/overflow-hidden figure box
 // collapsing to zero height) -> blank page. Move the img to <body>,
 // outside every clipping ancestor. Fallback: if the image is broken or
 // ends up zero-size, restore it centred and visible inside the page.
 var imgs=ct.querySelectorAll('img');if(!imgs.length)return;
 var txt=(ct.textContent||'').replace(/\s+/g,'');
 for(var i=0;i<imgs.length;i++){var im=imgs[i];
  var tag=((im.className||'')+' '+(im.id||'')+' '+(im.getAttribute('alt')||'')+' '+((im.parentElement&&im.parentElement.className)||'')).toLowerCase();
  if(!(/cover|封面/.test(tag)||(imgs.length===1&&txt.length<40)))continue;
  if(im.complete&&im.naturalWidth===0)return; // broken: leave centred in flow
  var home=im.parentNode,next=im.nextSibling;
  im.classList.add('eink-cover');
  document.body.appendChild(im);
  coverImg=im;sizeCover(im);
  var check=function(){
   if(im.complete&&im.naturalWidth===0){
    coverImg=null;
    im.classList.remove('eink-cover');im.classList.add('eink-cover-fallback');
    im.removeAttribute('style');
    if(home){if(next)home.insertBefore(im,next);else home.appendChild(im);}
    else ct.appendChild(im);}
   else sizeCover(im);};
  if(im.complete)check();else{im.addEventListener('load',check);im.addEventListener('error',check);}
  return;}}
function convertQuotes(){
 // Vertical typesetting uses 「」『』, not horizontal “”‘’ (Ku). One-to-one
 // char swap, so TTS/dict offsets are unchanged. Horizontal: leave as-is.
 if(!C.vertical)return;
 var w=document.createTreeWalker(ct,NodeFilter.SHOW_TEXT),n;
 while((n=w.nextNode())){
  if(/^(SCRIPT|STYLE)$/.test(n.parentNode.nodeName))continue;
  if(/[\u201C\u201D\u2018\u2019]/.test(n.nodeValue))
   n.nodeValue=n.nodeValue.replace(/\u201C/g,'「').replace(/\u201D/g,'」')
    .replace(/\u2018/g,'『').replace(/\u2019/g,'』');}}
function init(){
 document.body.classList.toggle('v',C.vertical);
 ct.style.fontSize=C.fontPx+'px';ct.style.lineHeight=C.lineHeight;
 ct.style.setProperty('--lh',C.lineHeight);ct.style.setProperty('--fs',C.fontPx+'px');ct.style.setProperty('--pitch',(C.fontPx*C.lineHeight)+'px');
 if(!document.getElementById('figHint')){var hd=document.createElement('div');hd.id='figHint';
  hd.innerHTML='<svg width="28" height="42" viewBox="0 0 28 42" fill="none" stroke="#888" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-label="插圖在下一頁">'
   +'<rect x="2" y="2" width="24" height="24" rx="2"/><circle cx="9" cy="9" r="2.4"/>'
   +'<path d="M3 24 L11 15 L16 20 L20 16 L25 24"/>'
   +'<path d="M20 35 L9 35 M13 30 L8 35 L13 40"/></svg>';
  document.body.appendChild(hd);}
 markCover();convertQuotes();normalizeIndent();hideFootnoteLists();normalizeBrackets();fixFootnoteMarkers();wrapFigures();markKaiElements();collect();layout();
 var as=document.querySelectorAll('#content a[href]');for(var i=0;i<as.length;i++)if(isNote(as[i]))as[i].classList.add('nref');
 var R=C.restore||{};
 if(R.anchorOffset>=0)gotoNormOffset(R.anchorOffset,R.highlightLength);else if(R.anchor)gotoAnchor(R.anchor);else if(R.atEnd)setPage(total-1,false);else if(R.offset>0)gotoOffset(R.offset);else setPage(0,false);
 ready=true;Bridge.onReady(total);
 var relayout=function(){if(!ready)return;clearTimeout(timer);timer=setTimeout(function(){var p=page,o=searchHl?searchHl[0]:firstOffsetOnPage(p);layout();if(o>=0){gotoOffset(o);if(searchHl){centerHit(searchHl[0],searchHl[1]-searchHl[0]);applyHl(searchHl[0],searchHl[1],false,true);}}else setPage(Math.min(p,total-1),false);},150);};
 Array.prototype.forEach.call(document.images,function(i){if(!i.complete)i.addEventListener('load',relayout);});
 if(document.fonts&&document.fonts.ready)document.fonts.ready.then(function(){if(ready)relayout();});}
var timer=null;
window.addEventListener('resize',function(){if(!ready)return;clearTimeout(timer);timer=setTimeout(function(){var p=page,o=searchHl?searchHl[0]:firstOffsetOnPage(p);layout();if(o>=0){gotoOffset(o);if(searchHl){centerHit(searchHl[0],searchHl[1]-searchHl[0]);applyHl(searchHl[0],searchHl[1],false,true);}}else setPage(Math.min(p,total-1),false);},150);});
function whenReady(){
 var imgs=Array.prototype.map.call(document.images,function(i){return i.complete?1:new Promise(function(r){i.onload=i.onerror=r})});
 var fontLoads=[document.fonts.load('20px ReaderFont','漢字'),document.fonts.load('20px EinkSerif','漢字'),document.fonts.load('20px TW-Kai','漢字')];
 if(C.english)fontLoads.push(document.fonts.load('20px Bookerly','Aa'));
 var fonts=document.fonts?Promise.all(fontLoads).then(function(){return document.fonts.ready}).catch(function(){}):Promise.resolve();
 Promise.race([Promise.all(imgs.concat([fonts])),new Promise(function(r){setTimeout(r,4000)})]).then(init);}
function kaiRanges(){
 // Char ranges [start,end) in Reader.text() set in Kai/cursive font
 // (poetry/quotes) so TTS can slow down there. Offsets match nodes order,
 // same as highlight(); no marker chars inserted (would shift offsets).
 var out=[],off=0,cache=new Map();
 nodes.forEach(function(n){var len=(n.nodeValue||'').length,el=n.parentElement;
  if(el&&len&&(n.nodeValue||'').trim()){
   var isKai=cache.get(el);
   if(isKai===undefined){var ff='';try{ff=getComputedStyle(el).fontFamily||'';}catch(e){}
    isKai=/TW-Kai|KaiTi|DFKai|BiauKai|cursive|楷/i.test(ff);cache.set(el,isKai);}
   if(isKai){if(out.length&&out[out.length-1][1]>=off-2)out[out.length-1][1]=off+len;
    else out.push([off,off+len]);}}
  off+=len;});
 return JSON.stringify(out);}
window.Reader={clearDictHighlight:clearDictHighlight,turn:turn,text:function(){return nodes.map(function(n){return n.nodeValue}).join('')},kaiRanges:kaiRanges,highlight:highlight,resyncHighlight:resyncHighlight,clearHl:clearHl,gotoOffset:gotoOffset};
// Boot guard (切直/橫排白屏, second mechanism): the reader only lays out inside
// init(), and init() used to run from the `load` event alone. A direction change
// reloads the page through loadDataWithBaseURL, so one image request that hangs in
// shouldInterceptRequest keeps readyState at 'loading' forever -> no layout, no
// Bridge.onReady, pure white page. Boot on `load` as before, but guarantee a first
// paint with a timer too; init() still re-listens on incomplete images, so a late
// image only triggers the normal relayout path.
var booted=false;
function boot(){if(booted)return;booted=true;whenReady();}
if(document.readyState==='complete')boot();else{window.addEventListener('load',boot);setTimeout(boot,2000);}
})();
"""

    /**
     * Which bundled faces really exist under `assets/fonts/`.
     *
     * The CJK faces are fetched by `build-apk.yml` and gitignored, so a plain checkout (and any
     * debug build made without that step) has an empty `assets/fonts/`. Emitting a `@font-face`
     * that 404s is not harmless: `font-display:block` makes the WebView render body text invisible
     * for up to three seconds, which is exactly the "white page" Ku reported. So the face is only
     * declared when the file is present, and the CSS stack falls through to the platform serif.
     */
    data class BundledFonts(val serif: Boolean = true, val kai: Boolean = true) {
        companion object {
            /** Both faces present: what CI ships. */
            val Complete = BundledFonts()
            /** Nothing bundled: pure platform fallback, no dead @font-face rules. */
            val None = BundledFonts(serif = false, kai = false)
        }
    }

    /** Asset file names checked for [BundledFonts]. Order matches the old `assetFonts` lists. */
    val SERIF_ASSETS = listOf("NotoSerifCJKtc-Regular.otf", "NotoSerifCJKtc-Regular.ttf")
    val KAI_ASSETS = listOf("TW-Kai-98_1.ttf", "TW-Kai.ttf")

    /** Resolve [BundledFonts] from a directory listing of `assets/fonts/`. Pure: unit-testable. */
    fun bundledFontsFrom(present: List<String>): BundledFonts = BundledFonts(
        serif = SERIF_ASSETS.any { it in present },
        kai = KAI_ASSETS.any { it in present },
    )

    private fun fontFaces(s: ReaderSettings, fonts: BundledFonts = BundledFonts.Complete): String {
        val sb = StringBuilder()
        // Bundled default (drop NotoSerifCJKtc-Regular.otf into app/src/main/assets/fonts/)
        if (fonts.serif) {
            sb.append("@font-face{font-family:'EinkSerif';src:url('$ORIGIN/assets/fonts/NotoSerifCJKtc-Regular.otf');font-display:swap}\n")
        }
        // 全字庫正楷體: drop TW-Kai.ttf (or TW-Kai-98_1.ttf) into assets/fonts/. Used for cursive / 楷體 passages.
        val kaiSrc = s.customKaiFontFile?.let { "url('$ORIGIN/userfonts/$it')" }
            ?: if (fonts.kai) "url('$ORIGIN/assets/fonts/TW-Kai-98_1.ttf'),url('$ORIGIN/assets/fonts/TW-Kai.ttf')" else null
        if (kaiSrc != null) sb.append("@font-face{font-family:'TW-Kai';src:$kaiSrc;font-display:swap}\n")
        s.customFontFile?.let {
            sb.append("@font-face{font-family:'ReaderFont';src:url('$ORIGIN/userfonts/$it');font-display:swap}\n")
        }
        return sb.toString()
    }

    /** English book: system Bookerly for the whole book (Ku; already
     *  installed on her BOOX). A custom font she set still wins.
     *  Chinese/Japanese keep 思源宋體 (EinkSerif). */
    fun fontStack(s: ReaderSettings, lang: String = ""): String =
        ReaderRules.fontStack(s.customFontFile, lang)

    fun build(
        chapter: ProcessedChapter, s: ReaderSettings, vertical: Boolean, restore: Restore,
        lang: String, fonts: BundledFonts = BundledFonts.Complete,
    ): String {
        val cfg = JSONObject().apply {
            put("vertical", vertical)
            put("fontPx", s.fontSizeSp.toDouble())   // WebView CSS px == dp; sp scaling intentionally ignored (textZoom=100)
            put("lineHeight", s.lineHeight.toDouble())
            put("letterSpacing", s.letterSpacingEm.toDouble())
            put("margin", s.marginDp)
            put("twoColumn", s.twoColumn && !vertical)
            put("english", ReaderRules.isEnglishLanguage(lang))
            put("restore", JSONObject().apply {
                put("offset", restore.offset); put("atEnd", restore.atEnd)
                put("anchor", restore.anchor ?: JSONObject.NULL)
                put("highlightLength", restore.highlightLength); put("anchorOffset", restore.anchorOffset)
            })
        }.toString().replace("</", "<\\/")
        val english = ReaderRules.isEnglishLanguage(lang) && s.customFontFile == null
        val ourCss = "#content{font-family:${fontStack(s, lang)}}\n" +
            // Whole English book in Bookerly even where book CSS sets
            // its own font-family on descendants (code keeps mono).
            // Force-inherit is injected by JS markKaiElements() AFTER
            // marking book-CSS cursive/kai elements .eink-kai (build
            // 66): a static rule here刷掉詩 p.h2 STKaitiTC楷體.
            CSS
        return """<!DOCTYPE html><html lang="${lang.ifBlank { "zh" }}"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<style>${fontFaces(s, fonts)}</style>
${chapter.headHtml}
<style>$ourCss</style>
</head><body><div id="vp"><div id="content">${chapter.bodyHtml}</div></div>
<script>window.CFG=$cfg;</script><script>$JS</script></body></html>"""
    }

    /** Small page used by the footnote popover card. */
    fun footnote(
        bodyHtml: String, s: ReaderSettings, vertical: Boolean,
        fonts: BundledFonts = BundledFonts.Complete,
    ): String {
        // Footnote follows book direction, serif 宋體 by default
        // (build 65; 芫荽體 design overturned). No scrolling.
        val wm = if (vertical)
            "writing-mode:vertical-rl!important;-webkit-writing-mode:vertical-rl!important;text-orientation:mixed!important;overflow:hidden;"
        else
            "writing-mode:horizontal-tb!important;-webkit-writing-mode:horizontal-tb!important;text-orientation:mixed!important;overflow:hidden;"
        return """<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,user-scalable=no">
<style>${fontFaces(s, fonts)}
html,body{margin:0;padding:0;background:#fff;color:#000;height:auto}
body{box-sizing:border-box;padding:12px 16px;font-family:${fontStack(s)};font-size:${(s.fontSizeSp * 0.85f).coerceAtLeast(16f)}px;
 line-height:1.7;$wm}
*{color:#000!important;background:transparent!important;${if (vertical) "writing-mode:vertical-rl!important;-webkit-writing-mode:vertical-rl!important;" else "writing-mode:horizontal-tb!important;-webkit-writing-mode:horizontal-tb!important;"}text-orientation:mixed!important}
.tcy{text-combine-upright:all;-webkit-text-combine:horizontal}
a{text-decoration:none}img{max-width:100%}
</style></head><body>$bodyHtml</body></html>"""
    }
}
