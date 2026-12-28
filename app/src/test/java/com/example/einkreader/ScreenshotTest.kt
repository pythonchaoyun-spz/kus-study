package com.example.einkreader
import app.cash.paparazzi.Paparazzi
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import org.junit.Rule
import org.junit.Test
class ScreenshotTest {
 @get:Rule val paparazzi = Paparazzi(deviceConfig = app.cash.paparazzi.DeviceConfig.PIXEL_5)
 @Composable fun Screen(title:String, lines:List<String>) {
   Column(Modifier.fillMaxSize().background(Color.White).padding(24.dp), verticalArrangement=Arrangement.spacedBy(16.dp)) {
     Text(title, fontSize=32.sp, fontWeight=FontWeight.Bold, color=Color.Black)
     lines.forEach { Text(it, fontSize=24.sp, color=Color.Black, modifier=Modifier.fillMaxWidth().border(2.dp,Color.Black).padding(16.dp)) } } }
 @Test fun home() { paparazzi.snapshot { Screen("首頁", listOf("正在讀：射鵰英雄傳 42% 繼續閱讀","今日閱讀 38 分鐘","連續天數 5 天","最近閱讀 四本","Ginny：讀一會兒，歇一會兒。","首頁｜書庫｜設定")) } }
 @Test fun bookmarks() { paparazzi.snapshot { Screen("書籤", listOf("第一章 風雪驚變 · 第 15 頁","第二章 江南七怪 · 第 3 頁","加書籤")) } }
 @Test fun radio() { paparazzi.snapshot { Screen("廣播劇角色", listOf("說書人 · 曉臻","郭靖 · 雲希","黃蓉 · 曉曉")) } }
 @Test fun search() { paparazzi.snapshot { Screen("搜尋", listOf("兩個小傢伙（灰底 #8a8a8a，無黑框）")) } }
}
