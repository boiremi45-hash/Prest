package com.example.ui.home

import android.net.Uri
import android.os.Build
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.R

/**
 * Fixed full-screen Christmas animated/static Home background with a 55% black contrast scrim.
 * - Uses TextureView + RESIZE_MODE_ZOOM for full 9:16 coverage beneath Compose UI.
 * - Mutes audio cleanly and never requests audio focus so user music keeps playing.
 * - Pauses when Lifecycle leaves RESUMED and releases on dispose.
 * - Falls back to the extracted static first frame when animated is OFF or Reduce Motion is ON,
 *   and displays the static frame beneath ExoPlayer so startup never flashes black.
 */
@OptIn(UnstableApi::class)
@Composable
fun ChristmasHomeBackground(
    animateVideo: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    Box(modifier = modifier.fillMaxSize()) {
        // Static first-frame poster (also serves as the instant non-black backdrop before video first frame)
        Image(
            painter = painterResource(id = R.drawable.bg_christmas_first_frame),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        if (animateVideo) {
            val exoPlayer = remember(context) {
                ExoPlayer.Builder(context).build().apply {
                    val rawUri = Uri.parse("android.resource://${context.packageName}/${R.raw.luna_christmas_bg}")
                    setMediaItem(MediaItem.fromUri(rawUri))
                    setAudioAttributes(AudioAttributes.DEFAULT, false)
                    volume = 0f
                    repeatMode = Player.REPEAT_MODE_ALL
                    playWhenReady = true
                    prepare()
                }
            }

            DisposableEffect(lifecycleOwner, exoPlayer) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> {
                            exoPlayer.playWhenReady = true
                            exoPlayer.play()
                        }
                        Lifecycle.Event.ON_PAUSE,
                        Lifecycle.Event.ON_STOP -> {
                            exoPlayer.playWhenReady = false
                            exoPlayer.pause()
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    exoPlayer.release()
                }
            }

            AndroidView(
                factory = { ctx ->
                    val playerView = LayoutInflater.from(ctx)
                        .inflate(R.layout.christmas_bg_player_view, null, false) as PlayerView
                    playerView.player = exoPlayer
                    playerView.useController = false
                    playerView
                },
                update = { playerView ->
                    if (playerView.player !== exoPlayer) {
                        playerView.player = exoPlayer
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 55% black contrast scrim so foreground white text & glass cards remain legible
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f)),
        )
    }
}

/**
 * Liquid Glass surface container:
 * - White 12% base fill
 * - 20dp blur on frosted backdrop layer only (API 31+ & when reduceMotion is false) so text stays razor sharp
 * - 1dp white 25% border
 * - Top gloss highlight gradient
 * - 24dp default corner radius
 */
@Composable
fun LiquidGlassContainer(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    reduceMotion: Boolean = false,
    tintOverlay: Color = Color.Transparent,
    borderColor: Color = Color.White.copy(alpha = 0.25f),
    borderWidth: Dp = 1.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .border(BorderStroke(borderWidth, borderColor), shape),
    ) {
        LiquidGlassBackdropLayers(
            shape = shape,
            reduceMotion = reduceMotion,
            tintOverlay = tintOverlay,
        )
        content()
    }
}

@Composable
fun DashedLiquidGlassContainer(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    reduceMotion: Boolean = false,
    dashColor: Color = Color.White.copy(alpha = 0.38f),
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                val radiusPx = cornerRadius.toPx()
                drawRoundRect(
                    color = dashColor,
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    style = Stroke(
                        width = 1.4.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f),
                    ),
                )
            },
    ) {
        LiquidGlassBackdropLayers(
            shape = shape,
            reduceMotion = reduceMotion,
            tintOverlay = Color.Transparent,
        )
        content()
    }
}

@Composable
private fun BoxScope.LiquidGlassBackdropLayers(
    shape: Shape,
    reduceMotion: Boolean,
    tintOverlay: Color,
) {
    val frostBlurModifier = if (!reduceMotion && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(20.dp)
    } else {
        Modifier
    }

    // Blurred internal frost sheen layer (kept separate from foreground text!)
    Box(
        modifier = Modifier
            .matchParentSize()
            .then(frostBlurModifier)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.16f),
                        Color.White.copy(alpha = 0.10f),
                        Color.White.copy(alpha = 0.13f),
                    )
                ),
                shape = shape,
            ),
    )

    // Base 12% white fill + optional subtle glass color tint
    Box(
        modifier = Modifier
            .matchParentSize()
            .background(Color.White.copy(alpha = 0.12f), shape)
            .then(
                if (tintOverlay != Color.Transparent) {
                    Modifier.background(tintOverlay, shape)
                } else {
                    Modifier
                }
            ),
    )

    // Top gloss highlight reflection
    Box(
        modifier = Modifier
            .align(Alignment.TopCenter)
            .fillMaxWidth()
            .height(22.dp)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.22f),
                        Color.White.copy(alpha = 0.05f),
                        Color.Transparent,
                    )
                )
            ),
    )
}
