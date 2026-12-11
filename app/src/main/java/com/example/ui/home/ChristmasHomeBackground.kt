package com.example.ui.home

import android.content.Context
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.example.R

/**
 * Pure math helper for TextureView center-crop (FILL / COVER) scaling.
 * Returns (scaleX, scaleY) relative to the stretched TextureView coordinate space
 * so that the video preserves its true aspect ratio and completely covers the view
 * with zero top/bottom/side black bars on any phone, foldable, or tablet screen.
 */
internal fun computeCenterCropFillScale(
    viewWidth: Float,
    viewHeight: Float,
    videoWidth: Float,
    videoHeight: Float,
): Pair<Float, Float> {
    if (viewWidth <= 0f || viewHeight <= 0f || videoWidth <= 0f || videoHeight <= 0f) {
        return 1f to 1f
    }
    val fillScale = maxOf(viewWidth / videoWidth, viewHeight / videoHeight)
    val scaledW = videoWidth * fillScale
    val scaledH = videoHeight * fillScale
    return (scaledW / viewWidth) to (scaledH / viewHeight)
}

internal fun applyTextureCenterCropMatrix(
    textureView: TextureView,
    videoWidth: Float,
    videoHeight: Float,
) {
    val vw = textureView.width.toFloat()
    val vh = textureView.height.toFloat()
    if (vw <= 0f || vh <= 0f || videoWidth <= 0f || videoHeight <= 0f) return
    val (sx, sy) = computeCenterCropFillScale(vw, vh, videoWidth, videoHeight)
    val matrix = Matrix()
    matrix.setScale(sx, sy, vw * 0.5f, vh * 0.5f)
    textureView.setTransform(matrix)
    textureView.invalidate()
}

/**
 * Fixed full-screen Christmas animated/static Home background with a 55% black contrast scrim.
 * - Uses TextureView + center-crop FILL Matrix for true full-bleed 9:16+ coverage beneath Compose UI.
 * - Mutes audio cleanly and never requests audio focus so user music keeps playing.
 * - Pauses when Lifecycle leaves RESUMED and releases on dispose.
 * - Falls back to the extracted static first frame when animated is OFF, Reduce Motion is ON,
 *   or if hardware decoder playback errors/hasn't rendered its first frame yet.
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
        // Static first-frame poster (always underneath; stays visible if video hasn't rendered or fails)
        Image(
            painter = painterResource(id = R.drawable.bg_christmas_first_frame),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )

        var videoAttachReady by remember { mutableStateOf(false) }
        LaunchedEffect(animateVideo) {
            if (animateVideo) {
                withFrameNanos { }
                videoAttachReady = true
            } else {
                videoAttachReady = false
            }
        }

        if (animateVideo && videoAttachReady) {
            var playerFailed by remember(context) { mutableStateOf(false) }
            var videoW by remember { mutableFloatStateOf(540f) }
            var videoH by remember { mutableFloatStateOf(970f) }
            var textureViewRef by remember { mutableStateOf<TextureView?>(null) }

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
                val playerListener = object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        playerFailed = false
                        textureViewRef?.let { tv ->
                            applyTextureCenterCropMatrix(tv, videoW, videoH)
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY && exoPlayer.playWhenReady) {
                            exoPlayer.play()
                        }
                    }

                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        if (videoSize.width > 0 && videoSize.height > 0) {
                            videoW = videoSize.width * videoSize.pixelWidthHeightRatio
                            videoH = videoSize.height.toFloat()
                            textureViewRef?.let { tv ->
                                tv.post { applyTextureCenterCropMatrix(tv, videoW, videoH) }
                            }
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        playerFailed = true
                    }
                }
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
                exoPlayer.addListener(playerListener)
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    exoPlayer.removeListener(playerListener)
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    exoPlayer.release()
                }
            }

            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        isOpaque = false
                        textureViewRef = this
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
                        exoPlayer.setVideoTextureView(this)
                    }
                },
                update = { textureView ->
                    textureViewRef = textureView
                    applyTextureCenterCropMatrix(textureView, videoW, videoH)
                },
                onRelease = { textureView ->
                    if (textureViewRef === textureView) textureViewRef = null
                    runCatching { exoPlayer.clearVideoTextureView(textureView) }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (playerFailed) 0f else 1f },
            )
        }

        // Contrast scrim so foreground white text & Liquid Glass cards remain crisp while tree lights shine
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.50f)),
        )
    }
}

@Composable
fun LunaGlowIconBadge(
    colors: List<Color>,
    size: Dp = 44.dp,
    glowAlpha: Float = 0.38f,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                colors.first().copy(alpha = glowAlpha),
                                colors.last().copy(alpha = glowAlpha * 0.45f),
                                Color.Transparent,
                            ),
                            radius = this.size.minDimension * 0.86f,
                        ),
                        radius = this.size.minDimension * 0.86f,
                    )
                },
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .shadow(10.dp, CircleShape, ambientColor = colors.first(), spotColor = colors.last())
                .clip(CircleShape)
                .background(Brush.linearGradient(colors))
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.55f),
                            Color.White.copy(alpha = 0.16f),
                        )
                    ),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

/**
 * Liquid Glass surface container:
 * - White 12% base fill
 * - 20dp blur on frosted backdrop layer only (API 31+ & when reduceMotion is false) so text stays razor sharp
 * - Specular directional 1dp white border (brighter top edge -> soft bottom edge)
 * - Top gloss highlight gradient
 * - 24dp default corner radius
 */
@Composable
fun LiquidGlassContainer(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    reduceMotion: Boolean = false,
    tintOverlay: Color = Color.Transparent,
    borderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val borderBrush = if (borderColor != null) {
        Brush.verticalGradient(listOf(borderColor, borderColor))
    } else {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.38f),
                Color.White.copy(alpha = 0.22f),
                Color.White.copy(alpha = 0.14f),
            )
        )
    }
    Box(
        modifier = modifier
            .clip(shape)
            .border(BorderStroke(borderWidth, borderBrush), shape),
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
