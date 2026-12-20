package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.cover.CoverSize
import com.omnibus.omnibus.data.clubs.Club
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.data.requests.RequestViewer
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState
import com.omnibus.omnibus.feature.home.map
import com.omnibus.omnibus.feature.library.ui.PageDots
import com.omnibus.omnibus.feature.library.ui.continueCardColors
import com.omnibus.omnibus.feature.library.ui.coverIdentity
import com.omnibus.omnibus.feature.library.ui.isLightGround
import com.omnibus.omnibus.ui.components.BookCover
import com.omnibus.omnibus.ui.components.ReaderAvatar
import com.omnibus.omnibus.ui.components.coverShadow
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** One member's bar on a club card. A null [percent] has no position to draw. */
internal data class ClubBar(val userId: Long, val isViewer: Boolean, val percent: Int?)

/**
 * What a club's card shows at a size. The member count comes with 2×1, the bars with 2×2, and the reader's own bar leads.
 *
 * @property viewerPercent The reader's own place in the book, null when they have none.
 */
internal data class ClubCard(
    val name: String,
    val memberCount: Long?,
    val book: Book?,
    val viewerPercent: Int?,
    val bars: List<ClubBar>,
)

internal fun clubCard(club: Club, viewerId: Long, size: WidgetSize): ClubCard = ClubCard(
    name = club.name,
    memberCount = club.memberCount.takeIf { size != WidgetSize.OneByOne },
    book = club.currentBook,
    viewerPercent = club.progress.firstOrNull { it.userId == viewerId }?.percent,
    bars = if (size.rows > 1) {
        club.progress.map { ClubBar(it.userId, it.userId == viewerId, it.percent) }.sortedByDescending { it.isViewer }
    } else {
        emptyList()
    },
)

/** The most member bars a 2×2 or 3×2 card draws. */
private const val MAX_BARS = 4

/**
 * Clubs: one of the reader's clubs at a time, swiped between in the order of the clubs list. It shows the club's name,
 * its current book, from 2×1 its member count and from 2×2 a bar for each member. It never shows a notes count.
 */
@Composable
internal fun ClubsWidget(
    item: HomeItem,
    state: WidgetState<WidgetData>,
    viewer: RequestViewer,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
) {
    WidgetFrame(
        kind = WidgetKind.Clubs,
        size = item.size,
        state = state.map { it as WidgetData.Clubs },
        onRetry = { intents.onRetry(item) },
        modifier = modifier,
        nudge = WidgetNudge(R.string.home_clubs_empty, intents.onOpenClubs),
        isEmpty = { it.clubs.isEmpty() },
    ) { data -> ClubsPager(item.size, data.clubs, viewer.id, intents) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClubsPager(size: WidgetSize, clubs: List<Club>, viewerId: Long, intents: HomeIntents) {
    val pager = rememberPagerState { clubs.size }
    val currentIntents by rememberUpdatedState(intents)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { currentIntents.onPageShown(WidgetKind.Clubs, it) }
    }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
            ClubTile(clubCard(clubs[page], viewerId, size), size, clubs.size > 1, intents)
        }
        if (clubs.size > 1) {
            PageDots(clubs.size, pager.settledPage, Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
        }
    }
}

@Composable
private fun ClubTile(card: ClubCard, size: WidgetSize, hasDots: Boolean, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val identity = remember(card.book) { card.book?.coverIdentity() }
    val bar = remember(identity?.tone, palette.bg0) {
        identity?.let { continueCardColors(it.tone, isLightGround(palette.bg0)).rule } ?: palette.accent
    }
    val bottom = if (hasDots) 18.dp else Spacing.md
    if (size == WidgetSize.OneByOne) {
        Column(
            Modifier
                .fillMaxSize()
                .clickable(role = Role.Button, onClick = intents.onOpenClubs)
                .padding(start = 10.dp, top = 10.dp, end = 10.dp, bottom = bottom),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(card.name, style = uiTextStyle(13, FontWeight.Medium, palette.ink0), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = card.viewerPercent?.let { "$it%" }.orEmpty(),
                    style = uiTextStyle(20, FontWeight.SemiBold, palette.ink0),
                )
                MemberBar(card.viewerPercent, bar)
            }
        }
        return
    }
    Column(
        Modifier.fillMaxSize().padding(start = Spacing.md, top = Spacing.md, end = Spacing.md, bottom = bottom),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        WidgetHeader(
            kind = WidgetKind.Clubs,
            onClick = intents.onOpenClubs,
            trailing = card.memberCount?.let { pluralStringResource(R.plurals.home_clubs_members, it.toInt(), it.toInt()) },
        )
        Row(Modifier.fillMaxWidth().height(if (size.rows > 1) 64.dp else 44.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (identity != null) {
                BookCover(
                    identity,
                    Modifier
                        .fillMaxHeight()
                        .coverShadow(3.dp)
                        .clickable { card.book?.let { intents.onOpenBook(it.uuid) } }
                        .semantics {
                            contentDescription = card.book?.displayTitle.orEmpty()
                            role = Role.Button
                        },
                    size = CoverSize.Sm,
                )
            }
            Text(
                text = card.name,
                style = uiTextStyle(if (size.rows > 1) 16 else 14, FontWeight.SemiBold, palette.ink0),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (size.rows > 1) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                card.bars.take(MAX_BARS).forEach { MemberRow(it, bar) }
            }
        }
    }
}

@Composable
private fun MemberRow(member: ClubBar, color: Color) {
    val palette = OmnibusTheme.palette
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterStart) {
            if (member.isViewer) {
                Text(stringResource(R.string.home_clubs_you), style = uiTextStyle(11, FontWeight.SemiBold, palette.ink0), maxLines = 1)
            } else {
                // The clubs list carries no names, so an avatar has only the reader's picture to show.
                ReaderAvatar(userId = member.userId, name = "", hasAvatar = true, size = 18.dp)
            }
        }
        Box(Modifier.weight(1f)) { MemberBar(member.percent, if (member.isViewer) color else color.copy(alpha = 0.5f)) }
        Text(
            text = member.percent?.let { "$it%" }.orEmpty(),
            style = uiTextStyle(11.sp, FontWeight.Normal, palette.ink2),
            modifier = Modifier.width(30.dp),
            maxLines = 1,
        )
    }
}

/** A thin bar filled to [percent] of its width, empty when there is none. */
@Composable
private fun MemberBar(percent: Int?, color: Color) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(OmnibusTheme.palette.line)) {
        Box(Modifier.width(maxWidth * ((percent ?: 0).coerceIn(0, 100) / 100f)).fillMaxHeight().background(color))
    }
}
