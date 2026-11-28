package com.auraline.app.ui

import android.Manifest
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.auraline.app.audio.AudioForegroundService
import com.auraline.app.audio.BootReceiver
import com.auraline.app.di.AuraLineModule
import com.auraline.app.domain.AuraLineViewModel
import com.auraline.core.ui.theme.AuraLineTheme
import com.auraline.core.ui.theme.AuraTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val viewModel: AuraLineViewModel by lazy {
        AuraLineViewModel(AuraLineModule.repository(applicationContext))
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        FaderJankMonitor.install(this)

        setContent {
            var repositoryReady by remember { mutableStateOf(false) }
            var startupFailed by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                try {
                    withContext(Dispatchers.IO) {
                        AuraLineModule.awaitRepository(applicationContext)
                    }
                    repositoryReady = true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    startupFailed = true
                }
            }

            if (repositoryReady) {
                val settings by viewModel.settings.collectAsState()
                AuraLineTheme(paletteKey = settings.theme.paletteKey, darkTheme = true) {
                    LaunchedEffect(Unit) {
                        requestNotificationPermission()
                    }
                    LaunchedEffect(settings.autoStart) {
                        syncBootReceiver(settings.autoStart)
                    }
                    AuraLineApp(viewModel = viewModel)
                }
            } else {
                AuraLineTheme(darkTheme = true) {
                    val colors = AuraTheme.colors
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(colors.background),
                        contentAlignment = Alignment.Center
                    ) {
                        if (startupFailed) {
                            Text(
                                text = "No se pudo iniciar Aura Line",
                                color = colors.textPrimary,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        } else {
                            CircularProgressIndicator(color = colors.accent)
                        }
                    }
                }
            }
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    /** El receiver de arranque sólo existe cuando el usuario activa el inicio automático. */
    private fun syncBootReceiver(enabled: Boolean) {
        val component = ComponentName(this, BootReceiver::class.java)
        val state = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        runCatching {
            packageManager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
        }
    }
}
