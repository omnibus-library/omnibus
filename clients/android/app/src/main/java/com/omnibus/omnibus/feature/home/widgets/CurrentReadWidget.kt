package com.omnibus.omnibus.feature.home.widgets

import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.PositionConfidence
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.data.library.ResumePoint
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.map
import com.omnibus.omnibus.feature.library.ContinueCard
import com.omnibus.omnibus.feature.library.continueCardsOf
import com.omnibus.omnibus.feature.library.continuePointsOf
import com.omnibus.omnibus.feature.library.selectionAfterRefresh
import com.omnibus.omnibus.feature.library.ui.ContinueCarousel
import com.omnibus.omnibus.feature.library.ui.PageDots
import com.omnibus.omnibus.feature.library.ui.continueCardColors
import com.omnibus.omnibus.feature.library.ui.coverIdentity
import com.omnibus.omnibus.feature.library.ui.isLightGround
import com.omnibus.omnibus.feature.library.ui.rememberContinueCarouselState
import com.omnibus.omnibus.ui.components.BookCover
import com.omnibus.omnibus.ui.components.coverShadow
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoLabelStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlin.math.roundToInt

/** A card of Current Read, with the chapter it is in when the server resolved one. */
internal data class HomeCard(val card: ContinueCard, val chapter: Chapter?)

/** A chapter [number] of [total]. */
internal data class Chapter(val number: Int, val total: Int)

/** The chapter the server places [point] in, when it is sure. */
internal fun chapterOf(point: ResumePoint): Chapter? {
    val resolved = point.record.resolved ?: return null
    val number = resolved.chapterOrdinal ?: return null
    val total = resolved.chaptersTotal ?: return null
    return Chapter(number, total).takeIf { resolved.confidence == PositionConfidence.High }
}

/** The cards Current Read shows for [points]: the Continue hero's, in its order, each with its chapter. */
internal fun homeCardsOf(points: List<ResumePoint>, nowMillis: Long): List<HomeCard> =
    continuePointsOf(points).zip(continueCardsOf(points, nowMillis)) { point, card -> HomeCard(card, chapterOf(point)) }

/**
 * Current Read: the books in progress, one at a time, swiped between with page dots. At 3×2 it is the Library's Continue
 * carousel; smaller it is a card on the widget's own ground with the same swipe. Tapping a card resumes its book.
 */
@Composable
internal fun CurrentReadWidget(
    item: HomeItem,
    state: WidgetState<WidgetData>,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
) {
    val cards = remember(state) {
        state.map { data -> (data as? WidgetData.CurrentRead)?.let { homeCardsOf(it.points, System.currentTimeMillis()) }.orEmpty() }
    }
    val hero = item.size == WidgetSize.ThreeByTwo
    WidgetFrame(
        kind = WidgetKind.CurrentRead,
        size = item.size,
        state = cards,
        onRetry = { intents.onRetry(item) },
        modifier = modifier,
        nudge = WidgetNudge(R.string.home_current_read_empty, intents.onOpenLibrary, eyebrow = R.string.continue_eyebrow_reading),
        isEmpty = { it.isEmpty() },
        ownCard = hero,
    ) { loaded ->
        if (hero) {
            HeroCarousel(loaded.map { it.card }, intents)
        } else {
            CompactCurrentRead(loaded, item.size, intents)
        }
    }
}

@Composable
private fun HeroCarousel(cards: List<ContinueCard>, intents: HomeIntents) {
    val carouselState = rememberContinueCarouselState { cards.size }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = selectionAfterRefresh(selectedId, cards.map { it.id })
    LaunchedEffect(selected, cards) {
        intents.onPageShown(WidgetKind.CurrentRead, cards.indexOfFirst { it.id == selected }.coerceAtLeast(0))
    }
    Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.TopCenter) {
        ContinueCarousel(
            cards = cards,
            selectedId = selected,
            state = carouselState,
            onSettled = { selectedId = it },
            onOpenBook = intents.onOpenBook,
            onResume = intents.onResume,
            onShowContextMenu = {},
            horizontalPadding = 0.dp,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactCurrentRead(cards: List<HomeCard>, size: WidgetSize, intents: HomeIntents) {
    val pager = rememberPagerState { cards.size }
    val currentIntents by rememberUpdatedState(intents)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { currentIntents.onPageShown(WidgetKind.CurrentRead, it) }
    }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page -> CompactCard(cards[page], size, intents) }
        if (cards.size > 1) {
            // The dots sit in the card's own padding at the bottom, or at the top right of a 2×2.
            val dots = if (size == WidgetSize.TwoByTwo) {
                Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = WidgetPadding)
            } else {
                Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp)
            }
            PageDots(cards.size, pager.settledPage, dots)
        }
    }
}

/** The cover of a book is this much wider than it is tall. */
private const val COVER_ASPECT = 2f / 3f

@Composable
private fun CompactCard(home: HomeCard, size: WidgetSize, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val card = home.card
    val identity = remember(card.book) { card.book.coverIdentity() }
    val colors = remember(identity.tone, palette.bg0) { continueCardColors(identity.tone, isLightGround(palette.bg0)) }
    val listening = card.medium == ProgressFormat.Listening
    val resumeLabel = stringResource(if (listening) R.string.continue_play else R.string.continue_read)
    val percent = card.fraction?.let { (it * 100).roundToInt() }
    val chapter = home.chapter?.let { stringResource(R.string.home_current_read_chapter, it.number, it.total) }
    val byline = listOfNotNull(card.book.authorDisplay, chapter.takeIf { size == WidgetSize.ThreeByOne }).joinToString(" · ")
    BoxWithConstraints(Modifier.fillMaxSize().clickable(onClickLabel = resumeLabel) { intents.onResume(card.id) }.widgetPadding()) {
        val width = maxWidth
        val height = maxHeight
        when (size) {
            WidgetSize.OneByOne -> Column(
                Modifier.fillMaxSize().semantics { contentDescription = card.book.displayTitle },
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                // The cover takes the height the title and the bar leave it, and the percent the width the cover leaves.
                val cover = minOf(63.dp, height - TitleLine - BarHeight - Spacing.xs * 2)
                val beside = width - cover * COVER_ASPECT - Spacing.sm
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.Top) {
                    BookCover(identity, Modifier.width(cover * COVER_ASPECT).coverShadow(3.dp))
                    percent?.let {
                        Text(
                            text = "$it%",
                            style = displayTextStyle(if (beside >= 44.dp) 24 else if (beside >= 36.dp) 20 else 16, palette.ink0, FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Clip,
                        )
                    }
                }
                Text(card.book.displayTitle, style = uiTextStyle(12, FontWeight.SemiBold, palette.ink0), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                ReadBar(card.fraction, colors.rule)
            }

            WidgetSize.TwoByTwo -> {
                // The cover is what gives when the card is short: the title, the bar and the button keep their room.
                val cover = (height - TitleBlock - BarHeight - ButtonHeight - Spacing.sm * 3).coerceIn(MinTallCover, 96.dp)
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        BookCover(identity, Modifier.width(minOf(64.dp, cover * COVER_ASPECT)).coverShadow(4.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Eyebrow(listening, R.string.home_current_read_reading, R.string.home_current_read_listening)
                            percent?.let { Text("$it%", style = displayTextStyle(30, palette.ink0, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Clip) }
                            chapter?.let { Text(it, style = uiTextStyle(11, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(card.book.displayTitle, style = displayTextStyle(22, palette.ink0, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(card.book.authorDisplay, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    ReadBar(card.fraction, colors.rule)
                    Spacer(Modifier.weight(1f))
                    ResumeButton(listening, resumeLabel, colors.rule)
                }
            }

            else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                BookCover(identity, Modifier.width(minOf(58.dp, height * COVER_ASPECT)).coverShadow(4.dp))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                    Eyebrow(listening, R.string.continue_eyebrow_reading, R.string.continue_eyebrow_listening)
                    Text(card.book.displayTitle, style = displayTextStyle(22, palette.ink0, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(byline, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { ReadBar(card.fraction, colors.rule) }
                        percent?.let { Text("$it%", style = monoTextStyle(10.sp, palette.ink2), maxLines = 1) }
                    }
                }
            }
        }
    }
}

private val TitleLine = 15.dp
private val BarHeight = 4.dp
private val ButtonHeight = 36.dp
private val MinTallCover = 48.dp

/** A 2×2 card's title and author: Cormorant 22 over a 12sp line, and the gap between them. */
private val TitleBlock = 43.dp

/** The small mono line over a card's text, naming what the reader is doing. */
@Composable
private fun Eyebrow(listening: Boolean, @StringRes reading: Int, @StringRes listeningLabel: Int) {
    Text(
        text = stringResource(if (listening) listeningLabel else reading).uppercase(),
        style = monoLabelStyle(10.sp, OmnibusTheme.palette.ink2),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A 4dp bar of how far through the book the reader is, empty when there is no honest fraction. */
@Composable
private fun ReadBar(fraction: Double?, color: Color) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(BarHeight).clip(CircleShape).background(OmnibusTheme.palette.bg3)) {
        Box(Modifier.width(maxWidth * (fraction ?: 0.0).toFloat()).fillMaxHeight().background(color))
    }
}

/** The full-width 36dp button under a 2×2 card, filled with the book's tone and carrying a book or play icon. */
@Composable
private fun ResumeButton(listening: Boolean, label: String, fill: Color) {
    val palette = OmnibusTheme.palette
    Row(
        Modifier.fillMaxWidth().height(ButtonHeight).clip(CircleShape).background(fill),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(if (listening) R.drawable.ic_play else R.drawable.ic_category_ebooks),
            contentDescription = null,
            tint = palette.accentInk,
            modifier = Modifier.size(if (listening) 14.dp else 16.dp),
        )
        Text(label, style = uiTextStyle(13, FontWeight.SemiBold, palette.accentInk), maxLines = 1)
    }
}
