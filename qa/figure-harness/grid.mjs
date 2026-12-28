import {launch,close,open,run,body} from './harness.mjs';
const tag=process.env.FIX==='1'?'FIT':'BASE';
await launch();
const line=async(label,t,r,W,H,fontPx,margin)=>{
  const x=await run(`g_${tag}_${label}`,body(t,r,String(r)),{W,H,opts:{fontPx,margin},shots:!!process.env.SHOTS});
  const pg=x.pages,d=pg[0].dbg;
  const hint=Object.keys(d.hintPages||{}).length,narrow=d.pageWidths.slice(0,-1).filter(w=>w<d.pw*0.5).length;
  const same=pg.some(p=>p.h3&&p.h3.full&&p.img&&p.img.full&&(!p.cap||p.cap.full)&&p.b0&&p.b0.inter);
  const clip=pg.filter(p=>(p.img&&p.img.inter&&!p.img.full)||(p.cap&&p.cap.inter&&!p.cap.full)).length;
  const im=pg.find(p=>p.img&&p.img.nat).img;const dist=Math.abs((im.w/im.h)/(im.nat[0]/im.nat[1])-1)*100;
  console.log(`${tag} ${label.padEnd(34)} pw=${d.pw} ph=${d.ph} img=${Math.round(im.w)}x${Math.round(im.h)} same=${same?'Y':'N'} hint=${hint} narrow=${narrow} clipPages=${clip} distort=${dist.toFixed(2)}%`);
};
const mode=process.env.MODE;
if(mode==='cap'){ // discriminator: does the BOOK's 90vw/75vh ever bind? shrink them to 40vw/30vh
  for(const cap of ['','img{max-width:40vw!important}']) {process.env.BOOKCAP=cap;}
}
if(mode==='thresh'){for(const r of [0.6,0.6667,0.7,0.72,0.75])await line('thresh_yi_r'+r,'yi_bare_img',r,960,1280,22,40);}
if(mode==='grid'){
  for(const [W,H] of [[860,1146],[960,1280],[1240,1653]])for(const [f,m] of (process.env.COMBOS?JSON.parse(process.env.COMBOS):[[22,40],[16,16],[42,110]]))for(const r of [0.75,0.25,4]){
    await line(`${W}x${H}_f${f}_m${m}_r${r}`,'yi_bare_img_cap',r,W,H,f,m);}}
if(mode==='nat'){
  for(const t of ['yi_bare_img','yi_bare_img_cap','xia_wrapper_cap'])for(const r of [0.5,0.6667,0.75,1,1.333])await line(`${t}_r${r}`,t,r,960,1280,22,40);}
if(mode==='regress'){for(const t of ['text_only','inline_small']){const x=await run('rg_'+t,body(t,1,'x'),{shots:false});console.log(tag,t,'pages',x.total,JSON.stringify(x.pages[0].dbg.starts.map(Math.round)),JSON.stringify(x.pages[0].dbg.pageWidths.map(Math.round)));}}
await close();
