package com.takacam.pro.ui.media

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.takacam.pro.data.MediaRepository
import com.takacam.pro.model.RecordedClip
import com.takacam.pro.ui.theme.CinemaColors
import com.takacam.pro.ui.theme.CinemaType
import com.takacam.pro.ui.theme.appleGlass

@Composable
fun MediaGalleryScreen(
    clips: List<RecordedClip>,
    mediaRepository: MediaRepository,
    isLandscape: Boolean,
    onSelectClip: (RecordedClip) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val totalSizeBytes = remember(clips) { clips.sumOf { it.sizeBytes } }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xD90A0A0D))
    ) {
        val landscapeLayout = maxWidth > maxHeight
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (landscapeLayout) 18.dp else 14.dp, vertical = 12.dp)
        ) {
        // Top Apple Glass Gallery Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Back pill: ‹ Kamera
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
                    contentDescription = "Kembali ke Kamera",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Kamera",
                    style = CinemaType.HudValue.copy(fontSize = 13.sp)
                )
            }

            // Title & clip count
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Galeri Taka Cam",
                    style = CinemaType.HudValue.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = "${clips.size} klip · DCIM/TakaCam",
                    style = CinemaType.HudSubValue.copy(
                        fontSize = 10.5.sp,
                        color = CinemaColors.TextSecondary
                    )
                )
            }

            // Total size glass pill
            Box(
                modifier = Modifier
                    .appleGlass(shape = CircleShape)
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Text(
                    text = MediaRepository.formatFileSize(totalSizeBytes),
                    style = CinemaType.MicroBadge.copy(
                        fontSize = 10.5.sp,
                        color = CinemaColors.AppleYellow
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (clips.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .appleGlass(shape = CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Videocam,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Text(
                        text = "Belum ada rekaman di DCIM/TakaCam",
                        style = CinemaType.HudValue.copy(fontSize = 14.sp)
                    )
                    Text(
                        text = "Rekam video pertama Anda dan putar langsung di sini.",
                        style = CinemaType.HudSubValue.copy(fontSize = 11.5.sp)
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (landscapeLayout) 3 else 2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(clips, key = { it.id }) { clip ->
                    GalleryClipCard(
                        clip = clip,
                        mediaRepository = mediaRepository,
                        onClick = { onSelectClip(clip) }
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun GalleryClipCard(
    clip: RecordedClip,
    mediaRepository: MediaRepository,
    onClick: () -> Unit
) {
    var thumbnail by remember(clip.uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(clip.uri) {
        thumbnail = mediaRepository.loadThumbnail(clip.uri)
    }

    val shape = RoundedCornerShape(16.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 10f)
            .clip(shape)
            .background(Color(0xFF17181E))
            .border(0.75.dp, Color.White.copy(alpha = 0.18f), shape)
            .clickable(onClick = onClick)
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail!!.asImageBitmap(),
                contentDescription = clip.displayName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.35f),
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        // Subtle bottom gradient scrim for timestamp & duration legibility
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(48.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                    )
                )
        )

        // Top-left resolution glass badge (e.g. 1080p)
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .appleGlass(shape = CircleShape, fillColor = Color(0x66121216))
                .padding(horizontal = 7.dp, vertical = 3.dp)
        ) {
            Text(
                text = clip.resolutionBadge,
                style = CinemaType.MicroBadge.copy(fontSize = 9.sp)
            )
        }

        // Subtle center play glass circle
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(34.dp)
                .appleGlass(shape = CircleShape, fillColor = Color(0x52121216)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Putar",
                tint = Color.White,
                modifier = Modifier.size(20.dp)
            )
        }

        // Bottom row: timestamp on left, formatted duration on right
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = MediaRepository.formatDateShort(clip.dateAddedSec),
                style = CinemaType.MicroBadge.copy(
                    fontSize = 9.5.sp,
                    color = Color.White.copy(alpha = 0.85f)
                ),
                maxLines = 1
            )

            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = MediaRepository.formatDurationMs(clip.durationMs),
                    style = CinemaType.MicroBadge.copy(
                        fontSize = 9.5.sp,
                        color = Color.White
                    )
                )
            }
        }
    }
}
