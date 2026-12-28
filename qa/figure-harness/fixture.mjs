import {launch,close,run} from './harness.mjs';
import fs from 'fs';
const tag=process.env.FIX==='1'?'FIT':'BASE';
const cases=JSON.parse(fs.readFileSync('fx/CASES.json','utf8'));
const css=fs.readFileSync('fx/OEBPS/style.css','utf8');
const a=+(process.env.FROM||0), b=+(process.env.TO||cases.length);
await launch(); const out=[];
for(const c of cases.slice(a,b)){
  let x=fs.readFileSync('fx/OEBPS/'+c.file,'utf8'); x=x.slice(x.indexOf('<div class="sec">'),x.lastIndexOf('</div>')+6);
  x=x.replace(/src="images\/([^"]+)"/g,(m,n)=>'src="data:image/png;base64,'+fs.readFileSync('fx/OEBPS/images/'+n).toString('base64')+'"');
  let r; try{ r=await run(`fx_${tag}_${c.id}`,x,{shots:!!process.env.SHOTS,opts:{extraCss:css}}); }catch(e){out.push({id:c.id,err:String(e)});continue;}
  const pg=r.pages,d=pg[0].dbg; const hint=Object.keys(d.hintPages||{}).length,narrow=d.pageWidths.slice(0,-1).filter(w=>w<d.pw*0.5).length;
  const hasCap=c.caption_chars>0;
  const same=pg.some(p=>p.h3&&p.h3.full&&p.img&&p.img.full&&(!hasCap||!p.cap||p.cap.full)&&p.b0&&p.b0.inter);
  const capFull=!hasCap||pg.some(p=>p.cap&&p.cap.full), capPart=pg.some(p=>p.cap&&p.cap.inter&&!p.cap.full), imgPart=pg.some(p=>p.img&&p.img.inter&&!p.img.full);
  const im=pg.find(p=>p.img&&p.img.nat); const dist=im?Math.abs((im.img.w/im.img.h)/(im.img.nat[0]/im.img.nat[1])-1)*100:0;
  out.push({id:c.id,group:c.group,expect:c.expect,pages:r.total,same,capFull,capPart,imgPart,stranded:hint+narrow,zoom:pg.some(p=>p.zoom),dist:+dist.toFixed(2),img:im?Math.round(im.img.w)+'x'+Math.round(im.img.h):'-'});
}
fs.writeFileSync(`out/fx_${tag}_${a}_${b}.json`,JSON.stringify(out));
const ok=o=>!o.err&&o.same&&o.capFull&&!o.capPart&&!o.imgPart&&o.stranded===0&&o.dist<1;
console.log(tag,`cases ${a}-${b}:`,out.filter(ok).length+'/'+out.length,'pass');
await close();
