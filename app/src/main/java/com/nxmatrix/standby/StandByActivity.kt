package com.nxmatrix.standby

import android.Manifest
import android.provider.AlarmClock
import android.speech.RecognizerIntent
import com.nxmatrix.standby.logic.Commands
import com.nxmatrix.standby.logic.Rules
import android.app.ActivityManager
import android.app.KeyguardManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nxmatrix.standby.ai.Assistant
import com.nxmatrix.standby.ai.ToolExecutor
import com.nxmatrix.standby.camera.FaceTracker
import com.nxmatrix.standby.live.AiEyeState
import com.nxmatrix.standby.live.GeminiLiveClient
import com.nxmatrix.standby.logic.AudioRoute
import com.nxmatrix.standby.logic.Gaze
import com.nxmatrix.standby.logic.Helpers
import com.nxmatrix.standby.messages.Message
import com.nxmatrix.standby.messages.MessageHub
import com.nxmatrix.standby.ui.PAGES
import com.nxmatrix.standby.ui.ScreenActions
import com.nxmatrix.standby.ui.ScreenState
import com.nxmatrix.standby.ui.StandByScreen
import org.json.JSONObject

class StandByActivity : ComponentActivity(), ScreenActions, ToolExecutor {

    private lateinit var settings: Settings
    private lateinit var widgetManager: AppWidgetManager
    private lateinit var widgetHost: AppWidgetHost
    private val widgetViews = mutableMapOf<Int, AppWidgetHostView>()

    private var widgetIds by mutableStateOf(emptyList<Int>())
    private var showPicker by mutableStateOf(false)
    private var aiState by mutableStateOf(AiEyeState.IDLE)
    private var level by mutableFloatStateOf(0f)
    private var notice by mutableStateOf<String?>(null)
    private var gaze by mutableStateOf<Gaze?>(null)
    private var eyePalette by mutableIntStateOf(0)
    private var route by mutableStateOf(AudioRoute.AUTO)
    private var webUrl by mutableStateOf<String?>(null)
    private var requestedPage by mutableStateOf<Int?>(null)
    private val drafts = mutableStateMapOf<Int, String>()
    private var live by mutableStateOf<GeminiLiveClient?>(null)
    private val tilt = com.nxmatrix.standby.logic.HeadGesture()
    private var tiltProgress by mutableFloatStateOf(0f)
    private var speaking by mutableStateOf(false)
    private var currentPage = 0
    private var wakeStatus by mutableStateOf("")
    private var voiceDraft: Message? = null
    private var asking by mutableStateOf(false)
    private val voiceTimer = android.os.Handler(android.os.Looper.getMainLooper())
    private var epoch = 0
    private val wake by lazy {
        WakeListener(this, ::canListen, { wakeStatus = it }, ::wakeWords) {
            notice = it
            asking = false
        }
    }

    private fun canListen() = com.nxmatrix.standby.audio.Speaker.activePlayers.intValue == 0 &&
        settings.wakeEnabled && granted(Manifest.permission.RECORD_AUDIO) &&
        hasWindowFocus() && !isLocked() && !busy && !speaking && live == null &&
        !showPicker && speechTarget == null &&
        lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)

    private fun syncWake() {
        if (!::settings.isInitialized || asking) return
        if (canListen()) wake.resume() else wake.stop()
    }

    private fun cancelVoice() {
        epoch++
        voiceTimer.removeCallbacksAndMessages(null)
        asking = false
        voiceDraft = null
        wake.stop()
    }

    private fun wakeWords(words: String) {
        val command = Commands.wakeCommand(words, settings.wakePhrase)
            ?: if (words.trimEnd('.', '!').equals("go live", true)) "go live" else return
        wake.stop()
        if (command.isBlank()) {
            notice = "What can I do?"
            wake.once { runVoice(it) }
        } else runVoice(command)
    }

    private fun runVoice(command: String) {
        if (!canListen()) return
        when {
            command.isBlank() -> notice = "No command heard"
            command.trimEnd('.', '!').equals("go live", true) -> toggleLive()
            else -> processCommand(command, true)
        }
        syncWake()
    }

    private fun reviewByVoice(message: Message) {
        val words = drafts[message.id] ?: return
        if (!canListen() || words.isBlank() || MessageHub.find(message.id) !== message) return
        cancelVoice()
        val token = epoch
        asking = true
        speaker.stop()
        notice = "Review the reply to ${message.sender}"
        voiceTimer.postDelayed({
            if (token == epoch && asking) {
                cancelVoice()
                notice = "Review timed out. Nothing sent."
                syncWake()
            }
        }, 60000)
        speaker.say("To ${message.sender}. $words. Say confirm send, or cancel.", route) {
            if (token != epoch) return@say
            voiceTimer.postDelayed({
                if (token != epoch || !canListen()) return@postDelayed
                notice = "Say confirm send or cancel"
                wake.once { reply ->
                    val valid = token == epoch && canListen() && MessageHub.find(message.id) === message &&
                        drafts[message.id] == words && Commands.voiceApproval(reply)
                    cancelVoice()
                    if (valid) send(message) else notice = "Nothing sent. Review the draft."
                    syncWake()
                }
            }, 550)
        }
    }

    private var onHome = true
    private var tracker: FaceTracker? = null

    /** Widget being bound or configured; survives activity recreation. */
    private var pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var openedByCharger = false

    private val bindWidget =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) configureOrAdd(pendingId) else discardPending()
        }

    private val askMicrophone =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startLive() else notice = "Microphone permission is needed"
        }

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (openedByCharger && intent.action == Intent.ACTION_POWER_DISCONNECTED) {
                unpin()
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT < 27) {
            // The manifest attributes for these only exist from API 27.
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)

        Board.init(this)
        speaker = com.nxmatrix.standby.audio.Speaker(this) { speaking = it }
        settings = Settings(this)
        openedByCharger = intent.getBooleanExtra(EXTRA_FROM_CHARGER, false)
        pendingId = savedInstanceState?.getInt(KEY_PENDING, pendingId) ?: pendingId
        widgetManager = AppWidgetManager.getInstance(this)
        widgetHost = AppWidgetHost(this, HOST_ID)
        // Drop widgets whose app has been uninstalled.
        widgetIds = settings.widgetIds.filter { widgetManager.getAppWidgetInfo(it) != null }

        ContextCompat.registerReceiver(
            this,
            unplugged,
            IntentFilter(Intent.ACTION_POWER_DISCONNECTED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val playingCount = com.nxmatrix.standby.audio.Speaker.activePlayers.intValue
                LaunchedEffect(busy, speaking, live, locked, showPicker, asking, playingCount) {
                    if (playingCount > (if (speaking) 1 else 0) && asking) {
                        cancelVoice()
                        notice = "Other audio interrupted confirmation. Nothing sent."
                    }
                    syncWake()
                }
                val activeIds = MessageHub.messages.map { it.id }
                LaunchedEffect(activeIds) {
                    drafts.keys.retainAll(activeIds.toSet())
                    if (reviewId?.let { it in activeIds } != true) reviewId = null
                }
                val pager = rememberPagerState { PAGES.size }
                androidx.compose.runtime.SideEffect { currentPage = pager.currentPage; onHome = pager.currentPage == 0 && !pager.isScrollInProgress }
                LaunchedEffect(requestedPage) {
                    requestedPage?.let {
                        pager.scrollToPage(it)
                        requestedPage = null
                    }
                }
                // With "stay in app" on, Back does nothing.
                BackHandler(enabled = settings.lockInApp) {}
                StandByScreen(
                    ScreenState(
                        widgetIds, aiState, level, gaze, eyePalette, notice, route.label,
                        webUrl, MessageHub.messages.toList(), drafts.toMap(), locked, busy, reviewId,
                        speaking, tiltProgress, settings.gestures && granted(Manifest.permission.CAMERA),
                        live != null, wakeStatus,
                    ),
                    pager,
                    this,
                )
                if (showPicker) WidgetPicker()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openedByCharger = intent.getBooleanExtra(EXTRA_FROM_CHARGER, false)
    }

    override fun onStart() {
        super.onStart()
        widgetHost.startListening()
        eyePalette = settings.eyeTheme
        route = settings.audioRoute
        webUrl = Helpers.webUrl(settings.webUrl)
        if ((settings.eyeFollows || settings.gestures) && granted(Manifest.permission.CAMERA)) {
            tracker = FaceTracker(this, ::pose) { if (settings.eyeFollows) gaze = it }.also { it.start() }
        }
    }

    private fun pose(now: Long, id: Int?, roll: Float) {
        val stopping = live != null || speaking
        val allowed = settings.gestures && !busy && !showPicker && speechTarget == null &&
            (onHome || stopping) && !isLocked() && hasWindowFocus() &&
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        val fire = tilt.update(now, if (allowed) id else null, roll)
        tiltProgress = tilt.progress
        if (!fire) return
        when {
            live != null -> live?.stop()
            speaking -> { cancelVoice(); speaker.stop() }
            settings.gestureLive -> toggleLive()
            else -> speak(null, false)
        }
    }

    override fun onResume() {
        super.onResume()
        window.decorView.post { syncWake() }
        locked = isLocked()
        if (settings.lockInApp && !pinned()) {
            // Android asks the user to confirm screen pinning.
            runCatching { startLockTask() }
        }
    }

    override fun onPause() {
        cancelVoice()
        super.onPause()
    }

    override fun onStop() {
        live?.stop()
        speaker.stop()
        tilt.reset()
        tiltProgress = 0f
        tracker?.stop()
        tracker = null
        gaze = null
        widgetHost.stopListening()
        super.onStop()
    }

    override fun onDestroy() {
        speaker.shutdown()
        unregisterReceiver(unplugged)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PENDING, pendingId)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) cancelVoice()
        if (hasFocus) {
            window.decorView.post { syncWake() }
            locked = isLocked()
            WindowInsetsControllerCompat(window, window.decorView).apply {
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    private fun pinned() = getSystemService(ActivityManager::class.java).lockTaskModeState !=
        ActivityManager.LOCK_TASK_MODE_NONE

    private fun unpin() {
        if (pinned()) runCatching { stopLockTask() }
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    // Widgets

    @Composable
    private fun WidgetPicker() {
        val providers = remember {
            widgetManager.installedProviders
                .map { it to "${appName(it)}: ${it.loadLabel(packageManager)}" }
                .sortedBy { it.second.lowercase() }
        }
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("Choose a widget") },
            text = {
                LazyColumn {
                    items(providers) { (info, label) ->
                        Text(
                            label,
                            Modifier
                                .fillMaxWidth()
                                .clickable { pickWidget(info) }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPicker = false }) { Text("Cancel") } },
        )
    }

    private fun appName(info: AppWidgetProviderInfo): String = try {
        val app = packageManager.getApplicationInfo(info.provider.packageName, 0)
        packageManager.getApplicationLabel(app).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        info.provider.packageName
    }

    private fun pickWidget(info: AppWidgetProviderInfo) {
        showPicker = false
        pendingId = widgetHost.allocateAppWidgetId()
        if (widgetManager.bindAppWidgetIdIfAllowed(pendingId, info.profile, info.provider, null)) {
            configureOrAdd(pendingId)
        } else {
            bindWidget.launch(
                Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile),
            )
        }
    }

    private fun configureOrAdd(id: Int) {
        val info = widgetManager.getAppWidgetInfo(id) ?: return discardPending()
        if (info.configure == null) {
            appendWidget(id)
            return
        }
        try {
            widgetHost.startAppWidgetConfigureActivityForResult(
                this, id, 0, REQUEST_CONFIGURE, null,
            )
        } catch (e: ActivityNotFoundException) {
            discardPending("This widget's setup screen is unavailable")
        } catch (e: SecurityException) {
            discardPending("This widget's setup screen is unavailable")
        }
    }

    @Deprecated("AppWidgetHost only reports configuration through this callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CONFIGURE) {
            if (resultCode == RESULT_OK) appendWidget(pendingId) else discardPending()
        }
    }

    private fun appendWidget(id: Int) {
        widgetIds = widgetIds + id
        settings.widgetIds = widgetIds
        pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
    }

    private fun discardPending(reason: String? = null) {
        if (pendingId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            widgetHost.deleteAppWidgetId(pendingId)
        }
        pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
        if (reason != null) Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
    }

    override fun removeWidget(id: Int) {
        widgetHost.deleteAppWidgetId(id)
        widgetViews.remove(id)
        widgetIds = widgetIds - id
        settings.widgetIds = widgetIds
    }

    override fun widgetView(id: Int): AppWidgetHostView? {
        widgetViews[id]?.let { return it }
        val info = widgetManager.getAppWidgetInfo(id) ?: return null
        return widgetHost.createView(applicationContext, id, info).also { widgetViews[id] = it }
    }

    override fun addWidget() = unlockThen { showPicker = true }

    /** Widget setup and permission screens cannot be used over the lock screen. */
    private fun unlockThen(action: () -> Unit) {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) {
            action()
            return
        }
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = action()
            },
        )
    }

    // Screen actions

    override fun cycleAudio() {
        route = route.next()
        settings.audioRoute = route
        // A running session keeps its devices, so end it to apply the change.
        live?.stop()
    }

    override fun nextTheme() {
        eyePalette += 1
        settings.eyeTheme = eyePalette
    }

    private var speechTarget: Int? = null
    private var confirmation: String? = null
    private var busy by mutableStateOf(false)
    private var reviewId by mutableStateOf<Int?>(null)
    private lateinit var speaker: com.nxmatrix.standby.audio.Speaker
    private var locked by mutableStateOf(true)
    private val speech = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = speechTarget ?: return@registerForActivityResult
        val expected = confirmation
        speechTarget = null
        confirmation = null
        val words = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()?.trim().orEmpty()
        when {
            result.resultCode != RESULT_OK || words.isBlank() -> notice = "Cancelled. Nothing sent."
            isLocked() -> notice = "Unlock and retry"
            id == 0 -> processCommand(words, true)
            else -> {
                val message = MessageHub.find(id)
                when {
                    message == null -> notice = "Notification changed. Select the chat again."
                    expected == null -> notice = prepare(message, words)
                    Commands.confirm(words) && drafts[id] == expected -> send(message)
                    else -> notice = "Nothing sent. Review your draft."
                }
            }
        }
    }

    private fun isLocked() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    override fun unlock() = unlockThen { locked = isLocked() }

    override fun speak(message: Message?, confirm: Boolean) = unlockThen {
        if (busy) {
            notice = "Wait for the current command"
            return@unlockThen
        }
        if (live != null) {
            notice = "Stop Live before dictating"
            return@unlockThen
        }
        speaker.stop()
        cancelVoice()
        speechTarget = message?.id ?: 0
        confirmation = if (confirm) message?.let { drafts[it.id] } else null
        val prompt = when {
            confirm -> "To ${message?.sender}: $confirmation — say Send or Cancel"
            message != null -> "Dictate your reply to ${message.sender}"
            else -> "Ask NX or say Reply to Priya saying …"
        }
        try {
            speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt))
        } catch (_: ActivityNotFoundException) {
            notice = "Install a speech recognition app or type your command"
        }
    }

    private fun prepare(message: Message, text: String): String {
        if (!message.canReply || MessageHub.find(message.id) !== message || text.isBlank())
            return "No active reply action. Open WhatsApp."
        if (settings.wakeEnabled && (busy || live != null)) {
            voiceDraft = message
            live?.stop()
        }
        reviewId = message.id
        drafts[message.id] = text
        requestedPage = PAGES.indexOf("messages")
        return "Review reply to ${message.sender} and confirm send".also { notice = it }
    }

    private fun named(name: String) = Commands.unique(MessageHub.messages, name) { it.sender }

    private fun clock(name: String, args: JSONObject): String {
        val intent = when (name) {
            "set_alarm" -> {
                val time = Commands.alarm(args.optString("time")) ?: return "Use HH:mm"
                Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, time.hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, time.minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, args.optString("text"))
            }
            "set_timer" -> {
                val seconds = args.optString("seconds").toIntOrNull() ?: return "Invalid seconds"
                if (seconds !in 1..86400) return "Use 1–86400 seconds"
                Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            }
            else -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
        }
        return runCatching {
            startActivity(intent.putExtra(AlarmClock.EXTRA_SKIP_UI, false))
            "Opened Clock. Check and confirm there."
        }.getOrElse { "Cannot open Clock. Check screen pinning or install a Clock app." }
    }

    override fun command(text: String) = processCommand(text, false)

    private fun processCommand(text: String, readAnswer: Boolean) {
        if (text.isBlank() || isLocked() || busy) return
        val input = text.trim()
        Commands.page(input, currentPage, PAGES)?.let {
            requestedPage = PAGES.indexOf(it)
            notice = null
            return
        }
        val missing = "No unique active chat. Pick the notification in Messages."
        Commands.dictation(input)?.let { (name, words) ->
            requestedPage = PAGES.indexOf("messages")
            val recipient = named(name)
            notice = recipient?.let { prepare(it, words) } ?: missing
            if (readAnswer && recipient?.canReply == true) reviewByVoice(recipient)
            return
        }
        if (input.startsWith("read whatsapp from ", true)) {
            requestedPage = PAGES.indexOf("messages")
            val message = named(input.drop("read whatsapp from ".length))
            if (message == null) notice = missing else {
                notice = "${message.sender}: ${message.text}"
                speaker.say(Rules.spokenText(message.sender, message.text, false), route)
            }
            return
        }
        if (input.startsWith("reply to ", true)) {
            requestedPage = PAGES.indexOf("messages")
            val message = named(input.drop("reply to ".length))
            if (message?.canReply != true) notice = missing
            else if (readAnswer && canListen()) {
                notice = "Dictate a reply to ${message.sender}"
                wake.once { words ->
                    if (words.isNotBlank() && !words.equals("cancel", true) && MessageHub.find(message.id) === message) {
                        prepare(message, words)
                        reviewByVoice(message)
                    } else {
                        notice = "Nothing sent"
                        syncWake()
                    }
                }
            } else speak(message, false)
            return
        }
        if (!settings.aiReady) {
            notice = "Set up a model and base URL in NX StandBy"
            return
        }
        voiceDraft = null
        busy = true
        notice = "Thinking..."
        Assistant.command(settings, text, this) { result ->
            busy = false
            notice = result.getOrElse { it.message ?: "AI request failed" }
            val draft = voiceDraft
            voiceDraft = null
            if (draft != null && readAnswer && canListen()) {
                reviewByVoice(draft)
            } else if (readAnswer && !isLocked() && live == null &&
                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                result.onSuccess { speaker.say(it.take(1500), route) }
            }
        }
    }

    override fun draft(message: Message) {
        if (!settings.aiReady) {
            notice = "Set up the AI provider in the NX StandBy app"
            return
        }
        notice = "Writing a reply..."
        val original = drafts[message.id]
        Assistant.draftReply(settings, message) { result ->
            result.onSuccess {
                if (original != drafts[message.id] || MessageHub.find(message.id) !== message) return@onSuccess
                drafts[message.id] = it
                notice = "Check the reply, then tap Send"
            }.onFailure { notice = it.message }
        }
    }

    override fun editDraft(id: Int, text: String) {
        drafts[id] = text
    }

    /** Replies are only ever sent from this button (or a voice reply in the car). */
    override fun send(message: Message) {
        if (isLocked()) return
        if (asking) cancelVoice()
        val text = drafts[message.id].orEmpty()
        if (MessageHub.reply(this, message, text)) {
            drafts.remove(message.id)
            notice = "Passed reply to WhatsApp for ${message.sender}"
        } else {
            notice = "Could not send. Open WhatsApp to reply."
        }
    }

    // Actions the AI can take

    override fun run(name: String, args: JSONObject): String {
        if (isLocked() || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
            return "Unlock and return to StandBy before using tools"
        val audio = getSystemService(AudioManager::class.java)
        return when (name) {
            "add_note", "add_widget", "add_task", "set_reminder" -> {
                requestedPage = PAGES.indexOf("board")
                Board.add(name.substringAfter('_'), args.optString("text"), args.optString("time"))
            }
            "list_tasks", "list_notes" -> {
                requestedPage = PAGES.indexOf("board")
                Board.entries.filter { it.kind == (if (name == "list_tasks") "task" else "note") && !it.done }
                    .joinToString("\n") { "${it.id}: ${it.text}" }.ifEmpty { "None" }
            }
            "complete_task" -> {
                requestedPage = PAGES.indexOf("board")
                Board.complete(args.optString("id"))
            }
            "set_alarm", "set_timer", "show_alarms" -> clock(name, args)
            "reply_by_name", "read_whatsapp" -> {
                requestedPage = PAGES.indexOf("messages")
                val message = named(args.optString("name")) ?: return "No unique active chat. Ask user to select."
                if (name == "read_whatsapp") "${message.sender}: ${message.text}"
                else prepare(message, args.optString("text"))
            }
            "show_page" -> {
                val target = args.optString("page")
                val page = PAGES.indexOf(when (target) {
                    "next" -> PAGES[(currentPage + 1) % PAGES.size]
                    "previous" -> PAGES[(currentPage + PAGES.size - 1) % PAGES.size]
                    else -> target
                })
                if (page < 0) return "Unknown page"
                requestedPage = page
                "Shown"
            }
            "open_website" -> {
                val url = Helpers.webUrl(args.optString("url")) ?: return "Only https pages work"
                webUrl = url
                requestedPage = PAGES.indexOf("web")
                "Opened"
            }
            "media_control" -> {
                val key = when (args.optString("action")) {
                    "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                    "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    else -> return "Unknown action"
                }
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
                "Done"
            }
            "change_volume" -> {
                val direction = when (args.optString("direction")) {
                    "up" -> AudioManager.ADJUST_RAISE
                    "down" -> AudioManager.ADJUST_LOWER
                    else -> return "Unknown direction"
                }
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI,
                )
                "Done"
            }
            "set_audio_output" -> {
                val wanted = AudioRoute.entries
                    .firstOrNull { it.name.equals(args.optString("output"), ignoreCase = true) }
                    ?: return "Unknown output"
                route = wanted
                settings.audioRoute = wanted
                "Saved. It applies to the next voice session and message."
            }
            "get_messages" -> MessageHub.messages.joinToString("\n") {
                "id ${it.id} from ${it.sender}: ${it.text}"
            }.ifEmpty { "No messages" }
            "draft_reply" -> {
                val id = args.optString("id").toIntOrNull()
                val message = id?.let { MessageHub.find(it) } ?: return "Unknown message id"
                prepare(message, args.optString("text"))
            }
            else -> "Unknown action"
        }
    }

    // Gemini Live

    override fun toggleLive() {
        if (speaking) {
            cancelVoice()
            speaker.stop()
            return
        }
        if (isLocked()) {
            unlockThen { if (!isLocked()) toggleLive() }
            return
        }
        val current = live
        if (current != null) {
            current.stop()
            return
        }
        if (granted(Manifest.permission.RECORD_AUDIO)) {
            startLive()
        } else {
            unlockThen { askMicrophone.launch(Manifest.permission.RECORD_AUDIO) }
        }
    }

    private fun startLive() {
        if (settings.apiKey.isBlank()) {
            notice = "Add your Gemini API key in the NX StandBy app"
            return
        }
        notice = null
        speaker.stop()
        cancelVoice()
        live = GeminiLiveClient(
            context = this,
            apiKey = settings.apiKey,
            model = settings.model,
            route = route,
            tools = this,
            onState = { aiState = it },
            onLevel = { level = it },
            onEnded = { error ->
                live = null
                notice = error
                val draft = voiceDraft
                voiceDraft = null
                if (error == null && draft != null) reviewByVoice(draft)
            },
        ).also { it.start() }
    }

    companion object {
        const val EXTRA_FROM_CHARGER = "fromCharger"
        private const val HOST_ID = 1024
        private const val REQUEST_CONFIGURE = 2001
        private const val KEY_PENDING = "pendingWidgetId"
    }
}
