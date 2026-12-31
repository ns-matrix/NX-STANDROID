package com.nxmatrix.standby.ui

import android.appwidget.AppWidgetHostView
import android.text.format.DateFormat
import android.view.ViewGroup
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nxmatrix.standby.live.AiEyeState
import java.util.Date
import kotlinx.coroutines.delay

@Composable
fun StandByScreen(
    widgetIds: List<Int>,
    state: AiEyeState,
    level: Float,
    message: String?,
    createWidgetView: (Int) -> AppWidgetHostView?,
    onAddWidget: () -> Unit,
    onRemoveWidget: (Int) -> Unit,
    onToggleLive: () -> Unit,
) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
    }
    val timeFormat = remember { DateFormat.getTimeFormat(context) }
    // Nudge the layout every minute to reduce OLED burn-in.
    val shift = ((now / 60_000) % 5).toInt() - 2

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AiEye(state, level, Modifier.fillMaxSize())
        Row(
            modifier = Modifier.fillMaxSize().padding(24.dp).offset(shift.dp, shift.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            WidgetPanel(
                widgetIds,
                createWidgetView,
                onAddWidget,
                onRemoveWidget,
                Modifier.weight(1f).fillMaxHeight(),
            )
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        timeFormat.format(Date(now)),
                        fontSize = 64.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                    )
                    Text(
                        DateFormat.format("EEEE, d MMMM", now).toString(),
                        color = Color(0xFF94A3B8),
                        fontSize = 18.sp,
                    )
                }
                if (message != null) Text(message, color = Color(0xFFFCA5A5))
                Button(onClick = onToggleLive) {
                    Text(
                        if (state == AiEyeState.IDLE) "Talk to Gemini"
                        else "Stop (${state.name.lowercase()})",
                    )
                }
            }
        }
    }
}

/** Swipeable pages, one widget per page. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WidgetPanel(
    ids: List<Int>,
    createView: (Int) -> AppWidgetHostView?,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    modifier: Modifier,
) {
    val pager = rememberPagerState { ids.size }
    Surface(modifier, color = Color(0x66121212), shape = RoundedCornerShape(24.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (ids.isEmpty()) {
                    Text("No widgets yet", color = Color(0xFF94A3B8))
                } else {
                    HorizontalPager(pager, Modifier.fillMaxSize(), key = { ids[it] }) { page ->
                        AndroidView(
                            factory = { context ->
                                android.widget.FrameLayout(context).apply {
                                    createView(ids[page])?.let { view ->
                                        (view.parent as? ViewGroup)?.removeView(view)
                                        addView(view)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize().padding(12.dp),
                        )
                    }
                }
            }
            Row {
                TextButton(onClick = onAdd) { Text("Add widget") }
                if (ids.isNotEmpty()) {
                    TextButton(onClick = {
                        ids.getOrNull(pager.currentPage)?.let(onRemove)
                    }) { Text("Remove") }
                }
            }
        }
    }
}
