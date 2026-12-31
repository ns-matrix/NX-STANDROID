package com.nxmatrix.standby

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as SystemSettings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nxmatrix.standby.charging.ChargeWatchService

class MainActivity : ComponentActivity() {
    private lateinit var settings: Settings

    /** Bumped on resume so permission labels are re-read after returning from system screens. */
    private var refresh by mutableIntStateOf(0)

    private val exportLog = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            val success = runCatching {
                checkNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                    it.write(Journal.read(this, true))
                }
            }.isSuccess
            Toast.makeText(this, if (success) "Journal exported" else "Export failed", Toast.LENGTH_LONG).show()
        }
    }

    private val chooseMusic = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val prefs = getSharedPreferences("settings", MODE_PRIVATE)
            val old = prefs.getString("folder", null)
            prefs.edit().putString("folder", uri.toString()).apply()
            if (old != null && old != uri.toString()) runCatching {
                contentResolver.releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            refresh++
        }.onFailure { Toast.makeText(this, "Choose a readable music folder", Toast.LENGTH_LONG).show() }
    }

    private val requestPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { SetupScreen(refresh) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh++
        ChargeWatchService.sync(this)
    }

    @Composable
    private fun SetupScreen(refreshKey: Int) {
        val overlay = remember(refreshKey) { SystemSettings.canDrawOverlays(this) }
        val listener = remember(refreshKey) {
            packageName in NotificationManagerCompat.getEnabledListenerPackages(this)
        }
        val mic = remember(refreshKey) { granted(Manifest.permission.RECORD_AUDIO) }
        val camera = remember(refreshKey) { granted(Manifest.permission.CAMERA) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("NX StandBy", style = MaterialTheme.typography.headlineMedium)
            Button(
                onClick = {
                    if (ChargeWatchService.plugged(this@MainActivity)) startActivity(Intent(this@MainActivity, StandByActivity::class.java))
                    else Toast.makeText(this@MainActivity, "Connect a charger to start StandBy", Toast.LENGTH_LONG).show()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open StandBy while charging") }

            Heading("Screen")
            Toggle("Open when charger is connected", settings.autoLaunch) {
                settings.autoLaunch = it
                if (it) askNotifications()
                ChargeWatchService.sync(this@MainActivity)
            }
            Toggle("Only when the phone is sideways", settings.landscapeOnly) {
                settings.landscapeOnly = it
            }
            Permission("Display over other apps (for auto-open)", overlay) {
                open(
                    Intent(
                        SystemSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName"),
                    ),
                )
            }
            Toggle("Stay in app (screen pinning)", settings.lockInApp) { settings.lockInApp = it }
            Toggle("Eyes follow you (front camera, on device)", settings.eyeFollows) {
                settings.eyeFollows = it
                if (it && !camera) requestPermission.launch(Manifest.permission.CAMERA)
            }
            Permission("Camera", camera) { requestPermission.launch(Manifest.permission.CAMERA) }
            Heading("Presence and privacy")
            Toggle("Wave to start Gemini Live", settings.wave) {
                settings.wave = it
                if (it && !camera) requestPermission.launch(Manifest.permission.CAMERA)
            }
            Toggle("Mute after 2 seconds away · exit after 15 seconds", settings.departure) {
                settings.departure = it
                if (it && !camera) requestPermission.launch(Manifest.permission.CAMERA)
            }
            Toggle("Ask what I’m working on when I arrive", settings.greet) { settings.greet = it }
            Toggle("Let AI answer questions about the latest visible cue", settings.shareCue) { settings.shareCue = it }
            Text("Shares one event label with your AI provider on request. Your private journal stays on the phone.", style = MaterialTheme.typography.bodySmall)
            Toggle("Save visible cues and spoken check-ins locally", settings.journal) { settings.journal = it }
            Text("Wave beside your face to start Gemini Live. Microphone audio goes to Google while live. Say “check in I’m working” after your wake phrase. No images or recordings are saved.", style = MaterialTheme.typography.bodySmall)
            var log by remember { mutableStateOf<String?>(null) }
            Row {
                OutlinedButton(onClick = { log = if (log == null) Journal.read(this@MainActivity) else null }) {
                    Text(if (log == null) "View journal" else "Hide journal")
                }
                if (log != null) OutlinedButton(onClick = {
                    Journal.clear(this@MainActivity)
                    log = ""
                }) { Text("Clear journal") }
            }
            if (!log.isNullOrEmpty()) OutlinedButton(onClick = { exportLog.launch("NX-observations.txt") }) {
                Text("Export text file")
            }
            log?.let { androidx.compose.foundation.text.selection.SelectionContainer { Text(it.ifBlank { "No events" }) } }
            Heading("Calls and music")
            Permission("Look up saved contacts", granted(Manifest.permission.READ_CONTACTS)) {
                requestPermission.launch(Manifest.permission.READ_CONTACTS)
            }
            Permission("Dial after voice confirmation", granted(Manifest.permission.CALL_PHONE)) {
                requestPermission.launch(Manifest.permission.CALL_PHONE)
            }
            OutlinedButton(onClick = {
                open(Intent(Intent.ACTION_INSERT, android.provider.ContactsContract.Contacts.CONTENT_URI))
            }) { Text("Add contact") }
            OutlinedButton(onClick = { chooseMusic.launch(null) }) {
                Text(if (getSharedPreferences("settings", MODE_PRIVATE).contains("folder")) "Change music folder" else "Choose music folder")
            }
            Text("Use “call Priya”, “WhatsApp video call Priya”, “play music” or “pause music”. Anyone in earshot can issue voice commands.", style = MaterialTheme.typography.bodySmall)
            Heading("Voice activation")
            Toggle("Listen for wake phrase while unlocked", settings.wakeEnabled) {
                settings.wakeEnabled = it
                if (it && !mic) requestPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
            Field("Wake phrase", settings.wakePhrase) { settings.wakePhrase = it }
            Text("Android 12+ with offline recognition. Say your phrase followed by a command, or Go live for Gemini. Uses the microphone and battery while StandBy is open. Anyone nearby can speak commands. Replies are read aloud.", style = MaterialTheme.typography.bodySmall)
            Toggle("Hands-free head tilt", settings.gestures) {
                settings.gestures = it
                if (it && !camera) requestPermission.launch(Manifest.permission.CAMERA)
            }
            Toggle("Use Gemini Live for head tilt", settings.gestureLive) { settings.gestureLive = it }
            Text("On unlocked Home, face forward, tilt your head sideways for one second, then straighten. Repeat to stop playback or Live. Otherwise Speak uses Android speech recognition and reads AI answers aloud.", style = MaterialTheme.typography.bodySmall)
            Field("Web page (https)", settings.webUrl) { settings.webUrl = it }

            if (BuildConfig.READ_ALOUD) {
                Heading("WhatsApp")
                Permission("Notification access", listener) {
                    open(Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                Toggle("Read new messages aloud", settings.readAloud) { settings.readAloud = it }
                Toggle("Say only the sender's name", settings.senderOnly) {
                    settings.senderOnly = it
                }
                Toggle("Show messages in Android Auto", settings.androidAuto) {
                    settings.androidAuto = it
                    if (it) askNotifications()
                }
                Text(
                    "Voice output (Auto, Bluetooth or Phone) is chosen on the StandBy screen.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Heading("AI replies, voice and typed commands (OpenAI-compatible)")
            Field("Base URL", settings.aiBaseUrl) { settings.aiBaseUrl = it }
            Field("API key (optional for keyless servers)", settings.aiKey, secret = true) { settings.aiKey = it }
            Field("Model name", settings.aiModel) { settings.aiModel = it }

            Permission("Reminder notifications", Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)) { askNotifications() }
            Heading("Voice (Gemini Live)")
            Field("Gemini API key", settings.apiKey, secret = true) { settings.apiKey = it }
            Field("Gemini model", settings.model) { settings.model = it }
            Permission("Microphone", mic) {
                requestPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    @Composable
    private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium)

    @Composable
    private fun Toggle(label: String, initial: Boolean, onChange: (Boolean) -> Unit) {
        var checked by remember { mutableStateOf(initial) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            Switch(
                checked = checked,
                onCheckedChange = {
                    checked = it
                    onChange(it)
                },
            )
        }
    }

    @Composable
    private fun Field(
        label: String,
        initial: String,
        secret: Boolean = false,
        onChange: (String) -> Unit,
    ) {
        var value by remember { mutableStateOf(initial) }
        OutlinedTextField(
            value = value,
            onValueChange = {
                value = it
                onChange(it)
            },
            label = { Text(label) },
            visualTransformation =
                if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    @Composable
    private fun Permission(label: String, isGranted: Boolean, onRequest: () -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            OutlinedButton(onClick = onRequest, enabled = !isGranted) {
                Text(if (isGranted) "Granted" else "Grant")
            }
        }
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Open this in system Settings", Toast.LENGTH_LONG).show()
        }
    }
}
