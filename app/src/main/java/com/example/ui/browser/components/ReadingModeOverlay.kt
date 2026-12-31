package com.example.ui.browser.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.browser.ArticleBlockType
import com.example.ui.browser.ReadingModeState
import com.example.ui.theme.GlideMotion

@Composable
fun ReadingModeOverlay(
    state: ReadingModeState,
    fontScale: Float,
    onExit: () -> Unit,
    onDecreaseFont: () -> Unit,
    onIncreaseFont: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = state !is ReadingModeState.Hidden,
        enter =
            fadeIn(GlideMotion.effectsSpring()) +
                slideInVertically(GlideMotion.offsetSpring()) { it / 10 },
        exit =
            fadeOut(GlideMotion.effectsSpring()) +
                slideOutVertically(GlideMotion.offsetSpring()) { it / 10 },
        modifier = modifier.fillMaxSize(),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().testTag("reading_mode_overlay"),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Clean reader toolbar without heavy chrome.
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onExit,
                        modifier = Modifier.testTag("reading_mode_exit_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_exit_reading_mode),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = stringResource(R.string.reading_mode_label),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                    IconButton(
                        onClick = onDecreaseFont,
                        enabled = fontScale > 0.86f,
                        modifier = Modifier.testTag("reading_mode_font_decrease"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TextDecrease,
                            contentDescription = stringResource(R.string.reading_mode_text_smaller),
                        )
                    }
                    IconButton(
                        onClick = onIncreaseFont,
                        enabled = fontScale < 1.44f,
                        modifier = Modifier.testTag("reading_mode_font_increase"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TextIncrease,
                            contentDescription = stringResource(R.string.reading_mode_text_larger),
                        )
                    }
                }

                when (state) {
                    ReadingModeState.Hidden -> Unit

                    ReadingModeState.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator()
                                Text(
                                    text = stringResource(R.string.reading_mode_loading),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    is ReadingModeState.Unavailable -> {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(36.dp),
                                )
                                Text(
                                    text = stringResource(R.string.reading_mode_unavailable),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }

                    is ReadingModeState.Ready -> {
                        val article = state.article
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.TopCenter,
                        ) {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize().widthIn(max = 640.dp),
                                contentPadding =
                                    PaddingValues(
                                        start = 24.dp,
                                        end = 24.dp,
                                        top = 12.dp,
                                        bottom = 128.dp,
                                    ),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                item {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            text =
                                                listOfNotNull(
                                                    article.siteName.takeIf { it.isNotBlank() },
                                                    stringResource(
                                                        R.string.reading_mode_minutes_fmt,
                                                        article.readMinutes,
                                                    ),
                                                ).joinToString(" · "),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = article.title,
                                            style =
                                                MaterialTheme.typography.headlineMedium.copy(
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = (26f * fontScale).sp,
                                                    lineHeight = (34f * fontScale).sp,
                                                ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        if (article.byline.isNotBlank()) {
                                            Text(
                                                text = article.byline,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant
                                        )
                                    }
                                }

                                items(article.blocks) { block ->
                                    when (block.type) {
                                        ArticleBlockType.HEADING -> {
                                            Text(
                                                text = block.text,
                                                style =
                                                    MaterialTheme.typography.titleLarge.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = (20f * fontScale).sp,
                                                        lineHeight = (28f * fontScale).sp,
                                                    ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(top = 8.dp),
                                            )
                                        }

                                        ArticleBlockType.QUOTE -> {
                                            Row(
                                                modifier =
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .height(IntrinsicSize.Min)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(
                                                            MaterialTheme.colorScheme.surfaceContainerLow
                                                        )
                                                        .padding(14.dp),
                                            ) {
                                                Box(
                                                    modifier =
                                                        Modifier
                                                            .width(3.dp)
                                                            .fillMaxHeight()
                                                            .background(
                                                                MaterialTheme.colorScheme.primary
                                                            )
                                                )
                                                Spacer(modifier = Modifier.width(12.dp))
                                                Text(
                                                    text = block.text,
                                                    style =
                                                        MaterialTheme.typography.bodyLarge.copy(
                                                            fontStyle = FontStyle.Italic,
                                                            fontSize = (16.5f * fontScale).sp,
                                                            lineHeight = (26f * fontScale).sp,
                                                        ),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }

                                        ArticleBlockType.LIST_ITEM -> {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
                                            ) {
                                                Text(
                                                    text = "•",
                                                    style =
                                                        MaterialTheme.typography.bodyLarge.copy(
                                                            fontSize = (17f * fontScale).sp,
                                                            lineHeight = (27f * fontScale).sp,
                                                        ),
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(end = 10.dp),
                                                )
                                                Text(
                                                    text = block.text,
                                                    style =
                                                        MaterialTheme.typography.bodyLarge.copy(
                                                            fontSize = (17f * fontScale).sp,
                                                            lineHeight = (27f * fontScale).sp,
                                                        ),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                            }
                                        }

                                        ArticleBlockType.PARAGRAPH -> {
                                            Text(
                                                text = block.text,
                                                style =
                                                    MaterialTheme.typography.bodyLarge.copy(
                                                        fontSize = (17f * fontScale).sp,
                                                        lineHeight = (28f * fontScale).sp,
                                                    ),
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
