package com.example.einkreader

import android.util.Base64
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class FigureFitWebViewTest : QaTestBase() {
    @Test
    fun suppliedFitterCoversBothAxesAndCapturesMonsterEpubFiguresAtNativeSize() {
        ready()
        val context = rule.activity
        val module = context.assets.open("figure-fit.js").bufferedReader().use { it.readText() }
        val monsterFigures = monsterFigureMarkup(context.cacheDir)
        val html = figureTestHtml(module)
        val viewRef = AtomicReference<WebView>()
        val loaded = CountDownLatch(1)

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val web = WebView(context).apply {
                settings.javaScriptEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        loaded.countDown()
                    }
                }
            }
            viewRef.set(web)
            context.addContentView(
                web,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )
            web.loadDataWithBaseURL(
                "https://appassets.androidplatform.net/assets/figure-fit-qa/",
                html,
                "text/html",
                "UTF-8",
                null,
            )
        }

        try {
            assertTrue("figure-fit QA WebView did not load", loaded.await(15, TimeUnit.SECONDS))
            val web = viewRef.get()
            val checks = JSONObject(awaitValue(web, "window.__figureFitChecks", "figure-fit assertions"))
            assertTrue("figure-fit regression assertions failed: $checks", checks.optBoolean("all"))
            assertEquals(5, checks.getJSONArray("cases").length())

            val horizontal = renderMonsterPage(web, "horizontal", monsterFigures)
            assertMonsterFigures(horizontal, "horizontal")
            val horizontalShot = Qa.captureVerified("figure-fit-horizontal", emptyList(), emptySet())
            assertEquals(1860, horizontalShot.width)
            assertEquals(2481, horizontalShot.height)

            val vertical = renderMonsterPage(web, "vertical", monsterFigures)
            assertMonsterFigures(vertical, "vertical")
            val verticalShot = Qa.captureVerified("figure-fit-vertical", emptyList(), emptySet())
            assertEquals(1860, verticalShot.width)
            assertEquals(2481, verticalShot.height)
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                viewRef.get()?.let { web ->
                    (web.parent as? ViewGroup)?.removeView(web)
                    web.stopLoading()
                    web.destroy()
                }
            }
        }
    }

    private fun renderMonsterPage(web: WebView, mode: String, markup: String): JSONObject {
        val encoded = Base64.encodeToString(markup.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        evaluate(
            web,
            "window.__monsterResult=null;window.renderMonsterPage('$mode',decodeURIComponent(escape(atob('$encoded'))));'started'",
        )
        return JSONObject(awaitValue(web, "window.__monsterResult", "$mode Monster EPUB figure fit"))
    }

    private fun assertMonsterFigures(result: JSONObject, mode: String) {
        assertEquals(mode, result.optString("mode"))
        assertEquals("Monster EPUB must render both labelled figure cases", 2, result.optInt("count"))
        assertTrue("Monster EPUB captions were clipped or changed: $result", result.optBoolean("captionsComplete"))
        assertTrue("Monster EPUB caption lines crossed a page boundary: $result", result.optBoolean("noCut"))
        assertTrue("Monster EPUB image shape or page bounds were invalid: $result", result.optBoolean("notDeformed"))
        assertTrue("Monster EPUB figure fitting left excessive blank space: $result", result.optBoolean("noBlank"))
        assertTrue("Monster EPUB figure fitting left an overflow/crop failure: $result", result.optBoolean("clear"))
        val actions = result.getJSONArray("actions")
        assertEquals(2, actions.length())
        for (i in 0 until actions.length()) assertEquals("shrink", actions.getString(i))
    }

    private fun monsterFigureMarkup(cacheDir: File): String {
        val epub = File(cacheDir, "qa-monster-figure-fit.epub")
        MonsterEpub.create(epub)
        return try {
            ZipFile(epub).use { zip ->
                val chapter = zip.getInputStream(zip.getEntry("OEBPS/c1.xhtml"))
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
                val doc = Jsoup.parse(chapter)
                listOf("qa-horizontal-landscape", "qa-vertical-portrait").joinToString("\n") { id ->
                    val figure = requireNotNull(doc.selectFirst("figure#$id")) { "Missing Monster EPUB fixture $id" }
                    val image = requireNotNull(figure.selectFirst("img")) { "Missing image in Monster EPUB fixture $id" }
                    val imagePath = "OEBPS/${image.attr("src")}".removePrefix("OEBPS/OEBPS/")
                    val bytes = zip.getInputStream(requireNotNull(zip.getEntry(imagePath))).use { it.readBytes() }
                    image.attr("src", "data:image/png;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}")
                    figure.outerHtml()
                }
            }
        } finally {
            epub.delete()
        }
    }

    private fun awaitValue(web: WebView, expression: String, label: String): String {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (System.nanoTime() < deadline) {
            val value = evaluate(web, expression)
            if (value != "null" && value != "undefined") return value
            Thread.sleep(100)
        }
        throw AssertionError("timed out waiting for $label")
    }

    private fun evaluate(web: WebView, expression: String): String {
        val result = AtomicReference<String>("null")
        val complete = CountDownLatch(1)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            web.evaluateJavascript(expression) { value ->
                result.set(value ?: "null")
                complete.countDown()
            }
        }
        assertTrue("WebView JavaScript evaluation timed out", complete.await(5, TimeUnit.SECONDS))
        return result.get()
    }

    private fun figureTestHtml(module: String): String = """
        <!doctype html>
        <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>
          html,body{margin:0;padding:0;width:360px;height:600px;overflow:hidden;font:16px/1.2 sans-serif}
          figure{margin:0;break-inside:avoid;overflow:visible}
          img{display:block}figcaption{font:16px/1.2 sans-serif;white-space:normal}
          body.vertical figure{display:block;box-sizing:border-box;width:520px;max-width:360px;margin:0;overflow:hidden}
          body.vertical .hbox{display:inline-block;box-sizing:border-box;width:520px;max-width:360px;writing-mode:horizontal-tb;text-align:center;text-indent:0;max-height:600px;vertical-align:top;margin:0;overflow:hidden;break-inside:avoid}
          body.vertical .hbox img{display:block;margin:0 auto;max-width:none;max-height:none;width:auto;height:auto;object-fit:contain}
          body.vertical .hbox figcaption{display:block;box-sizing:border-box;width:100%;writing-mode:horizontal-tb;text-align:center;white-space:normal;overflow-wrap:break-word;word-break:break-word;font-size:.85em;line-height:1.5;margin:.35em 0 0}
        </style><script>$module</script></head><body></body>
        <script>
        (function(){
          var specs=[
            {name:'horizontal-good',axis:'x',vertical:false,nw:160,nh:80,iw:160,ih:80,fw:160,caption:'Good figure caption END.',expected:['none']},
            {name:'horizontal-overflow',axis:'x',vertical:false,nw:800,nh:200,iw:520,ih:130,fw:520,caption:'Horizontal overflow caption END.',expected:['shrink']},
            {name:'horizontal-long-caption',axis:'x',vertical:false,nw:800,nh:200,iw:220,ih:55,fw:360,caption:'',expected:['spill']},
            {name:'vertical-x-overflow',axis:'x',vertical:true,nw:200,nh:800,iw:200,ih:800,fw:200,caption:'Vertical x-axis caption END.',expected:['shrink']},
            {name:'vertical-y-overflow',axis:'y',vertical:true,nw:200,nh:800,iw:200,ih:800,fw:200,caption:'Vertical y-axis caption END.',expected:['shrink']}
          ];
          var longCaption=Array(90).join('完整 caption 保留測試文字，沒有裁切。')+' COMPLETE END.';
          specs[2].caption=longCaption;
          function options(spec,w,h){
            var bounds=document.body.getBoundingClientRect();
            return {pageAxis:spec.axis,columnGap:spec.vertical&&spec.axis==='x'?0:20,
              pageLeft:spec.vertical?bounds.right-w:bounds.left,pageTop:bounds.top,
              pageRight:spec.vertical?bounds.right:bounds.left+w};
          }
          function pageColumn(rect,vertical,axis,gap){
            var cx=rect.left+rect.width/2,cy=rect.top+rect.height/2,pageRight=document.body.getBoundingClientRect().right;
            if(!vertical)return Math.floor((cx+gap/2)/(360+gap));
            if(axis==='x')return Math.floor((pageRight-cx+gap/2)/(360+gap));
            return Math.floor((cy+gap/2)/(600+gap));
          }
          function insidePage(rect,vertical,axis,gap,el){
            var k=pageColumn(rect,vertical,axis,gap),l,pageRight=document.body.getBoundingClientRect().right;
            if(!vertical){var x=k*(360+gap);l={s:rect.top,e:rect.bottom,a:rect.left-x,b:rect.right-x};}
            else{var right=pageRight-(axis==='x'?k*(360+gap):0),top=axis==='y'?k*(600+gap):0;l={s:right-rect.right,e:right-rect.left,a:rect.top-top,b:rect.bottom-top};}
            if(l.s < -2||l.e > (vertical?360:600)+2||l.a < -2||l.b > (vertical?600:360)+2)return false;
            for(;el&&el!==document.body;el=el.parentElement){var style=getComputedStyle(el);if(style.overflowX==='visible'&&style.overflowY==='visible')continue;var box=el.getBoundingClientRect();if(rect.top<box.top-2||rect.bottom>box.bottom+2||rect.left<box.left-2||rect.right>box.right+2)return false;}
            return true;
          }
          function textRects(el){var out=[],walker=document.createTreeWalker(el,NodeFilter.SHOW_TEXT),node;
            while((node=walker.nextNode())){if(!node.nodeValue.trim())continue;var range=document.createRange();range.selectNodeContents(node);var rects=range.getClientRects();if(!rects.length)out.push(null);for(var i=0;i<rects.length;i++)out.push(rects[i]);}
            return out;
          }
          function setup(spec,done){
            document.body.className=spec.vertical?'vertical':'';
            document.body.style.cssText='margin:0;padding:0;width:360px;height:600px;overflow:hidden;writing-mode:'+(spec.vertical?'vertical-rl':'horizontal-tb')+';'+
              ((spec.axis==='y'||!spec.vertical)?'column-width:360px;column-gap:20px;column-fill:auto;':'');
            document.body.innerHTML='';
            var figure=document.createElement('figure');figure.id=spec.name;figure.style.cssText='width:'+spec.fw+'px;margin:0;overflow:visible';
            var image=document.createElement('img');image.style.cssText='width:'+spec.iw+'px;height:'+spec.ih+'px;object-fit:contain';
            image.src='data:image/svg+xml;charset=utf-8,'+encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="'+spec.nw+'" height="'+spec.nh+'"><rect width="100%" height="100%" fill="#000"/></svg>');
            var caption=document.createElement('figcaption');caption.textContent=spec.caption;caption.style.cssText='font:16px/1.2 sans-serif;overflow:visible';
            figure.appendChild(image);figure.appendChild(caption);document.body.appendChild(figure);
            (function waitImage(){if(!image.complete||!image.naturalWidth){setTimeout(waitImage,10);return;}done(figure,image,caption);})();
          }
          function testSpec(spec,done){setup(spec,function(figure,image,caption){
            var originalText=caption.textContent,originalFont=getComputedStyle(caption).fontSize,originalMarkup=document.body.innerHTML;
            var report=fitFigures(document,360,600,options(spec,360,600));
            var entry=report[0],first=image.getBoundingClientRect();
            var firstW=first.width,firstH=first.height;
            fitFigures(document,300,500,options(spec,300,500));
            fitFigures(document,360,600,options(spec,360,600));
            var finalRect=image.getBoundingClientRect();
            var failures=(entry&&entry.after&&entry.after.failures)||[];
            var clear=failures.every(function(f){return f==='split';});
            var fit=getComputedStyle(image).objectFit,ratio=image.naturalWidth/image.naturalHeight;
            var shape=fit==='contain'||Math.abs(finalRect.width-finalRect.height*ratio)<=Math.max(1.5,finalRect.width*.02);
            var noCut=textRects(caption).every(function(rect){return rect&&insidePage(rect,spec.vertical,spec.axis,options(spec,360,600).columnGap,caption);});
            var notDeformed=shape&&fit!=='cover'&&insidePage(finalRect,spec.vertical,spec.axis,options(spec,360,600).columnGap,image.parentElement);
            var noBlank=entry&&entry.after&&entry.after.blank<=(spec.vertical?360:600)*.25;
            done({name:spec.name,axis:spec.vertical?'vertical-'+spec.axis:'horizontal-'+spec.axis,
              action:entry&&entry.action,expected:spec.expected,
              complete:caption.textContent===originalText&&getComputedStyle(caption).fontSize===originalFont&&/END\.$/.test(caption.textContent)&&noCut,
              noCut:noCut&&clear,notDeformed:notDeformed,noBlank:noBlank,
              untouched:spec.name!=='horizontal-good'||(entry.action==='none'&&document.body.innerHTML===originalMarkup),
              reset:Math.abs(finalRect.width-firstW)<2&&Math.abs(finalRect.height-firstH)<2});
          });}
          function all(i,rows){if(i>=specs.length){
              var axes=rows.map(function(r){return r.axis;});
              window.__figureFitChecks={cases:rows,all:rows.length===5&&rows.every(function(r){return r.expected.indexOf(r.action)>=0&&r.complete&&r.noCut&&r.notDeformed&&r.noBlank&&r.untouched&&r.reset;})&&axes.indexOf('vertical-x')>=0&&axes.indexOf('vertical-y')>=0};
              return;}
            testSpec(specs[i],function(row){rows.push(row);all(i+1,rows);});}
          all(0,[]);
          window.renderMonsterPage=function(mode,markup){
            var vertical=mode==='vertical';
            document.body.className=vertical?'vertical':'';
            document.body.style.cssText='margin:0;padding:0;width:360px;height:600px;overflow:hidden;writing-mode:'+(vertical?'vertical-rl':'horizontal-tb')+';'+
              (vertical?'':'column-width:360px;column-gap:20px;column-fill:auto;');
            document.body.innerHTML=markup;
            if(vertical)Array.prototype.forEach.call(document.querySelectorAll('figure'),function(figure){
              figure.classList.add('hfig');
              var box=document.createElement('div');box.className='hbox';
              while(figure.firstChild)box.appendChild(figure.firstChild);
              figure.appendChild(box);
            });
            var images=Array.prototype.slice.call(document.querySelectorAll('img'));
            (function waitImages(){
              if(images.some(function(image){return !image.complete||!image.naturalWidth;})){setTimeout(waitImages,10);return;}
              var figures=Array.prototype.slice.call(document.querySelectorAll('figure'));
              var originals=figures.map(function(figure){var cap=figure.querySelector('figcaption');return {text:cap?cap.textContent:'',font:cap?getComputedStyle(cap).fontSize:''};});
              var bounds=document.body.getBoundingClientRect();
              var report=fitFigures(document,360,600,{pageAxis:'x',columnGap:vertical?0:20,
                pageLeft:vertical?bounds.right-360:bounds.left,pageTop:bounds.top,
                pageRight:vertical?bounds.right:bounds.left+360});
              var captionsComplete=figures.length===2&&figures.every(function(figure,i){var cap=figure.querySelector('figcaption');return cap&&cap.textContent===originals[i].text&&getComputedStyle(cap).fontSize===originals[i].font&&/END\.$/.test(cap.textContent.trim());});
              var noCut=figures.length===2&&figures.every(function(figure){var cap=figure.querySelector('figcaption');return cap&&textRects(cap).every(function(rect){return rect&&insidePage(rect,vertical,'x',vertical?0:20,cap);});});
              var notDeformed=images.length===2&&images.every(function(image){var rect=image.getBoundingClientRect(),ratio=image.naturalWidth/image.naturalHeight,fit=getComputedStyle(image).objectFit,shape=fit==='contain'||(fit!=='cover'&&Math.abs(rect.width-rect.height*ratio)<=Math.max(1.5,rect.width*.02));return shape&&insidePage(rect,vertical,'x',vertical?0:20,image.parentElement);});
              var noBlank=report.length===2&&report.every(function(entry){return entry.after&&entry.after.blank<=(vertical?360:600)*.25;});
              var clear=report.length===2&&report.every(function(entry){return entry.after&&entry.after.failures.every(function(f){return f==='split';});});
              window.__monsterResult={mode:mode,count:report.length,actions:report.map(function(entry){return entry.action;}),captionsComplete:captionsComplete,noCut:noCut,notDeformed:notDeformed,noBlank:noBlank,clear:clear};
              var label=document.createElement('div');label.textContent='Monster EPUB '+mode+' | landscape + portrait | captions END.';
              label.style.cssText='position:fixed;left:12px;bottom:12px;background:#fff;border:2px solid #000;padding:8px;font:18px sans-serif;z-index:9999';
              document.body.appendChild(label);document.body.style.transform='scale(2.2)';document.body.style.transformOrigin='top left';
            })();
          };
        })();
        </script></html>
    """.trimIndent()
}
