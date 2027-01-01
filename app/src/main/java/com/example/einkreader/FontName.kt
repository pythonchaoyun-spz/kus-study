package com.example.einkreader
import java.io.File
object FontName {
 /** Family (name table id 1) of a font file on disk. */
 fun family(file: File): String? = runCatching { family(file.readBytes()) }.getOrNull()
 /** Family (name table id 1) of raw font bytes: works for an asset stream too. */
 fun family(b: ByteArray): String? = runCatching {
  var off=0
  fun u16(o:Int)=((b[o].toInt() and 255) shl 8) or (b[o+1].toInt() and 255)
  fun u32(o:Int)=((b[o].toInt() and 255) shl 24) or ((b[o+1].toInt() and 255) shl 16) or ((b[o+2].toInt() and 255) shl 8) or (b[o+3].toInt() and 255)
  if (b.size>12 && String(b,0,4)=="ttcf") off=u32(12)
  val n=u16(off+4); var nameOff=-1
  for(i in 0 until n){val r=off+12+i*16; if(String(b,r,4)=="name") nameOff=u32(r+8)}
  if(nameOff<0) return null
  val count=u16(nameOff+2); val storage=nameOff+u16(nameOff+4); var best:String?=null
  for(i in 0 until count){val r=nameOff+6+i*12; val plat=u16(r); val id=u16(r+6); if(id!=1) continue
   val len=u16(r+8); val o=storage+u16(r+10); if(o+len>b.size) continue
   val s=if(plat==3||plat==0) String(b,o,len,Charsets.UTF_16BE) else String(b,o,len,Charsets.ISO_8859_1)
   if(s.isNotBlank()){best=s; if(plat==3) break}}
  best
 }.getOrNull()
}
