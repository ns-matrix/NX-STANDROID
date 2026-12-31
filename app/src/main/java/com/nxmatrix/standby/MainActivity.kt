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
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nxmatrix.standby.charging.ChargeWatchService

class MainActivity : ComponentActivity() {
    private lateinit var settings: Settings

    /** Bumped on resume so permission labels are re-read after returning from system screens. */
    private var refresh by mutableIntStateOf(0)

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
        var autoLaunch by remember(refreshKey) { mutableStateOf(settings.autoLaunch) }
        var landscapeOnly by remember { mutableStateOf(settings.landscapeOnly) }
        var readAloud by remember { mutableStateOf(settings.readAloud) }
        var senderOnly by remember { mutableStateOf(settings.senderOnly) }
        var apiKey by remember { mutableStateOf(settings.apiKey) }
        var model by remember { mutableStateOf(settings.model) }

        val overlay = remember(refreshKey) { SystemSettings.canDrawOverlays(this) }
        val listener = remember(refreshKey) {
            packageName in NotificationManagerCompat.getEnabledListenerPackages(this)
        }
        val mic = remember(refreshKey) { granted(Manifest.permission.RECORD_AUDIO) }
        val notifications = remember(refreshKey) {
            Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS)
        }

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
                onClick = { startActivity(Intent(this@MainActivity, StandByActivity::class.java)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open StandBy now") }

            Text("Charging", style = MaterialTheme.typography.titleMedium)
            Toggle("Open when charger is connected", autoLaunch) {
                autoLaunch = it
                settings.autoLaunch = it
                if (it && !notifications && Build.VERSION.SDK_INT >= 33) {
                    requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                ChargeWatchService.sync(this@MainActivity)
            }
            Toggle("Only when the phone is sideways", landscapeOnly) {
                landscapeOnly = it
                settings.landscapeOnly = it
            }
            Permission("Display over other apps (required for auto-open)", overlay) {
                open(
                    Intent(
                        SystemSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName"),
                    ),
                )
            }

            if (BuildConfig.READ_ALOUD) {
                Text("WhatsApp read-aloud", style = MaterialTheme.typography.titleMedium)
                Toggle("Read messages on Bluetooth audio", readAloud) {
                    readAloud = it
                    settings.readAloud = it
                }
                Toggle("Say only the sender's name", senderOnly) {
                    senderOnly = it
                    settings.senderOnly = it
                }
                Permission("Notification access", listener) {
                    open(Intent(SystemSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
            }

            Text("Gemini Live", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = apiKey,
                onValueChange = {
                    apiKey = it
                    settings.apiKey = it
                },
                label = { Text("Gemini API key") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = model,
                onValueChange = {
                    model = it
                    settings.model = it
                },
                label = { Text("Model") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Permission("Microphone", mic) {
                requestPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    @Composable
    private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onChange)
        }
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
