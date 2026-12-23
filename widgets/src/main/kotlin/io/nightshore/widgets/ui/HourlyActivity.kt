package io.nightshore.widgets.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.nightshore.widgets.data.Detail
import io.nightshore.widgets.data.Hour
import io.nightshore.widgets.data.Sky
import io.nightshore.widgets.data.Style
import io.nightshore.widgets.data.TimeFmt
import io.nightshore.widgets.data.WeatherRepo
import io.nightshore.widgets.data.deg
import io.nightshore.widgets.data.skyLabel
import io.nightshore.widgets.data.skyOf
import io.nightshore.widgets.render.Glyphs
import io.nightshore.widgets.render.Pane
import io.nightshore.widgets.render.WeatherRender

/** Bottom sheet opened by tapping a weather widget: today's summary, then the next 24 hours. */
class HourlyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Opening the sheet is also the manual refresh: widgets update behind it.
        io.nightshore.widgets.widget.Refresher.kick(this, force = true)
        io.nightshore.widgets.render.Ink.load(this)
        setContent { Sheet(onDismiss = { finish() }) }
    }
}

@Composable
private fun Sheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val wx = remember { WeatherRepo.load(ctx) }
    val now = remember { System.currentTimeMillis() }
    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.74f)
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(Ui.sheet)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .navigationBarsPadding()
                .padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.size(38.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Ui.accent.copy(alpha = 0.35f)))
            Spacer(Modifier.height(8.dp))
            if (wx == null) {
                Text("No forecast yet.", color = Ui.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, fontFamily = Ui.inter, modifier = Modifier.padding(top = 32.dp))
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Ui.accent.copy(alpha = 0.14f))
                        .border(1.dp, Ui.accent.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .clickable {
                            runCatching {
                                ctx.startActivity(
                                    android.content.Intent(ctx, MainActivity::class.java)
                                        .setData(android.net.Uri.parse("nightshore://settings?focus=location")),
                                )
                            }
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) { Text("Set location", color = Ui.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = Ui.inter) }
                return@Column
            }
            val fmt = remember { TimeFmt(ctx, TimeFmt.displayZone(ctx, wx.zone)) }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wDp = maxWidth.value
                val header = remember(wDp) {
                    // The widget's own renderer, with both the sparkline and the arc's caption line.
                    WeatherRender.render(ctx, wDp, 178f, Style.TRANSPARENT, wx, false, Detail.ARC, now, static = true).bitmap.asImageBitmap()
                }
                Image(header, contentDescription = "${wx.place} ${deg(wx.temp)} ${skyLabel(wx.code)}", modifier = Modifier.size(maxWidth, 178.dp))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("NEXT 24 HOURS", color = Ui.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp, fontFamily = Ui.inter)
                Spacer(Modifier.weight(1f))
                Text("chance of rain", color = Ui.text2, fontSize = 11.sp, fontFamily = Ui.inter)
            }
            Spacer(Modifier.height(6.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(wx.hoursFrom(now).take(24)) { h -> HourRow(h, fmt, first = h.at <= now) }
                item { Spacer(Modifier.height(18.dp)) }
            }
        }
    }
}

@Composable
private fun HourRow(h: Hour, fmt: TimeFmt, first: Boolean) {
    val ctx = LocalContext.current
    val sky = skyOf(h.code)
    val glyph = remember(sky, h.isDay) { glyphBitmap(ctx, sky, h.isDay) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (first) Ui.accent.copy(alpha = 0.10f) else Color.Transparent)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (first) "Now" else fmt.hourLabel(h.at), color = if (first) Ui.accent else Ui.text2, fontSize = 13.sp,
            fontWeight = if (first) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.width(56.dp), style = Ui.tnum)
        Image(glyph, contentDescription = null, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Text(skyLabel(h.code), color = Ui.text, fontSize = 13.5.sp, modifier = Modifier.weight(1f), maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontFamily = Ui.inter)
        Text(if (h.pop >= 5) "${h.pop}%" else "\u2013", color = if (h.pop >= 30) Color(io.nightshore.widgets.render.Ink.RAIN) else Ui.text2, fontSize = 12.5.sp,
            textAlign = TextAlign.End, modifier = Modifier.width(40.dp), style = Ui.tnum)
        Text(deg(h.temp), color = Ui.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.End,
            modifier = Modifier.width(44.dp), style = Ui.tnum)
    }
}

private fun glyphBitmap(ctx: android.content.Context, sky: Sky, isDay: Boolean) =
    Pane(ctx, 24f, 24f, Style.GLASS).also { Glyphs.weather(it, sky, isDay, 0f, 0f, 24f) }.bitmap.asImageBitmap()
