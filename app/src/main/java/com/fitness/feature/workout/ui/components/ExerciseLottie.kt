package com.fitness.feature.workout.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext

/**
 * 动作骨骼 Lottie 展示组件（T02/T03 共用）：
 * - Composition 按 asset 路径由 Lottie 内置缓存复用；
 * - 首帧 WebP 缩略图立即静态占位，避免解码期间闪白；
 * - isPlaying=false 时取消帧推进，冻结在当前帧，非可视项不消耗动画帧。
 */
@Composable
fun ExerciseLottie(
    lottieAsset: String,
    modifier: Modifier = Modifier,
    thumbnailAsset: String? = null,
    isPlaying: Boolean = true,
    speed: Float = 1f,
    contentDescription: String? = null,
) {
    val context = LocalContext.current
    val containerColor = MaterialTheme.colorScheme.surfaceVariant
    val placeholderColor = MaterialTheme.colorScheme.onSurfaceVariant
    val composition by rememberLottieComposition(LottieCompositionSpec.Asset(lottieAsset))

    val thumbnail by produceState<ImageBitmap?>(initialValue = null, key1 = thumbnailAsset) {
        if (thumbnailAsset.isNullOrBlank()) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inScaled = false }
                context.assets.open(thumbnailAsset).use { input ->
                    BitmapFactory.decodeStream(input, null, opts)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier.background(containerColor),
    ) {
        if (composition == null) {
            val thumb = thumbnail
            if (thumb != null) {
                Image(
                    bitmap = thumb,
                    contentDescription = contentDescription,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    drawCircle(placeholderColor, radius = size.minDimension * 0.08f, center = Offset(cx, size.height * 0.3f))
                }
            }
        } else {
            LottieAnimation(
                composition = composition,
                modifier = Modifier.fillMaxSize(),
                isPlaying = isPlaying,
                speed = speed,
                iterations = LottieConstants.IterateForever,
            )
        }
    }
}
