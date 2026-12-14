package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

internal const val WELCOME_SPLASH_DURATION_MS = 5000
internal const val WELCOME_SPLASH_EXIT_MS = 400
internal const val WELCOME_SPLASH_HOLD_MS = WELCOME_SPLASH_DURATION_MS - WELCOME_SPLASH_EXIT_MS

private val SplashBackground = Color(0xFFF4F8FB)
private val SplashNavy = Color(0xFF080677)
private val SplashGreen = Color(0xFF087C09)
private val SplashOrange = Color(0xFFFF952E)

private fun stage(progress: Float, start: Float, end: Float): Float =
    FastOutSlowInEasing.transform(((progress - start) / (end - start)).coerceIn(0f, 1f))

/** Entirely local launch artwork. No login, network, storage or Firebase dependency. */
@Composable
fun SplashScreen(modifier: Modifier = Modifier) {
    val timeline = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        timeline.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = WELCOME_SPLASH_HOLD_MS, easing = LinearEasing)
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(SplashBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp)
            .testTag("app_splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.sk_welcome_logo),
                contentDescription = "SK Mobile Shoppy & Electronics Logo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .fillMaxWidth()
                    .aspectRatio(400f / 330f)
                    .graphicsLayer {
                        val reveal = stage(timeline.value, 0f, 0.38f)
                        alpha = reveal
                        scaleX = 0.88f + 0.12f * reveal
                        scaleY = scaleX
                        rotationY = -12f * (1f - reveal)
                        cameraDistance = 12f * density
                    }
                    .testTag("splash_logo_image")
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "Welcome to SK Family",
                color = SplashNavy,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.25.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .graphicsLayer {
                        val reveal = stage(timeline.value, 0.32f, 0.65f)
                        alpha = reveal
                        translationY = 14.dp.toPx() * (1f - reveal)
                    }
                    .testTag("splash_brand_title")
            )

            Spacer(modifier = Modifier.height(16.dp))

            Box(
                modifier = Modifier
                    .width(84.dp)
                    .height(3.dp)
                    .graphicsLayer {
                        val reveal = stage(timeline.value, 0.50f, 0.78f)
                        alpha = reveal
                        scaleX = reveal
                    }
                    .background(
                        brush = Brush.horizontalGradient(
                            listOf(SplashOrange, Color.White, SplashGreen)
                        ),
                        shape = RoundedCornerShape(50)
                    )
            )
        }
    }
}
