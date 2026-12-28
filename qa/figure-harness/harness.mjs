import chromium from '@sparticuz/chromium';
import puppeteer from 'puppeteer-core';
import fs from 'fs';
const FIX=process.env.FIX==='1';
const readerCss = fs.readFileSync(FIX?'reader.fixed.css':'reader.css','utf8');
const readerJs  = fs.readFileSync(FIX?'reader.fixed.js':'reader.js','utf8');
export const BOOK_CSS = `
/*cap*/
body{margin:0}${process.env.BOOKCAP||''}h3{font-size:1.25em;margin:0 0 .6em 0}
p{margin:0;text-indent:1em;line-height:1.8}
.hltr{writing-mode:horizontal-tb;-webkit-writing-mode:horizontal-tb}
img{max-width:90vw;max-height:75vh;break-inside:avoid}
figure{break-inside:avoid;margin:0}
figure.fig-bare{writing-mode:horizontal-tb}
.hltr.wrapper{float:left;width:100%}
p.caption{font-size:.8em;text-align:center;text-indent:0}
p.pagebreak{page-break-after:always;margin:0}${process.env.BOOKCAP||''}`;
function svg(r,label){
  let h=2000,w=Math.round(h*r); if(w>3000){w=3000;h=Math.round(w/r);}
  if(process.env.NATW){w=+process.env.NATW;h=Math.round(w/r);}
  const s=`<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}" viewBox="0 0 ${w} ${h}"><rect x="6" y="6" width="${w-12}" height="${h-12}" fill="#eee" stroke="#c00" stroke-width="12"/><line x1="0" y1="0" x2="${w}" y2="${h}" stroke="#06c" stroke-width="8"/><line x1="${w}" y1="0" x2="0" y2="${h}" stroke="#06c" stroke-width="8"/><circle cx="${w/2}" cy="${h/2}" r="${Math.min(w,h)/4}" fill="none" stroke="#080" stroke-width="12"/><text x="${w/2}" y="${h/2}" font-size="${Math.min(w,h)/6}" text-anchor="middle" fill="#000">${label}</text></svg>`;
  return {src:'data:image/svg+xml;base64,'+Buffer.from(s).toString('base64'),w,h};
}
const BODY='這是一段用來測試直排分頁與圖片版面的正文，內容要夠長，才能跨越好幾頁。'.repeat(7);
export function body(type,r,label){
  const im=svg(r,label), img=`<img src="${im.src}" alt="">`;
  const title='<h3>第一章　標題文字</h3>';
  const paras=Array.from({length:7},(_,i)=>`<p class="b">${BODY}</p>`).join('');
  let fig='';
  if(type==='text_only')return `<div class="sec">${title}${paras}</div>`;
  if(type==='inline_small')return `<div class="sec">${title}<p class="b">${BODY.slice(0,40)}<img src="${svg(1,'i').src}" width="40" height="40" alt="">${BODY}</p>${paras}</div>`;
  if(type==='stacy_figure') fig=`<figure class="fig-bare">${img}<figcaption></figcaption></figure>`;
  else if(type==='yi_bare_img') fig=img;
  else if(type==='yi_bare_img_cap') fig=img+'<p class="hltr caption">Quote in English reads horizontally under the figure.</p>';
  else if(type==='xia_wrapper') fig=`<div class="hltr wrapper">${img}</div><p class="pagebreak"></p>`;
  else if(type==='xia_wrapper_cap') fig=`<div class="hltr wrapper">${img}<p class="hltr caption">Quote in English reads horizontally under the figure.</p></div><p class="pagebreak"></p>`;
  else if(/^(yi|xia)_longcap:\d+$/.test(type)){
    const n=+type.split(':')[1], s='圖說：本圖呈現港口清晨的景象，漁船、碼頭與遠山依次排列，光線由東側斜照水面。';
    const c=`<p class="hltr caption">${s.repeat(Math.ceil(n/s.length)).slice(0,n)}</p>`;
    fig=type.startsWith('yi')?img+c:`<div class="hltr wrapper">${img}${c}</div><p class="pagebreak"></p>`;
  }
  return `<div class="sec">${title}${fig}${paras}</div>`;
}
export function html(bodyHtml,{vertical=true,fontPx=22,lineHeight=1.8,margin=40,extraCss='',patchJs=''}={}){
  const cfg=JSON.stringify({vertical,fontPx,lineHeight,letterSpacing:0,margin,twoColumn:false,english:false,restore:{offset:0,atEnd:false,anchor:null,highlightLength:0,anchorOffset:(process.env.AO===undefined?-1:+process.env.AO)}});
  return `<!DOCTYPE html><html lang="zh"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"><style>${BOOK_CSS}${extraCss}</style><style>#content{font-family:"Noto Serif CJK TC",serif}\n${readerCss}</style></head><body><div id="vp"><div id="content">${bodyHtml}</div></div><script>window.__pg={p:0,t:0};window.__ready=false;window.Bridge=new Proxy({},{get:(t,k)=>(...a)=>{if(k==='onPage'){window.__pg={p:a[0],t:a[1]}}if(k==='onReady')window.__ready=true;}});window.CFG=${cfg};</script><script>${readerJs}</script>${patchJs?`<script>${patchJs}</script>`:''}</body></html>`;
}
let browser;
export async function launch(){ browser=await puppeteer.launch({executablePath:await chromium.executablePath(),args:chromium.args,headless:'shell'}); return browser; }
export async function close(){ await browser.close(); }
export async function run(name,bodyHtml,{W=960,H=1280,dpr=1,opts={},shots=true}={}){
  const page=await browser.newPage(); await page.setViewport({width:W,height:H,deviceScaleFactor:dpr});
  await page.setContent(html(bodyHtml,opts),{waitUntil:'load'});
  await page.waitForFunction('window.__ready===true',{timeout:20000}).catch(()=>{});
  let total=-1,stable=0;
  for(let i=0;i<40&&stable<4;i++){await new Promise(r=>setTimeout(r,250));const t=await page.evaluate('window.__pg.t');if(t===total)stable++;else{stable=0;total=t;}}
  const imgOk=await page.evaluate(()=>Array.from(document.images).every(i=>i.complete&&i.naturalWidth>0));
  await page.evaluate('Reader.gotoOffset(0)');await new Promise(r=>setTimeout(r,200));
  const pages=[];
  for(let p=0;p<total;p++){
    if(p>0){await page.evaluate('Reader.turn(1)');await new Promise(r=>setTimeout(r,150));}
    const m=await page.evaluate(({W,H,mg})=>{
      const vis=e=>{const r=e.getBoundingClientRect();return {l:Math.round(r.left),t:Math.round(r.top),r:Math.round(r.right),b:Math.round(r.bottom),w:Math.round(r.width),h:Math.round(r.height)}};
      const V=document.getElementById('vp').getBoundingClientRect();
      const inter=o=>o.r>V.left+1&&o.l<V.right-1&&o.b>V.top+1&&o.t<V.bottom-1;
      const full=o=>o.l>=V.left-1&&o.r<=V.right+1&&o.t>=V.top-1&&o.b<=V.bottom+1;
      const img=document.querySelector('img');const ir=img?vis(img):null;
      const units=Array.from(document.querySelectorAll('.eink-fig,.hbox')).map(u=>({cls:u.className,sw:u.scrollWidth,cw:u.clientWidth,sh:u.scrollHeight,ch:u.clientHeight}));
      const h3=document.querySelector('h3'),cap=document.querySelector('.caption,figcaption');
      return {pg:window.__pg.p,img:ir&&{...ir,inter:inter(ir),full:full(ir),nat:[img.naturalWidth,img.naturalHeight]},
        h3:h3&&(o=>({...o,inter:inter(o),full:full(o)}))(vis(h3)),
        cap:cap&&(o=>({...o,inter:inter(o),full:full(o)}))(vis(cap)),
        b0:(o=>o&&({...o,inter:inter(o)}))((e=>e?vis(e):null)(Array.from(document.querySelectorAll('#content p')).find(e=>!e.closest('.caption,.pagebreak,figcaption')))),units,
        zoom:Array.from(document.querySelectorAll('.eink-fig,.hbox,img')).some(e=>e.hasAttribute('data-eink-zoom')&&inter(vis(e))),
        dbg:JSON.parse(window.__dbg()),vp:[Math.round(V.left),Math.round(V.right)]};
    },{W,H,mg:opts.margin||40});
    if(shots) await page.screenshot({path:`out/${name}-p${p+1}.png`});
    pages.push(m);
  }
  await page.close(); return {name,total,imgOk,pages};
}
export async function open(bodyHtml,{W=960,H=1280,dpr=1,opts={}}={}){
  const page=await browser.newPage(); await page.setViewport({width:W,height:H,deviceScaleFactor:dpr});
  await page.setContent(html(bodyHtml,opts),{waitUntil:'load'});
  await page.waitForFunction('window.__ready===true',{timeout:20000}).catch(()=>{});
  let total=-1,stable=0;
  for(let i=0;i<40&&stable<4;i++){await new Promise(r=>setTimeout(r,250));const t=await page.evaluate('window.__pg.t');if(t===total)stable++;else{stable=0;total=t;}}
  await page.evaluate('Reader.gotoOffset(0)');await new Promise(r=>setTimeout(r,200));
  return page;}
