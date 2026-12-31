package com.nxmatrix.standby

import android.Manifest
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
    private var theme by mutableIntStateOf(0)
    private var route by mutableStateOf(AudioRoute.AUTO)
    private var webUrl by mutableStateOf<String?>(null)
    private var requestedPage by mutableStateOf<Int?>(null)
    private val drafts = mutableStateMapOf<Int, String>()
    private var live: GeminiLiveClient? = null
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
                val pager = rememberPagerState { PAGES.size }
                LaunchedEffect(requestedPage) {
                    requestedPage?.let {
                        pager.animateScrollToPage(it)
                        requestedPage = null
                    }
                }
                // With "stay in app" on, Back does nothing.
                BackHandler(enabled = settings.lockInApp) {}
                StandByScreen(
                    ScreenState(
                        widgetIds, aiState, level, gaze, theme, notice, route.label,
                        webUrl, MessageHub.messages.toList(), drafts.toMap(),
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
        theme = settings.eyeTheme
        route = settings.audioRoute
        webUrl = Helpers.webUrl(settings.webUrl)
        if (settings.eyeFollows && granted(Manifest.permission.CAMERA)) {
            tracker = FaceTracker(this) { gaze = it }.also { it.start() }
        }
    }

    override fun onResume() {
        super.onResume()
        if (settings.lockInApp && !pinned()) {
            // Android asks the user to confirm screen pinning.
            runCatching { startLockTask() }
        }
    }

    override fun onStop() {
        live?.stop()
        tracker?.stop()
        tracker = null
        gaze = null
        widgetHost.stopListening()
        super.onStop()
    }

    override fun onDestroy() {
        unregisterReceiver(unplugged)
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PENDING, pendingId)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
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
        theme += 1
        settings.eyeTheme = theme
    }

    override fun command(text: String) {
        if (text.isBlank()) return
        if (!settings.aiReady) {
            notice = "Set up the AI provider in the NX StandBy app"
            return
        }
        notice = "Thinking..."
        Assistant.command(settings, text, this) { result ->
            notice = result.getOrElse { it.message ?: "AI request failed" }
        }
    }

    override fun draft(message: Message) {
        if (!settings.aiReady) {
            notice = "Set up the AI provider in the NX StandBy app"
            return
        }
        notice = "Writing a reply..."
        Assistant.draftReply(settings, message) { result ->
            result.onSuccess {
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
        val text = drafts[message.id].orEmpty()
        if (MessageHub.reply(this, message, text)) {
            drafts.remove(message.id)
            notice = "Sent to ${message.sender}"
        } else {
            notice = "Could not send. Open WhatsApp to reply."
        }
    }

    // Actions the AI can take

    override fun run(name: String, args: JSONObject): String {
        val audio = getSystemService(AudioManager::class.java)
        return when (name) {
            "show_page" -> {
                val page = PAGES.indexOf(args.optString("page"))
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
                drafts[message.id] = args.optString("text")
                requestedPage = PAGES.indexOf("messages")
                "Draft shown. Ask the user to check it and tap Send."
            }
            else -> "Unknown action"
        }
    }

    // Gemini Live

    override fun toggleLive() {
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
