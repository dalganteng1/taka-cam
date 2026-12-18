package com.takacam.pro

import android.Manifest
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.takacam.pro.audio.AudioLevelMonitor
import com.takacam.pro.camera.ProCameraController
import com.takacam.pro.data.DndController
import com.takacam.pro.data.MediaRepository
import com.takacam.pro.data.SettingsRepository
import com.takacam.pro.model.OrientationLock
import com.takacam.pro.model.ProCameraSettings
import com.takacam.pro.ui.PermissionGateScreen
import com.takacam.pro.ui.TakaCamScreen
import com.takacam.pro.ui.theme.TakaCamTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var mediaRepository: MediaRepository
    private lateinit var audioLevelMonitor: AudioLevelMonitor
    private lateinit var cameraController: ProCameraController
    private val dndController = DndController()

    private val hasDndPolicyAccessFlow = MutableStateFlow(false)
    private val isActivityResumedFlow = MutableStateFlow(false)

    @Volatile
    private var latestAutoBlockNotifications: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureImmersiveCinemaWindow()

        settingsRepository = SettingsRepository(applicationContext)
        mediaRepository = MediaRepository(applicationContext)
        audioLevelMonitor = AudioLevelMonitor()
        cameraController = ProCameraController(applicationContext, audioLevelMonitor)
        hasDndPolicyAccessFlow.value = dndController.isPolicyAccessGranted(this)

        setContent {
            TakaCamTheme {
                val settings by settingsRepository.settingsFlow.collectAsState(
                    initial = ProCameraSettings()
                )
                val hudState by cameraController.hudState.collectAsState()
                val hasDndPolicyAccess by hasDndPolicyAccessFlow.collectAsState()
                val isActivityResumed by isActivityResumedFlow.collectAsState()
                val isDndActive by dndController.isDndActive.collectAsState()

                // Keep DND synchronized cleanly with foreground state & user toggle
                LaunchedEffect(settings.autoBlockNotifications, isActivityResumed, hasDndPolicyAccess) {
                    latestAutoBlockNotifications = settings.autoBlockNotifications
                    if (isActivityResumed) {
                        if (settings.autoBlockNotifications && hasDndPolicyAccess) {
                            dndController.enableSilenceIfAllowed(this@MainActivity, autoBlockEnabled = true)
                        } else {
                            dndController.restorePreviousFilter(this@MainActivity)
                        }
                    }
                }

                // Lock orientation strictly during active recording; otherwise use FULL_SENSOR for AUTO
                // so physical rotation ALWAYS works between Portrait <-> Landscape even when system Auto-Rotate is OFF!
                LaunchedEffect(settings.orientationLock, hudState.isRecording, hudState.isRecordingStarting) {
                    val desiredOrientation = if (hudState.isRecording || hudState.isRecordingStarting) {
                        ActivityInfo.SCREEN_ORIENTATION_LOCKED
                    } else {
                        when (settings.orientationLock) {
                            OrientationLock.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                            OrientationLock.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            OrientationLock.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        }
                    }
                    if (requestedOrientation != desiredOrientation) {
                        requestedOrientation = desiredOrientation
                    }
                }

                var hasCameraPerm by remember { mutableStateOf(hasPermission(Manifest.permission.CAMERA)) }
                var hasAudioPerm by remember { mutableStateOf(hasPermission(Manifest.permission.RECORD_AUDIO)) }
                var askedOnce by remember { mutableStateOf(false) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { results ->
                    askedOnce = true
                    hasCameraPerm = results[Manifest.permission.CAMERA] ?: hasPermission(Manifest.permission.CAMERA)
                    hasAudioPerm = results[Manifest.permission.RECORD_AUDIO] ?: hasPermission(Manifest.permission.RECORD_AUDIO)
                }

                // Battery % and Free Storage GB polled cleanly every 10s
                var batteryPercent by remember { mutableIntStateOf(readBatteryPercent()) }
                var freeStorageGb by remember { mutableFloatStateOf(readFreeStorageGb()) }

                LaunchedEffect(Unit) {
                    while (true) {
                        batteryPercent = readBatteryPercent()
                        freeStorageGb = readFreeStorageGb()
                        delay(10_000L)
                    }
                }

                if (hasCameraPerm && hasAudioPerm) {
                    TakaCamScreen(
                        controller = cameraController,
                        settingsRepository = settingsRepository,
                        mediaRepository = mediaRepository,
                        settings = settings,
                        hasAudioPermission = hasAudioPerm,
                        hasDndPolicyAccess = hasDndPolicyAccess,
                        isDndActive = isDndActive,
                        onOpenDndSettings = { dndController.openDndAccessSettings(this) },
                        batteryPercent = batteryPercent,
                        freeStorageGb = freeStorageGb
                    )
                } else {
                    val permanentlyDenied = askedOnce &&
                        !ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.CAMERA) &&
                        !hasCameraPerm

                    PermissionGateScreen(
                        hasCameraPermission = hasCameraPerm,
                        hasAudioPermission = hasAudioPerm,
                        permanentlyDenied = permanentlyDenied,
                        onRequestPermissions = {
                            val required = buildList {
                                add(Manifest.permission.CAMERA)
                                add(Manifest.permission.RECORD_AUDIO)
                                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                                    add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                }
                            }
                            permissionLauncher.launch(required.toTypedArray())
                        },
                        onOpenAppSettings = {
                            val intent = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", packageName, null)
                            )
                            startActivity(intent)
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isActivityResumedFlow.value = true
        val granted = dndController.isPolicyAccessGranted(this)
        hasDndPolicyAccessFlow.value = granted
        if (latestAutoBlockNotifications && granted) {
            dndController.enableSilenceIfAllowed(this, autoBlockEnabled = true)
        }
    }

    override fun onPause() {
        isActivityResumedFlow.value = false
        dndController.restorePreviousFilter(this)
        super.onPause()
    }

    override fun onStop() {
        dndController.restorePreviousFilter(this)
        super.onStop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!isRecordingActive()) {
            hideSystemBars()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !isRecordingActive()) {
            hideSystemBars()
        }
    }

    override fun onDestroy() {
        dndController.restorePreviousFilter(this)
        cameraController.shutdown()
        super.onDestroy()
    }

    private fun isRecordingActive(): Boolean {
        if (!::cameraController.isInitialized) return false
        val state = cameraController.hudState.value
        return state.isRecording || state.isRecordingStarting
    }

    private fun configureImmersiveCinemaWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideSystemBars()
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun readBatteryPercent(): Int {
        val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) {
            ((level * 100f) / scale.toFloat()).toInt().coerceIn(0, 100)
        } else {
            100
        }
    }

    private fun readFreeStorageGb(): Float {
        return runCatching {
            val path = Environment.getExternalStorageDirectory() ?: filesDir
            val stat = StatFs(path.path)
            val bytes = stat.availableBytes
            bytes.toFloat() / (1024f * 1024f * 1024f)
        }.getOrDefault(0f)
    }
}
