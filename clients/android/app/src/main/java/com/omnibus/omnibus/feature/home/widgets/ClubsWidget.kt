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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** One member's bar on a club card. A null [percent] has no position to draw. */
internal data class ClubBar(val userId: Long, val isViewer: Boolean, val percent: Int?)

/**
 * What a club's card shows at a size. The member count and the member pictures come with 2×1, the bars with 2×2, and the reader's own bar leads.
 *
 * @property viewerPercent The reader's own place in the book, null when they have none.
 */
internal data class ClubCard(
    val name: String,
    val memberCount: Long?,
    val book: Book?,
    val viewerPercent: Int?,
    val bars: List<ClubBar>,
    val members: List<Long> = emptyList(),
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
    members = club.progress.map { it.userId }.sortedByDescending { it == viewerId }.takeIf { size != WidgetSize.OneByOne }.orEmpty(),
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

/** The cover beside a club's name, by size: 34×51 at 2×1, 44×66 at 3×1, and from 2×2 whatever the member rows leave. */
private fun coverWidth(size: WidgetSize): Dp = when (size) {
    WidgetSize.TwoByOne -> 34.dp
    WidgetSize.ThreeByOne -> 44.dp
    else -> 56.dp
}

/** A card whose content is shorter than this has no room for a row of member pictures. */
private val AvatarRoomHeight = 80.dp

@Composable
private fun ClubTile(card: ClubCard, size: WidgetSize, hasDots: Boolean, intents: HomeIntents) {
    val palette = OmnibusTheme.palette
    val identity = remember(card.book) { card.book?.coverIdentity() }
    val bar = remember(identity?.tone, palette.bg0) {
        identity?.let { continueCardColors(it.tone, isLightGround(palette.bg0)).rule } ?: palette.accent
    }
    val inset = LocalWidgetPadding.current
    val padding = Modifier.padding(start = inset, top = inset, end = inset, bottom = if (hasDots) DotsRoom else inset)
    val subtitle = clubSubtitle(card, size)
    when (size) {
        WidgetSize.OneByOne -> Column(
            Modifier.fillMaxSize().clickable(role = Role.Button, onClick = intents.onOpenClubs).then(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            WidgetHeader(WidgetKind.Clubs, onClick = null)
            Text(card.name, style = displayTextStyle(19, palette.ink0, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Bottom) {
                card.viewerPercent?.let {
                    Text(stringResource(R.string.home_clubs_you_percent, it), style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(Spacing.xs))
                MemberBar(card.viewerPercent, bar)
            }
        }

        WidgetSize.TwoByOne, WidgetSize.ThreeByOne -> BoxWithConstraints(Modifier.fillMaxSize().then(padding)) {
            val coverWidth = coverWidth(size)
            val avatars = maxHeight >= AvatarRoomHeight
            Column(Modifier.fillMaxSize().padding(end = coverWidth + 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                WidgetHeader(WidgetKind.Clubs, onClick = intents.onOpenClubs)
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = card.name,
                    style = displayTextStyle(if (size == WidgetSize.ThreeByOne) 20 else 18, palette.ink0, FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(subtitle, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                if (avatars) AvatarRow(card.members)
            }
            ClubCover(card.book, coverWidth, Modifier.align(Alignment.TopEnd), intents)
        }

        else -> BoxWithConstraints(Modifier.fillMaxSize().then(padding)) {
            // Every member keeps a row, so the cover is what shrinks when the card is short.
            val rows = card.bars.take(MAX_BARS).size
            val rowsHeight = MemberRowHeight * rows + Spacing.sm * (rows - 1).coerceAtLeast(0)
            val top = maxHeight - HeaderHeight - Spacing.sm * 2 - rowsHeight
            val cover = top * 2 / 3
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                WidgetHeader(WidgetKind.Clubs, onClick = intents.onOpenClubs)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    ClubCover(card.book, minOf(coverWidth(size), cover).coerceAtLeast(MinCoverWidth), Modifier, intents)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        // Two lines of name only where the cover leaves the room.
                        Text(card.name, style = displayTextStyle(22, palette.ink0, FontWeight.SemiBold), maxLines = if (top >= TwoLineNameHeight) 2 else 1, overflow = TextOverflow.Ellipsis)
                        Text(subtitle, style = uiTextStyle(12, FontWeight.Normal, palette.ink2), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    card.bars.take(MAX_BARS).forEach { MemberRow(it, bar) }
                }
            }
        }
    }
}

private val HeaderHeight = 18.dp
private val MemberRowHeight = 18.dp
private val MinCoverWidth = 30.dp

/** The height a 2×2's cover row needs for a name on two lines and the line under it. */
private val TwoLineNameHeight = 72.dp

/** The room a card keeps under its content for the page dots. */
private val DotsRoom = 18.dp

/** The line under a club's name: its member count, and from 3×1 the book it is reading before it. */
@Composable
private fun clubSubtitle(card: ClubCard, size: WidgetSize): String {
    val members = card.memberCount?.let { pluralStringResource(R.plurals.home_clubs_members, it.toInt(), it.toInt()) }
    val book = card.book?.displayTitle.takeIf { size != WidgetSize.TwoByOne }
    return listOfNotNull(book, members).joinToString(" · ")
}

@Composable
private fun ClubCover(book: Book?, width: Dp, modifier: Modifier, intents: HomeIntents) {
    book ?: return
    BookCover(
        book.coverIdentity(),
        modifier
            .width(width)
            .coverShadow(3.dp)
            .clickable(role = Role.Button) { intents.onOpenBook(book.uuid) }
            .semantics { contentDescription = book.displayTitle },
        size = CoverSize.Sm,
    )
}

/** Up to four member pictures, each 20dp and overlapping the one before by 7dp, ringed in the card's colour. */
@Composable
private fun AvatarRow(members: List<Long>) {
    val palette = OmnibusTheme.palette
    Row(horizontalArrangement = Arrangement.spacedBy((-7).dp), modifier = Modifier.clearAndSetSemantics {}) {
        members.take(MAX_AVATARS).forEach { userId ->
            // The clubs list carries no names, so a picture is all an avatar has.
            Box(Modifier.size(24.dp).background(palette.bg2, CircleShape), contentAlignment = Alignment.Center) {
                ReaderAvatar(userId = userId, name = "", hasAvatar = true, size = 20.dp)
            }
        }
    }
}

private const val MAX_AVATARS = 4

@Composable
private fun MemberRow(member: ClubBar, color: Color) {
    val palette = OmnibusTheme.palette
    Row(Modifier.height(MemberRowHeight), horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        ReaderAvatar(userId = member.userId, name = "", hasAvatar = true, size = 18.dp)
        Box(Modifier.width(24.dp)) {
            // The clubs list carries no names, so only the reader's own row can say whose it is.
            if (member.isViewer) Text(stringResource(R.string.home_clubs_you), style = uiTextStyle(12, FontWeight.SemiBold, palette.ink0), maxLines = 1)
        }
        Box(Modifier.weight(1f)) { MemberBar(member.percent, color.copy(alpha = if (member.isViewer) 1f else 0.45f)) }
        Text(
            text = member.percent?.let { "$it%" }.orEmpty(),
            style = monoTextStyle(10.sp, palette.ink2),
            modifier = Modifier.width(30.dp),
            maxLines = 1,
        )
    }
}

/** A 4dp bar filled to [percent] of its width, empty when there is none. */
@Composable
private fun MemberBar(percent: Int?, color: Color) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(OmnibusTheme.palette.bg3)) {
        Box(Modifier.width(maxWidth * ((percent ?: 0).coerceIn(0, 100) / 100f)).fillMaxHeight().background(color))
    }
}
