package com.nxmatrix.standby

import android.Manifest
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
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.nxmatrix.standby.live.AiEyeState
import com.nxmatrix.standby.live.GeminiLiveClient
import com.nxmatrix.standby.ui.StandByScreen

class StandByActivity : ComponentActivity() {

    private lateinit var settings: Settings
    private lateinit var widgetManager: AppWidgetManager
    private lateinit var widgetHost: AppWidgetHost
    private val widgetViews = mutableMapOf<Int, AppWidgetHostView>()

    private var widgetIds by mutableStateOf(emptyList<Int>())
    private var showPicker by mutableStateOf(false)
    private var aiState by mutableStateOf(AiEyeState.IDLE)
    private var level by mutableFloatStateOf(0f)
    private var message by mutableStateOf<String?>(null)
    private var live: GeminiLiveClient? = null

    /** Widget being bound or configured; survives activity recreation. */
    private var pendingId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var openedByCharger = false

    private val bindWidget =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) configureOrAdd(pendingId) else discardPending()
        }

    private val askMicrophone =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startLive() else message = "Microphone permission is needed"
        }

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (openedByCharger && intent.action == Intent.ACTION_POWER_DISCONNECTED) finish()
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
                StandByScreen(
                    widgetIds = widgetIds,
                    state = aiState,
                    level = level,
                    message = message,
                    createWidgetView = ::widgetView,
                    onAddWidget = { unlockThen { showPicker = true } },
                    onRemoveWidget = ::removeWidget,
                    onToggleLive = ::toggleLive,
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
    }

    override fun onStop() {
        live?.stop()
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
            addWidget(id)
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
            if (resultCode == RESULT_OK) addWidget(pendingId) else discardPending()
        }
    }

    private fun addWidget(id: Int) {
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

    private fun removeWidget(id: Int) {
        widgetHost.deleteAppWidgetId(id)
        widgetViews.remove(id)
        widgetIds = widgetIds - id
        settings.widgetIds = widgetIds
    }

    private fun widgetView(id: Int): AppWidgetHostView? {
        widgetViews[id]?.let { return it }
        val info = widgetManager.getAppWidgetInfo(id) ?: return null
        return widgetHost.createView(applicationContext, id, info).also { widgetViews[id] = it }
    }

    /** Widget setup screens cannot be used over the lock screen. */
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

    // Gemini Live

    private fun toggleLive() {
        val current = live
        if (current != null) {
            current.stop()
            return
        }
        val microphone = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
        if (microphone == PackageManager.PERMISSION_GRANTED) {
            startLive()
        } else {
            unlockThen { askMicrophone.launch(Manifest.permission.RECORD_AUDIO) }
        }
    }

    private fun startLive() {
        if (settings.apiKey.isBlank()) {
            message = "Add your Gemini API key in the NX StandBy app"
            return
        }
        message = null
        live = GeminiLiveClient(
            apiKey = settings.apiKey,
            model = settings.model,
            onState = { aiState = it },
            onLevel = { level = it },
            onEnded = { error ->
                live = null
                message = error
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
