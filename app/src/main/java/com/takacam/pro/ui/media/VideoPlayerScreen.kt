package com.takacam.pro.ui.media

import android.app.Activity
import android.content.Intent
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.provider.MediaStore
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.takacam.pro.data.MediaRepository
import com.takacam.pro.model.RecordedClip
import com.takacam.pro.ui.theme.CinemaColors
import com.takacam.pro.ui.theme.CinemaType
import com.takacam.pro.ui.theme.GlassBorderBrush
import com.takacam.pro.ui.theme.YellowGlassBorderBrush
import com.takacam.pro.ui.theme.appleGlass
import kotlinx.coroutines.delay

/**
 * Built-in hardware-accelerated Video Player rendered via TextureView + MediaPlayer.
 * - Properly aspect-ratio-fitted (zero distortion).
 * - Floating Apple Glass top bar with 4:3 yellow safe-frame verification overlay toggle.
 * - Floating rounded-24dp glass bottom dock with scrubber, -5s, Play/Pause, +5s, Mute, Share, Delete.
 */
@Composable
fun VideoPlayerScreen(
    clip: RecordedClip,
    initialGuide43Enabled: Boolean,
    onDeleted: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val density = LocalDensity.current

    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var activeSurface by remember { mutableStateOf<Surface?>(null) }

    var isPrepared by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var showGuide43 by remember { mutableStateOf(initialGuide43Enabled) }
    var positionMs by remember { mutableIntStateOf(0) }
    var durationMs by remember { mutableIntStateOf(clip.durationMs.toInt().coerceAtLeast(1)) }
    var isSeeking by remember { mutableStateOf(false) }
    var videoWidth by remember { mutableIntStateOf(clip.width.coerceAtLeast(16)) }
    var videoHeight by remember { mutableIntStateOf(clip.height.coerceAtLeast(9)) }
    var showLegacyDeleteDialog by remember { mutableStateOf(false) }

    // Android 11+ MediaStore.createDeleteRequest launcher
    val deleteRequestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            onDeleted()
        }
    }

    // Release MediaPlayer & Surface safely on exit
    DisposableEffect(clip.uri) {
        onDispose {
            runCatching { mediaPlayer?.stop() }
            runCatching { mediaPlayer?.release() }
            mediaPlayer = null
            runCatching { activeSurface?.release() }
            activeSurface = null
        }
    }

    // Smooth playback position polling
    LaunchedEffect(isPlaying, isPrepared, isSeeking) {
        while (isPlaying && isPrepared && !isSeeking) {
            val mp = mediaPlayer
            if (mp != null) {
                runCatching {
                    positionMs = mp.currentPosition.coerceIn(0, durationMs)
                }
            }
            delay(80L)
        }
    }

    fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (!isPrepared) return
        runCatching {
            if (mp.isPlaying) {
                mp.pause()
                isPlaying = false
            } else {
                if (positionMs >= durationMs - 200) {
                    mp.seekTo(0)
                    positionMs = 0
                }
                mp.start()
                isPlaying = true
            }
        }
    }

    fun seekRelative(deltaMs: Int) {
        val mp = mediaPlayer ?: return
        if (!isPrepared) return
        val target = (mp.currentPosition + deltaMs).coerceIn(0, durationMs)
        runCatching {
            mp.seekTo(target)
            positionMs = target
        }
    }

    fun toggleMute() {
        val next = !isMuted
        isMuted = next
        val vol = if (next) 0f else 1f
        runCatching { mediaPlayer?.setVolume(vol, vol) }
    }

    fun shareClip() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, clip.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Bagikan Video"))
        }
    }

    fun requestDeleteClip() {
        runCatching {
            mediaPlayer?.pause()
            isPlaying = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val pendingIntent = MediaStore.createDeleteRequest(
                    context.contentResolver,
                    listOf(clip.uri)
                )
                deleteRequestLauncher.launch(
                    IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                )
            }
        } else {
            showLegacyDeleteDialog = true
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val isLandscape = maxWidth > maxHeight

        // 1. Aspect-Ratio-Fitted Hardware TextureView + optional Yellow 4:3 Safe Frame Overlay
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clickable(onClick = { togglePlayPause() }),
            contentAlignment = Alignment.Center
        ) {
            val maxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val maxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val vidAspect = (videoWidth.toFloat() / videoHeight.toFloat().coerceAtLeast(1f))
                .coerceIn(0.3f, 3.5f)
            val containerAspect = maxW / maxH

            val fittedW: Float
            val fittedH: Float
            if (containerAspect > vidAspect) {
                fittedH = maxH
                fittedW = maxH * vidAspect
            } else {
                fittedW = maxW
                fittedH = maxW / vidAspect
            }

            val fittedWDp = with(density) { fittedW.toDp() }
            val fittedHDp = with(density) { fittedH.toDp() }

            Box(
                modifier = Modifier
                    .width(fittedWDp)
                    .height(fittedHDp)
            ) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(
                                    st: SurfaceTexture,
                                    width: Int,
                                    height: Int
                                ) {
                                    val surface = Surface(st)
                                    activeSurface = surface
                                    val mp = MediaPlayer()
                                    mediaPlayer = mp
                                    runCatching {
                                        mp.setSurface(surface)
                                        mp.setDataSource(ctx, clip.uri)
                                        mp.setOnVideoSizeChangedListener { _, vw, vh ->
                                            if (vw > 0 && vh > 0) {
                                                videoWidth = vw
                                                videoHeight = vh
                                            }
                                        }
                                        mp.setOnPreparedListener { player ->
                                            isPrepared = true
                                            durationMs = player.duration.coerceAtLeast(1)
                                            if (player.videoWidth > 0 && player.videoHeight > 0) {
                                                videoWidth = player.videoWidth
                                                videoHeight = player.videoHeight
                                            }
                                            val vol = if (isMuted) 0f else 1f
                                            player.setVolume(vol, vol)
                                            player.start()
                                            isPlaying = true
                                        }
                                        mp.setOnCompletionListener {
                                            isPlaying = false
                                            positionMs = durationMs
                                        }
                                        mp.prepareAsync()
                                    }
                                }

                                override fun onSurfaceTextureSizeChanged(
                                    st: SurfaceTexture,
                                    width: Int,
                                    height: Int
                                ) = Unit

                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    runCatching { mediaPlayer?.stop() }
                                    runCatching { mediaPlayer?.release() }
                                    mediaPlayer = null
                                    runCatching { activeSurface?.release() }
                                    activeSurface = null
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Optional Yellow 4:3 Safe-Frame Overlay directly over the rendered video frame
                if (showGuide43) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        if (w <= 0f || h <= 0f) return@Canvas
                        val targetAspect = 4f / 3f
                        val curAspect = w / h
                        val gW: Float
                        val gH: Float
                        val gL: Float
                        val gT: Float
                        if (curAspect > targetAspect) {
                            gH = h
                            gW = h * targetAspect
                            gL = (w - gW) / 2f
                            gT = 0f
                        } else {
                            gW = w
                            gH = w / targetAspect
                            gL = 0f
                            gT = (h - gH) / 2f
                        }
                        drawRect(
                            color = Color(0xEBFFD60A),
                            topLeft = Offset(gL, gT),
                            size = Size(gW, gH),
                            style = Stroke(width = 1.4.dp.toPx())
                        )
                    }
                }
            }
        }

        // 2. Floating Apple Glass Top Bar: ‹ Galeri | filename · resolution | 4:3 toggle
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .appleGlass(shape = CircleShape)
                    .clickable(onClick = onBack)
                    .padding(start = 8.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ChevronLeft,
                    contentDescription = "Kembali ke Galeri",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Galeri",
                    style = CinemaType.HudValue.copy(fontSize = 13.sp)
                )
            }

            // Filename + Resolution glass pill
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .padding(horizontal = 10.dp)
                    .appleGlass(shape = CircleShape)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = clip.displayName.removeSuffix(".mp4"),
                    style = CinemaType.MicroBadge.copy(fontSize = 11.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "·",
                    style = CinemaType.MicroBadge.copy(color = Color.White.copy(alpha = 0.45f))
                )
                Text(
                    text = clip.resolutionBadge,
                    style = CinemaType.MicroBadge.copy(
                        fontSize = 10.5.sp,
                        color = CinemaColors.AppleYellow
                    )
                )
            }

            // 4:3 Yellow Safe-Frame Toggle
            Box(
                modifier = Modifier
                    .appleGlass(
                        shape = CircleShape,
                        borderBrush = if (showGuide43) YellowGlassBorderBrush else GlassBorderBrush
                    )
                    .clickable { showGuide43 = !showGuide43 }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(
                    text = "4:3",
                    style = CinemaType.MicroBadge.copy(
                        fontSize = 11.sp,
                        color = if (showGuide43) CinemaColors.AppleYellow else Color.White.copy(alpha = 0.72f)
                    )
                )
            }
        }

        // 3. Floating Rounded-24dp Apple Glass Bottom Dock
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(if (isLandscape) 0.76f else 1f)
                .padding(horizontal = if (isLandscape) 12.dp else 16.dp, vertical = if (isLandscape) 10.dp else 14.dp)
                .appleGlass(
                    shape = RoundedCornerShape(24.dp),
                    fillColor = Color(0x66121216)
                )
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Scrubber + Timecode row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = MediaRepository.formatPlayerTimecode(positionMs.toLong()),
                    style = CinemaType.MicroBadge.copy(fontSize = 10.5.sp)
                )
                Slider(
                    value = positionMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                    onValueChange = { next ->
                        isSeeking = true
                        positionMs = next.toInt()
                    },
                    onValueChangeFinished = {
                        val target = positionMs.coerceIn(0, durationMs)
                        runCatching { mediaPlayer?.seekTo(target) }
                        isSeeking = false
                    },
                    valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                    modifier = Modifier
                        .weight(1f)
                        .height(24.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = CinemaColors.AppleYellow,
                        inactiveTrackColor = Color.White.copy(alpha = 0.24f)
                    )
                )
                Text(
                    text = MediaRepository.formatPlayerTimecode(durationMs.toLong()),
                    style = CinemaType.MicroBadge.copy(
                        fontSize = 10.5.sp,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                )
            }

            // Playback + Utility Controls Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Mute toggle
                PlayerIconButton(
                    onClick = { toggleMute() },
                    contentDescription = if (isMuted) "Unmute" else "Mute"
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = if (isMuted) CinemaColors.AppleYellow else Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Transport cluster: -5s | Play/Pause | +5s
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    PlayerIconButton(
                        onClick = { seekRelative(-5_000) },
                        contentDescription = "Mundur 5 detik"
                    ) {
                        Icon(
                            imageVector = Icons.Default.Replay5,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .appleGlass(shape = CircleShape, fillColor = Color(0x40FFFFFF))
                            .clickable { togglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    PlayerIconButton(
                        onClick = { seekRelative(5_000) },
                        contentDescription = "Maju 5 detik"
                    ) {
                        Icon(
                            imageVector = Icons.Default.Forward5,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Share & Delete
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PlayerIconButton(
                        onClick = { shareClip() },
                        contentDescription = "Bagikan"
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    PlayerIconButton(
                        onClick = { requestDeleteClip() },
                        contentDescription = "Hapus"
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            tint = CinemaColors.AppleRed,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Legacy API 26-29 Delete Confirmation Dialog
        if (showLegacyDeleteDialog) {
            AlertDialog(
                onDismissRequest = { showLegacyDeleteDialog = false },
                containerColor = CinemaColors.PanelSurface,
                title = {
                    Text(text = "Hapus Video?", style = CinemaType.HudValue.copy(fontSize = 16.sp))
                },
                text = {
                    Text(
                        text = "${clip.displayName} akan dihapus permanen dari DCIM/TakaCam.",
                        style = CinemaType.HudSubValue.copy(fontSize = 12.sp)
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showLegacyDeleteDialog = false
                            val deleted = runCatching {
                                context.contentResolver.delete(clip.uri, null, null) > 0
                            }.getOrDefault(false)
                            if (deleted) onDeleted()
                        }
                    ) {
                        Text(text = "Hapus", color = CinemaColors.AppleRed)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLegacyDeleteDialog = false }) {
                        Text(text = "Batal", color = Color.White)
                    }
                }
            )
        }
    }
}

@Composable
private fun PlayerIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .appleGlass(shape = CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
