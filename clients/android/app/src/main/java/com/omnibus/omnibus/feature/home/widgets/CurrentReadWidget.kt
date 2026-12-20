package com.omnibus.omnibus.feature.home.widgets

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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.ProgressFormat
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.map
import com.omnibus.omnibus.feature.library.ContinueCard
import com.omnibus.omnibus.feature.library.continueCardsOf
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
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/**
 * Current Read: the books in progress, one at a time, swiped between with page dots. At 3×2 it is the Library's Continue
 * carousel; smaller it is a compact card with the same swipe. Tapping a card resumes its book.
 */
@Composable
internal fun CurrentReadWidget(
    item: HomeItem,
    state: WidgetState<WidgetData>,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
) {
    val cards = remember(state) {
        state.map { data -> (data as? WidgetData.CurrentRead)?.let { continueCardsOf(it.points, System.currentTimeMillis()) }.orEmpty() }
    }
    WidgetFrame(
        kind = WidgetKind.CurrentRead,
        size = item.size,
        state = cards,
        onRetry = { intents.onRetry(item) },
        modifier = modifier,
        nudge = WidgetNudge(R.string.home_current_read_empty, intents.onOpenLibrary),
        isEmpty = { it.isEmpty() },
        ownCard = true,
    ) { loaded ->
        if (item.size == WidgetSize.ThreeByTwo) {
            HeroCarousel(loaded, intents)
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
    Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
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
private fun CompactCurrentRead(cards: List<ContinueCard>, size: WidgetSize, intents: HomeIntents) {
    val pager = rememberPagerState { cards.size }
    val currentIntents by rememberUpdatedState(intents)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { currentIntents.onPageShown(WidgetKind.CurrentRead, it) }
    }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page -> CompactCard(cards[page], size, cards.size > 1, intents) }
        if (cards.size > 1) {
            PageDots(cards.size, pager.settledPage, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
        }
    }
}

@Composable
private fun CompactCard(card: ContinueCard, size: WidgetSize, hasDots: Boolean, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val identity = remember(card.book) { card.book.coverIdentity() }
    val colors = remember(identity.tone, palette.bg0) { continueCardColors(identity.tone, isLightGround(palette.bg0)) }
    val listening = card.medium == ProgressFormat.Listening
    val resumeLabel = stringResource(if (listening) R.string.continue_play else R.string.continue_read)
    Box(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(Radius.lg))
            .background(Brush.linearGradient(listOf(colors.baseStart, colors.baseEnd)))
            .clickable(onClickLabel = resumeLabel) { intents.onResume(card.id) }
            .padding(start = 10.dp, top = 10.dp, end = 10.dp, bottom = if (hasDots) DotsClearance else 10.dp),
    ) {
        when (size) {
            WidgetSize.OneByOne -> Column(
                Modifier.fillMaxSize().semantics { contentDescription = card.book.displayTitle },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BookCover(identity, Modifier.weight(1f).align(Alignment.CenterHorizontally).coverShadow(4.dp))
                ReadBar(card.fraction, colors.rule)
            }

            WidgetSize.TwoByTwo -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Row(Modifier.height(TallCoverHeight), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BookCover(identity, Modifier.fillMaxHeight().coverShadow(4.dp))
                    TitleAndAuthor(card, titleSize = 18, Modifier.weight(1f))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReadBar(card.fraction, colors.rule)
                    ResumePill(listening, resumeLabel)
                }
            }

            else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BookCover(identity, Modifier.fillMaxHeight().coverShadow(4.dp))
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
                    TitleAndAuthor(card, titleSize = if (size == WidgetSize.TwoByOne) 16 else 20)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReadBar(card.fraction, colors.rule)
                        if (size == WidgetSize.ThreeByOne) ResumePill(listening, resumeLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun TitleAndAuthor(card: ContinueCard, titleSize: Int, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = card.book.displayTitle,
            style = displayTextStyle(titleSize, palette.ink0),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = card.book.authorDisplay,
            style = uiTextStyle(12, FontWeight.Normal, palette.ink2),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Room under a compact card for the page dots. */
private val DotsClearance = 18.dp

/** The cover's height on a 2×2 card, which leaves the rest for the bar and the pill. */
private val TallCoverHeight = 92.dp

/** A thin bar of how far through the book the reader is, empty when there is no honest fraction. */
@Composable
private fun ReadBar(fraction: Double?, color: Color) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.14f))) {
        Box(Modifier.width(maxWidth * (fraction ?: 0.0).toFloat()).fillMaxHeight().background(color))
    }
}

@Composable
private fun ResumePill(listening: Boolean, label: String) {
    val palette = OmnibusTheme.palette
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(palette.accent)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(if (listening) R.drawable.ic_play else R.drawable.ic_book),
            contentDescription = null,
            tint = palette.accentInk,
            modifier = Modifier.size(10.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(text = label, style = uiTextStyle(12, FontWeight.SemiBold, palette.accentInk), maxLines = 1, softWrap = false)
    }
}
