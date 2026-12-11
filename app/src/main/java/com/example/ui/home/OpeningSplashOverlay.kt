package com.example.ui.home

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.view.TextureView
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.R
import com.example.ui.theme.LunaMint
import com.example.ui.theme.ObsidianBackground
import kotlinx.coroutines.delay

/**
 * Full-screen LUNA Christmas opening animation splash overlay.
 *
 * - Preloads local raw MP4 (`R.raw.luna_opening_splash`) with exact first-frame poster behind it
 *   so there is zero black flash before playback begins.
 * - Respects Android silent/vibrate ringer mode or zero media stream volume on startup.
 * - Hides skip bar and "Don't show again" checkbox for the first 3 seconds, then reveals them.
 * - Dissolves smoothly into the LUNA Home Screen at the "Merry Christmas! LUNA" wreath finale
 *   or immediately stops audio and dissolves when Skip is tapped.
 */
@OptIn(UnstableApi::class)
@Composable
fun OpeningSplashOverlay(
    onDontShowAgainChanged: (Boolean) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val initiallySilent = remember(context) {
        isPhoneMutedOrSilent(context)
    }
    var isMuted by remember { mutableStateOf(initiallySilent) }
    var hasRenderedFirstFrame by remember { mutableStateOf(false) }
    var videoW by remember { mutableFloatStateOf(720f) }
    var videoH by remember { mutableFloatStateOf(720f) }
    var showBottomControls by remember { mutableStateOf(false) }
    var dontShowAgain by remember { mutableStateOf(false) }
    var isDissolvingOut by remember { mutableStateOf(false) }
    var isReleased by remember { mutableStateOf(false) }
    var dissolveDurationMs by remember { mutableStateOf(720) }
    var attachVideoSurface by remember { mutableStateOf(false) }

    val overlayAlpha by animateFloatAsState(
        targetValue = if (isDissolvingOut) 0f else 1f,
        animationSpec = tween(durationMillis = dissolveDurationMs, easing = FastOutSlowInEasing),
        label = "openingSplashAlpha",
    )

    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }

    LaunchedEffect(context) {
        withFrameNanos { }
        if (!isDissolvingOut && !isReleased) {
            attachVideoSurface = true
            exoPlayer = ExoPlayer.Builder(context).build().apply {
                val rawUri = Uri.parse("android.resource://${context.packageName}/${R.raw.luna_opening_splash}")
                val audioAttrs = AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build()
                setAudioAttributes(audioAttrs, false)
                volume = if (initiallySilent) 0f else 1f
                repeatMode = Player.REPEAT_MODE_OFF
                setMediaItem(MediaItem.fromUri(rawUri))
                prepare()
                playWhenReady = true
            }
        }
    }

    fun triggerSkipExit() {
        if (isDissolvingOut) return
        if (!isReleased) {
            exoPlayer?.volume = 0f
            exoPlayer?.pause()
        }
        dissolveDurationMs = 260
        isDissolvingOut = true
    }

    BackHandler(enabled = !isDissolvingOut) {
        triggerSkipExit()
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val player = exoPlayer
        val playerListener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoW = videoSize.width * videoSize.pixelWidthHeightRatio
                    videoH = videoSize.height.toFloat()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && !isDissolvingOut) {
                    dissolveDurationMs = 700
                    isDissolvingOut = true
                }
            }
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            val p = exoPlayer ?: return@LifecycleEventObserver
            if (isReleased) return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    if (!isDissolvingOut) {
                        p.playWhenReady = true
                        p.play()
                    }
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    p.playWhenReady = false
                    p.pause()
                }
                else -> Unit
            }
        }
        player?.addListener(playerListener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            player?.removeListener(playerListener)
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            if (!isReleased && player != null) {
                isReleased = true
                player.release()
            }
        }
    }

    // Sync mute state + gentle fade-out volume while dissolving at end
    LaunchedEffect(isMuted, overlayAlpha, isDissolvingOut, exoPlayer) {
        val p = exoPlayer ?: return@LaunchedEffect
        if (isReleased) return@LaunchedEffect
        val targetVol = if (isMuted) {
            0f
        } else if (isDissolvingOut && dissolveDurationMs <= 300) {
            0f
        } else {
            overlayAlpha.coerceIn(0f, 1f)
        }
        p.volume = targetVol
    }

    // Poll playback position to reveal Skip bar at 3.0s and dissolve cleanly at the "Merry Christmas! LUNA" wreath
    LaunchedEffect(exoPlayer) {
        val p = exoPlayer
        val startMs = System.currentTimeMillis()
        while (!isDissolvingOut && !isReleased) {
            val posMs = p?.currentPosition?.takeIf { it > 0L } ?: (System.currentTimeMillis() - startMs)
            if (!showBottomControls && posMs >= SKIP_APPEAR_DELAY_MS) {
                showBottomControls = true
            }
            if (posMs >= WREATH_DISSOLVE_START_MS) {
                dissolveDurationMs = 750
                isDissolvingOut = true
                break
            }
            delay(80L)
        }
    }

    // Complete dismissal after dissolve animation finishes, releasing decoder slot before Home resumes
    LaunchedEffect(isDissolvingOut) {
        if (isDissolvingOut) {
            delay(dissolveDurationMs.toLong() + 30L)
            if (!isReleased) {
                isReleased = true
                runCatching {
                    exoPlayer?.volume = 0f
                    exoPlayer?.stop()
                    exoPlayer?.release()
                }
            }
            onFinished()
        }
    }

    val consumeTouchesSource = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlayAlpha }
            .clickable(
                interactionSource = consumeTouchesSource,
                indication = null,
                onClick = {},
            ),
    ) {
        // First-frame poster stays mounted underneath so TextureView swaps in with zero black flash
        Image(
            painter = painterResource(id = R.drawable.bg_opening_first_frame),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        val readyPlayer = exoPlayer
        if (attachVideoSurface && readyPlayer != null && !isReleased) {
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        isOpaque = false
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(
                                surface: android.graphics.SurfaceTexture,
                                width: Int,
                                height: Int,
                            ) {
                                applyTextureCenterCropMatrix(this@apply, videoW, videoH)
                            }

                            override fun onSurfaceTextureSizeChanged(
                                surface: android.graphics.SurfaceTexture,
                                width: Int,
                                height: Int,
                            ) {
                                applyTextureCenterCropMatrix(this@apply, videoW, videoH)
                            }

                            override fun onSurfaceTextureDestroyed(surface: android.graphics.SurfaceTexture): Boolean = true
                            override fun onSurfaceTextureUpdated(surface: android.graphics.SurfaceTexture) = Unit
                        }
                        addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                            (v as? TextureView)?.let { tv ->
                                applyTextureCenterCropMatrix(tv, videoW, videoH)
                            }
                        }
                        readyPlayer.setVideoTextureView(this)
                    }
                },
                update = { textureView ->
                    if (!isReleased) {
                        applyTextureCenterCropMatrix(textureView, videoW, videoH)
                    }
                },
                onRelease = { textureView ->
                    runCatching { readyPlayer.clearVideoTextureView(textureView) }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (hasRenderedFirstFrame) 1f else 0f },
            )
        }

        // Small mute/unmute icon at top-right during intro
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 12.dp, end = 14.dp),
        ) {
            IconButton(
                onClick = { isMuted = !isMuted },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.34f))
                    .background(Color.White.copy(alpha = 0.12f))
                    .border(
                        width = 1.dp,
                        brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.16f))
                        ),
                        shape = CircleShape,
                    )
                    .testTag("splash_mute_toggle"),
            ) {
                Icon(
                    imageVector = if (isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                    contentDescription = if (isMuted) "Unmute opening music" else "Mute opening music",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        // Bottom controls appear only after 3 seconds ("no UI, no skip bar at first")
        AnimatedVisibility(
            visible = showBottomControls,
            enter = fadeIn(animationSpec = tween(350)),
            exit = fadeOut(animationSpec = tween(200)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // Bottom-left: "Don't show again" checkbox
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.38f))
                        .background(Color.White.copy(alpha = 0.12f))
                        .border(
                            width = 1.dp,
                            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.40f), Color.White.copy(alpha = 0.16f))
                            ),
                            shape = RoundedCornerShape(50),
                        )
                        .clickable {
                            val next = !dontShowAgain
                            dontShowAgain = next
                            onDontShowAgainChanged(next)
                        }
                        .padding(start = 4.dp, end = 14.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = dontShowAgain,
                        onCheckedChange = { checked ->
                            dontShowAgain = checked
                            onDontShowAgainChanged(checked)
                        },
                        colors = CheckboxDefaults.colors(
                            checkedColor = LunaMint,
                            checkmarkColor = ObsidianBackground,
                            uncheckedColor = Color.White.copy(alpha = 0.85f),
                        ),
                        modifier = Modifier.testTag("splash_dont_show_again_checkbox"),
                    )
                    Text(
                        text = "Don't show again",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Bottom-right: "Skip >>" button
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.40f))
                        .background(Color.White.copy(alpha = 0.14f))
                        .border(
                            width = 1.dp,
                            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.45f), Color.White.copy(alpha = 0.18f))
                            ),
                            shape = RoundedCornerShape(50),
                        )
                        .clickable(onClick = ::triggerSkipExit)
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .testTag("splash_skip_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Skip >>",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                    )
                }
            }
        }
    }
}

private const val SKIP_APPEAR_DELAY_MS = 3_000L
private const val WREATH_DISSOLVE_START_MS = 23_300L

private fun isPhoneMutedOrSilent(context: Context): Boolean {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
    val ringer = audioManager.ringerMode
    if (ringer == AudioManager.RINGER_MODE_SILENT || ringer == AudioManager.RINGER_MODE_VIBRATE) {
        return true
    }
    return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
}
