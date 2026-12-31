package com.nxmatrix.standby.ui

import com.nxmatrix.standby.Board
import androidx.compose.foundation.layout.imePadding
import android.appwidget.AppWidgetHostView
import android.text.format.DateFormat
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.nxmatrix.standby.logic.Mood
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nxmatrix.standby.live.AiEyeState
import com.nxmatrix.standby.logic.Gaze
import com.nxmatrix.standby.messages.Message
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val PAGES = listOf("home", "widgets", "web", "messages", "board")

/** Everything the screen shows. */
data class ScreenState(
    val widgetIds: List<Int>,
    val ai: AiEyeState,
    val level: Float,
    val gaze: Gaze?,
    val theme: Int,
    val notice: String?,
    val audioLabel: String,
    val webUrl: String?,
    val messages: List<Message>,
    val drafts: Map<Int, String>,
    val locked: Boolean,
    val busy: Boolean,
    val reviewId: Int?,
    val mood: Mood,
    val panelUrl: String?,
    val answer: String?,
)

/** Everything the user can do. */
interface ScreenActions {
    fun widgetView(id: Int): AppWidgetHostView?
    fun addWidget()
    fun removeWidget(id: Int)
    fun toggleLive()
    fun cycleAudio()
    fun nextTheme()
    fun unlock()
    fun speak(message: Message? = null, confirm: Boolean = false)
    fun command(text: String)
    fun draft(message: Message)
    fun editDraft(id: Int, text: String)
    fun send(message: Message)
    fun closePanel()
    fun closeAnswer()
    fun shareAnswer()
    fun showDayRecord()
}

@Composable
fun StandByScreen(state: ScreenState, pager: PagerState, actions: ScreenActions) {
    var happy by remember { mutableStateOf(false) }
    var pokes by remember { mutableLongStateOf(0L) }
    // Smile for a moment when tapped or when a new message arrives.
    LaunchedEffect(pokes, state.messages.firstOrNull()?.id) {
        if (pokes > 0 || state.messages.isNotEmpty()) {
            happy = true
            delay(1800)
            happy = false
        }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000 - now % 1000)
        }
    }
    // Nudge the layout every minute to reduce OLED burn-in.
    val shift = ((now / 60_000) % 5).toInt() - 2

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // The eyes stay behind every page and fade back where there is content.
        Box(Modifier.fillMaxSize()) {
            if (pager.currentPage != PAGES.indexOf("web")) {
                AiEye(state.ai, state.level, state.gaze, happy, state.theme, state.mood, Modifier.fillMaxSize())
            }
            if (pager.currentPage != 0) {
                Box(Modifier.fillMaxSize().background(Color(0xAA000000)))
            }
        }
        Column(Modifier.fillMaxSize().imePadding().offset(shift.dp, shift.dp)) {
            Row(Modifier.weight(1f)) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxSize(),
                        // A web page needs horizontal swipes itself; use the dots there.
                        userScrollEnabled = pager.currentPage != PAGES.indexOf("web"),
                    ) { page ->
                        if (state.locked && PAGES[page] in listOf("messages", "board")) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Button(onClick = actions::unlock) { Text("Unlock to view") }
                            }
                        } else when (PAGES[page]) {
                            "board" -> BoardPage(actions)
                            "home" -> Home(state, now, actions) { pokes++ }
                            "widgets" -> Widgets(state.widgetIds, actions)
                            "web" -> WebPanel(state.webUrl)
                            else -> Messages(state, actions)
                        }
                    }
                    if (!state.locked && state.answer != null) {
                        AnswerCard(state.answer, actions, Modifier.align(Alignment.BottomStart))
                    }
                }
                // Half-screen browser for searches.
                if (!state.locked && state.panelUrl != null) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        TextButton(onClick = actions::closePanel) { Text("Close browser") }
                        Box(Modifier.weight(1f)) { WebPanel(state.panelUrl) }
                    }
                }
            }
            if (!state.locked && !state.notice.isNullOrBlank()) {
                Text(state.notice, Modifier.padding(horizontal = 20.dp),
                    color = Color(0xFFFCD34D), maxLines = 2)
            }
            BottomBar(state, pager, actions)
        }
    }
}

@Composable
private fun Home(state: ScreenState, now: Long, actions: ScreenActions, onPoke: () -> Unit) {
    val context = LocalContext.current
    val timeFormat = remember { DateFormat.getTimeFormat(context) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { onPoke() } }
            .pointerInput(Unit) {
                var dragged = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onDragEnd = { if (kotlin.math.abs(dragged) > 100f) actions.nextTheme() },
                ) { _, amount -> dragged += amount }
            }
            .padding(24.dp),
    ) {
        if (!state.locked) {
            val widget = Board.entries.firstOrNull { it.kind == "widget" }
            if (widget != null) {
                Surface(Modifier.align(Alignment.TopStart).fillMaxWidth(0.35f),
                    color = Color(0xDD132331), shape = RoundedCornerShape(18.dp)) {
                    Text(widget.text, Modifier.padding(14.dp), color = Color(0xFF81E6D9), maxLines = 3)
                }
            }
        }
        Column(Modifier.align(Alignment.TopEnd), horizontalAlignment = Alignment.End) {
            AnimatedContent(
                targetState = timeFormat.format(Date(now)),
                transitionSpec = {
                    slideInVertically { it } togetherWith slideOutVertically { -it }
                },
                label = "clock",
            ) { time ->
                Text(time, fontSize = 56.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Text(DateFormat.format("EEEE, d MMMM", now).toString(), color = Color(0xFF94A3B8))
        }
    }
}

@Composable
private fun Widgets(ids: List<Int>, actions: ScreenActions) {
    val pager = rememberPagerState { ids.size }
    Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (ids.isEmpty()) {
                Text("No widgets yet", color = Color(0xFF94A3B8))
            } else {
                // Swipe up or down between widgets.
                VerticalPager(pager, Modifier.fillMaxSize(), key = { ids[it] }) { page ->
                    AndroidView(
                        factory = { context ->
                            FrameLayout(context).apply {
                                actions.widgetView(ids[page])?.let { view ->
                                    (view.parent as? ViewGroup)?.removeView(view)
                                    addView(view)
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        Row {
            TextButton(onClick = actions::addWidget) { Text("Add widget") }
            if (ids.isNotEmpty()) {
                TextButton(onClick = {
                    ids.getOrNull(pager.currentPage)?.let(actions::removeWidget)
                }) { Text("Remove") }
            }
        }
    }
}

@Composable
private fun Messages(state: ScreenState, actions: ScreenActions) {
    var command by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(state.reviewId) {
        val index = state.messages.indexOfFirst { it.id == state.reviewId }
        if (index >= 0) list.scrollToItem(index)
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.messages.isEmpty()) {
                item { Text("New WhatsApp messages appear here", color = Color(0xFF94A3B8)) }
            }
            items(state.messages, key = { it.id }) { message ->
                Surface(color = Color(0xCC111827), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().animateContentSize().padding(12.dp)) {
                        Text(message.sender, fontWeight = FontWeight.Bold, color = Color.White)
                        Text(message.text, color = Color(0xFFCBD5E1))
                        val draft = state.drafts[message.id]
                        if (draft != null) {
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { actions.editDraft(message.id, it) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (message.canReply) {
                            Row {
                                TextButton(onClick = { actions.draft(message) }) { Text("AI reply") }
                                TextButton(onClick = { actions.speak(message) }) { Text("Dictate") }
                                if (draft == null) {
                                    TextButton(onClick = { actions.editDraft(message.id, "") }) {
                                        Text("Write")
                                    }
                                } else {
                                    TextButton(onClick = { actions.speak(message, true) }, enabled = draft.isNotBlank()) {
                                        Text("Voice confirm")
                                    }
                                    Button(onClick = { actions.send(message) }, enabled = draft.isNotBlank()) { Text("Send") }
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = command,
                onValueChange = { command = it },
                label = { Text("Ask or command the AI") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(enabled = !state.busy && command.isNotBlank(), onClick = {
                actions.command(command)
                command = ""
            }) { Text(if (state.busy) "Working…" else "Go") }
        }
    }
}

@Composable
private fun BottomBar(state: ScreenState, pager: PagerState, actions: ScreenActions) {
    val scope = rememberCoroutineScope()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = actions::cycleAudio) { Text("Audio: ${state.audioLabel}") }
        Text(PAGES[pager.currentPage].replaceFirstChar { it.uppercase() },
            modifier = Modifier.weight(1f), maxLines = 1, color = Color(0xFFB9CEE5))
        PAGES.indices.forEach { index ->
            val width by animateDpAsState(
                if (index == pager.currentPage) 28.dp else 10.dp,
                label = "dot",
            )
            Box(
                Modifier
                    .clickable { scope.launch { pager.animateScrollToPage(index) } }
                    .padding(horizontal = 6.dp, vertical = 14.dp)
                    .width(width)
                    .height(10.dp)
                    .background(Color(0xFF60A5FA), CircleShape),
            )
        }
        TextButton(onClick = { actions.speak() }) { Text("Speak") }
        Button(onClick = actions::toggleLive) {
            Text(if (state.ai == AiEyeState.IDLE) "Live" else "Stop (${state.ai.name.lowercase()})")
        }
    }
}

@Composable
private fun BoardPage(actions: ScreenActions) {
    var value by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }
    var every by remember { mutableStateOf(0) }
    val entries = Board.entries.sortedBy { it.done }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("My board  ·  ${entries.count { it.kind == "task" && !it.done }} pending",
                fontSize = 21.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(),
                label = { Text("Write something") }, maxLines = 3)
            Row {
                listOf("note", "task", "widget").forEach { kind ->
                    TextButton(enabled = value.isNotBlank(), onClick = {
                        feedback = Board.add(kind, value, every = every)
                        if (feedback.startsWith("Saved")) value = ""
                    }) { Text("+ $kind") }
                }
            }
            Row {
                TextButton(onClick = {
                    every = when (every) { 0 -> 30; 30 -> 60; 60 -> 120; else -> 0 }
                }) { Text(if (every == 0) "Task check-ins: off" else "Check in every $every min") }
                TextButton(onClick = actions::showDayRecord) { Text("Day record") }
            }
            Text(feedback.ifEmpty { "Speak to set reminders or alarms. Your newest widget appears on Home." },
                color = Color(0xFF94A3B8))
        }
        items(entries, key = { it.id }) { entry ->
            Surface(Modifier.fillMaxWidth().animateItem(), shape = RoundedCornerShape(16.dp),
                color = Color(0xEE111D2C)) {
                Column(Modifier.padding(12.dp)) {
                    Column(Modifier.fillMaxWidth()) {
                        val due = if (entry.due > 0) DateFormat.format(" · d MMM HH:mm", entry.due) else ""
                        Text(entry.kind.uppercase() + due + if (entry.done) " · DONE" else "",
                            color = Color(0xFF81E6D9), fontSize = 12.sp)
                        Text(entry.text, color = if (entry.done) Color.Gray else Color.White)
                    }
                    Row {
                        if (entry.kind == "task") {
                            // Type the progress in the box above, then tap this.
                            if (!entry.done) {
                                TextButton(enabled = value.isNotBlank(), onClick = {
                                    feedback = Board.update(entry.id, value)
                                    value = ""
                                }) { Text("Log update") }
                            }
                            TextButton(onClick = { feedback = Board.complete(entry.id, !entry.done) }) {
                                Text(if (entry.done) "Reopen" else "Complete")
                            }
                        }
                        TextButton(onClick = { Board.remove(entry); feedback = "Removed" }) { Text("Remove") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnswerCard(text: String, actions: ScreenActions, modifier: Modifier) {
    Surface(modifier.padding(12.dp).fillMaxWidth(), color = Color(0xF2111D2C), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(
                text,
                Modifier.weight(1f, fill = false).heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                color = Color.White,
            )
            Row {
                TextButton(onClick = actions::closeAnswer) { Text("Close") }
                TextButton(onClick = actions::shareAnswer) { Text("Share") }
            }
        }
    }
}
