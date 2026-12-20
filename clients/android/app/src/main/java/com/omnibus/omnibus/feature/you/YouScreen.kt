package com.omnibus.omnibus.feature.you

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.libraries.card.AccountCard
import com.omnibus.omnibus.feature.libraries.switcher.LibrarySwitcherSheet
import com.omnibus.omnibus.feature.requests.RequestWording
import com.omnibus.omnibus.feature.requests.needsYouPill
import com.omnibus.omnibus.feature.requests.rememberRequestWording
import com.omnibus.omnibus.ui.components.Masthead
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** Test tags for the You root. */
internal object YouScreenTestTags {
    const val REQUESTS_ROW = "you-requests-row"
    const val REQUESTS_PILL = "you-requests-pill"
    const val LIBRARIES_ROW = "you-libraries-row"
    const val START_ON_LIBRARY = "you-start-on-library"

    /** The row of [section]. Requests keeps the tag it had before the section list. */
    fun row(section: YouSection): String = if (section == YouSection.Requests) REQUESTS_ROW else "you-section-${section.name.lowercase()}"
}

/**
 * The You tab's root: the masthead, the "Browse the entire library" list of sections in one plate (Requests last, with
 * its "N needs you" pill, only when the server has book requests on for the reader), the account card for the active
 * library, the Libraries row, and the Testing setting. Tapping the card opens the library switcher.
 *
 * Stateful wrapper that feeds [YouScreenContent] from [YouViewModel] and hosts the switcher sheet.
 *
 * @param onOpenSection Called with the section whose row is tapped.
 * @param onOpenManageLibraries Called when the Libraries row is tapped, or "Manage libraries" in the switcher.
 * @param onAddLibrary Called when "Add library" in the switcher is tapped (#371). The sheet closes first.
 */
@Composable
fun YouScreen(
    onOpenSection: (YouSection) -> Unit,
    modifier: Modifier = Modifier,
    onOpenManageLibraries: () -> Unit = {},
    onSwitchTo: (libraryId: String) -> Unit = {},
    onAddLibrary: () -> Unit = {},
    viewModel: YouViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()

    // Runs each time the You root enters composition, so the count is read again on return from Requests too.
    LaunchedEffect(Unit) { viewModel.shown() }

    // Saveable, so the sheet is still open after a rotation.
    var showsSwitcher by rememberSaveable { mutableStateOf(false) }

    YouScreenContent(
        uiState = uiState,
        wording = rememberRequestWording(),
        onOpenSection = onOpenSection,
        modifier = modifier,
        onOpenSwitcher = { showsSwitcher = true },
        onOpenManageLibraries = onOpenManageLibraries,
        onStartOnLibraryChange = viewModel::setStartOnLibrary,
    )

    if (showsSwitcher) {
        LibrarySwitcherSheet(
            onDismiss = { showsSwitcher = false },
            onManageLibraries = onOpenManageLibraries,
            onAddLibrary = onAddLibrary,
            // Cleared before the switch, so a shell that leaves composition for the switching screen can't reopen it.
            onSwitchTo = { libraryId ->
                showsSwitcher = false
                onSwitchTo(libraryId)
            },
        )
    }
}

/**
 * The You root's layout, without the ViewModel. Internal so screenshot tests can render each state. The Requests row
 * waits for the session, so while it's unknown the list omits it.
 *
 * @param onOpenSection Called with the section whose row is tapped.
 * @param onOpenSwitcher Called when the account card is tapped.
 * @param onOpenManageLibraries Called when the Libraries row is tapped.
 * @param onStartOnLibraryChange Called with the new value when the Start on Library switch is flipped.
 */
@Composable
internal fun YouScreenContent(
    uiState: YouUIState,
    wording: RequestWording,
    onOpenSection: (YouSection) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSwitcher: () -> Unit = {},
    onOpenManageLibraries: () -> Unit = {},
    onStartOnLibraryChange: (Boolean) -> Unit = {},
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Masthead(title = stringResource(R.string.shell_tab_you))
        Column(
            Modifier.padding(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            // The list of sections comes first, directly under the title, as the design draws it.
            Text(
                text = stringResource(R.string.you_browse_heading),
                style = displayTextStyle(23, OmnibusTheme.palette.ink0, FontWeight.SemiBold),
                modifier = Modifier.padding(top = Spacing.sm).semantics { heading() },
            )
            Plate {
                uiState.sections.forEachIndexed { index, section ->
                    if (index > 0) PlateDivider()
                    YouRow(
                        label = stringResource(section.label()),
                        icon = section.icon(),
                        testTag = YouScreenTestTags.row(section),
                        onClick = { onOpenSection(section) },
                        pill = if (section == YouSection.Requests) needsYouPill(uiState.needsYou, wording) else null,
                    )
                }
            }
            uiState.library?.let { AccountCard(it, onClick = onOpenSwitcher) }
            LibrariesRow(
                label = stringResource(R.string.libraries_manage_you_row),
                testTag = YouScreenTestTags.LIBRARIES_ROW,
                onClick = onOpenManageLibraries,
            )
            SectionHeading(stringResource(R.string.you_testing_heading))
            StartOnLibraryRow(uiState.startOnLibrary, onStartOnLibraryChange)
        }
    }
}

/** The icon on a section's row. */
@DrawableRes
private fun YouSection.icon(): Int = when (this) {
    YouSection.Library -> R.drawable.ic_tab_library
    YouSection.Shelves -> R.drawable.ic_widget_shelf
    YouSection.Series -> R.drawable.ic_series_stack
    YouSection.Stats -> R.drawable.ic_widget_bars
    YouSection.Clubs -> R.drawable.ic_widget_people
    YouSection.Wishlist -> R.drawable.ic_widget_heart
    YouSection.Requests -> R.drawable.ic_widget_download
}

/** One raised plate that holds a run of rows, with a hairline around it. */
@Composable
private fun Plate(content: @Composable ColumnScope.() -> Unit) {
    val palette = OmnibusTheme.palette
    val shape = RoundedCornerShape(Radius.lg)
    Column(Modifier.fillMaxWidth().clip(shape).background(palette.bg1).border(0.5.dp, palette.line2, shape), content = content)
}

@Composable
private fun PlateDivider() {
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(OmnibusTheme.palette.line2))
}

@StringRes
private fun YouSection.label(): Int = when (this) {
    YouSection.Library -> R.string.you_section_library
    YouSection.Shelves -> R.string.you_section_shelves
    YouSection.Series -> R.string.you_section_series
    YouSection.Stats -> R.string.you_section_stats
    YouSection.Clubs -> R.string.you_section_clubs
    YouSection.Wishlist -> R.string.you_section_wishlist
    YouSection.Requests -> R.string.you_requests_row
}

@Composable
private fun SectionHeading(text: String) {
    Text(
        text = text,
        style = uiTextStyle(13, FontWeight.SemiBold, OmnibusTheme.palette.ink2),
        modifier = Modifier.padding(top = Spacing.sm).semantics { heading() },
    )
}

/** The temporary setting that brings the old tabs back. It is stored on this device only. */
@Composable
private fun StartOnLibraryRow(on: Boolean, onChange: (Boolean) -> Unit) {
    val palette = OmnibusTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .testTag(YouScreenTestTags.START_ON_LIBRARY),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.you_start_on_library),
            style = uiTextStyle(16, FontWeight.Medium, palette.ink0),
            modifier = Modifier.weight(1f),
        )
        Switch(checked = on, onCheckedChange = null)
    }
}

/** The Libraries row, as it was before the section list got its plate: a plain row with its label and a trailing arrow. */
@Composable
private fun LibrariesRow(label: String, testTag: String, onClick: () -> Unit) {
    val palette = OmnibusTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .testTag(testTag),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = uiTextStyle(16, FontWeight.Medium, palette.ink0),
            modifier = Modifier.weight(1f),
        )
        Icon(
            painter = painterResource(R.drawable.ic_arrow_back),
            contentDescription = null,
            tint = palette.ink3,
            modifier = Modifier.size(16.dp).rotate(180f),
        )
    }
}

/** A row on the You root's section list: its accent icon, its label, an optional pill, and a trailing chevron. */
@Composable
private fun YouRow(label: String, @DrawableRes icon: Int, testTag: String, onClick: () -> Unit, pill: String? = null) {
    val palette = OmnibusTheme.palette
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 57.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = Spacing.lg)
            .testTag(testTag),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
        Text(
            text = label,
            style = uiTextStyle(15, FontWeight.SemiBold, palette.ink0),
            modifier = Modifier.weight(1f),
        )
        if (pill != null) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(palette.accent.copy(alpha = PILL_ALPHA))
                    .padding(horizontal = 10.dp, vertical = 3.dp)
                    .testTag(YouScreenTestTags.REQUESTS_PILL),
            ) {
                Text(pill, style = uiTextStyle(12.5.sp, FontWeight.Medium, palette.accent))
            }
        }
        Icon(painterResource(R.drawable.ic_reader_chevron_right), contentDescription = null, tint = palette.ink3, modifier = Modifier.size(18.dp))
    }
}

private const val PILL_ALPHA = 0.16f
