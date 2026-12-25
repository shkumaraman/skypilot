package com.example.ui.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.BrandAmber
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.LightCanvas
import kotlinx.coroutines.delay

private val CHAR_REVEAL_FRACTIONS = floatArrayOf(
    0f,
    34f / 228f,
    62f / 228f,
    90f / 228f,
    119f / 228f,
    144f / 228f,
    170f / 228f,
    198f / 228f,
    1f
)

@Composable
fun SkyPilotSplashScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    var logoVisible by remember { mutableStateOf(false) }
    var typedChars by remember { mutableIntStateOf(0) }

    val logoScale by animateFloatAsState(
        targetValue = if (logoVisible) 1f else 0.86f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
        label = "splashLogoScale"
    )
    val logoAlpha by animateFloatAsState(
        targetValue = if (logoVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 280),
        label = "splashLogoAlpha"
    )

    val cursorTransition = rememberInfiniteTransition(label = "typewriterCursor")
    val cursorAlpha by cursorTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420),
            repeatMode = RepeatMode.Reverse
        ),
        label = "cursorBlink"
    )

    LaunchedEffect(Unit) {
        logoVisible = true
        delay(140L)
        for (i in 1..8) {
            typedChars = i
            delay(75L)
        }
        delay(760L)
        onFinished()
    }

    val wordmarkWidth = 228.dp
    val wordmarkHeight = 46.dp
    val revealWidth = wordmarkWidth * CHAR_REVEAL_FRACTIONS[typedChars.coerceIn(0, 8)]

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LightCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onFinished
            )
            .testTag("splash_screen")
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(R.drawable.skypilot_logo),
                contentDescription = stringResource(R.string.app_name),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(116.dp)
                    .scale(logoScale)
                    .alpha(logoAlpha)
                    .testTag("splash_logo")
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(revealWidth)
                        .height(wordmarkHeight)
                        .clipToBounds()
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_skypilot_wordmark),
                        contentDescription = stringResource(R.string.app_name),
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier
                            .width(wordmarkWidth)
                            .height(wordmarkHeight)
                            .testTag("splash_wordmark_svg")
                    )
                }
                Box(
                    modifier = Modifier
                        .padding(start = 2.dp, bottom = 3.dp)
                        .width(3.dp)
                        .height(28.dp)
                        .alpha(cursorAlpha)
                        .clip(RoundedCornerShape(2.dp))
                        .background(BrandAmber)
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp)
                .alpha(logoAlpha)
                .testTag("splash_ska_footer"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(R.string.splash_from_label),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 1.6.sp
                ),
                color = InkSecondary
            )
            Image(
                painter = painterResource(R.drawable.ic_ska_wordmark),
                contentDescription = stringResource(R.string.splash_ska_brand),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .width(74.dp)
                    .height(24.dp)
                    .testTag("splash_ska_svg")
            )
        }
    }
}
