import {launch,close,run,body} from './harness.mjs';
import fs from 'fs';
await launch();
const x=await run(`band_${process.env.FIX}`,body('yi_bare_img_cap',4,'4:1'),{});
fs.writeFileSync(`out/band_${process.env.FIX}.json`,JSON.stringify(x.pages.map(p=>({pg:p.pg,img:p.img,cap:p.cap,vp:p.vp,w:p.dbg.pageWidths[p.pg]}))));
await close();
