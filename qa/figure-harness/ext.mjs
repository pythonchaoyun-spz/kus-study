import {launch,close,run,body} from './harness.mjs';
await launch();
const tag=process.env.FIX==='1'?'FIT':'BASE';
const cases=[]; for(const t of ['yi_longcap','xia_longcap'])for(const n of [220,700])for(const r of [0.75,0.5,1.333])cases.push([t,n,r]);
const only=process.env.ONLY?process.env.ONLY.split(','):null;
for(const [t,n,r] of cases){
  if(only&&!only.includes(`${t}:${n}:${r}`))continue;
  const name=`ext_${tag}_${t}_${n}_${String(r).replace('.','p')}`;
  const x=await run(name,body(`${t}:${n}`,r,String(r)),{});
  const pg=x.pages,d=pg[0].dbg;
  const hint=Object.keys(d.hintPages||{}).length,narrow=d.pageWidths.slice(0,-1).filter(w=>w<d.pw*0.5).length;
  const capFull=pg.some(p=>p.cap&&p.cap.full), capPart=pg.some(p=>p.cap&&p.cap.inter&&!p.cap.full);
  const imgFull=pg.some(p=>p.img&&p.img.full), imgPart=pg.some(p=>p.img&&p.img.inter&&!p.img.full);
  const same=pg.some(p=>p.h3&&p.h3.full&&p.img&&p.img.full&&p.cap&&p.cap.full);
  const zoom=pg.some(p=>p.zoom); const im=pg.find(p=>p.img&&p.img.nat).img;
  console.log(`${tag.padEnd(4)} ${t.padEnd(10)} cap=${String(n).padEnd(3)} r=${String(r).padEnd(5)} pages=${x.total} titleImgCapSamePage=${same?'Y':'N'} capFull=${capFull?'Y':'N'} capPartial=${capPart?'Y':'N'} imgPartial=${imgPart?'Y':'N'} stranded=${hint+narrow} zoomHint=${zoom?'Y':'-'} img=${Math.round(im.w)}x${Math.round(im.h)}`);
}
await close();
