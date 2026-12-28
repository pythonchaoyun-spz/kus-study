import {launch,close,run,body} from './harness.mjs';
import fs from 'fs';
const tag=process.env.FIX==='1'?'fix':'base';
const W=+process.env.VW||960,H=+process.env.VH||1280;
const types=(process.env.TYPES||'stacy_figure,yi_bare_img,yi_bare_img_cap,xia_wrapper_cap').split(',');
const ratios=(process.env.RATIOS||'0.75,1,1.333,0.5,0.25,2,4').split(',').map(Number);
await launch(); const res=[];
for(const t of types)for(const r of ratios){
  const name=`${tag}_${W}_${t}_${String(r).replace('.','p')}`;
  let x; try{x=await run(name,body(t,r,String(r)),{W,H});}catch(e){res.push({name,err:String(e)});continue;}
  const pg=x.pages;
  const d=pg[0].dbg;const hint=Object.keys(d.hintPages||{}).length;const narrow=d.pageWidths.slice(0,-1).filter(w=>w<d.pw*0.5).length;
  const same=pg.some(p=>p.h3&&p.h3.full&&p.img&&p.img.full&&(!p.cap||p.cap.full)&&p.b0&&p.b0.inter);
  const clip=pg.filter(p=>(p.img&&p.img.inter&&!p.img.full)||(p.cap&&p.cap.inter&&!p.cap.full)||p.units.some(u=>u.sw>u.cw+1||u.sh>u.ch+1)).map(p=>p.pg+1);
  const im=pg.find(p=>p.img&&p.img.nat); const nat=im.img.nat; const dist=Math.abs((im.img.w/im.img.h)/(nat[0]/nat[1])-1)*100;
  res.push({name,t,r,total:x.total,same,hint,narrow,clip,dist:+dist.toFixed(2),imgW:Math.round(im.img.w),imgH:Math.round(im.img.h)});
}
fs.writeFileSync(`out/m_${tag}_${W}.json`,JSON.stringify(res,null,1));
for(const o of res)console.log(o.err?o.name+' ERR '+o.err:`${o.t.padEnd(16)} r=${String(o.r).padEnd(5)} pages=${o.total} samePage=${o.same?'Y':'N'} hintPages=${o.hint} narrowPages=${o.narrow} clip=[${o.clip}] distort=${o.dist}% img=${o.imgW}x${o.imgH}`);
await close();
