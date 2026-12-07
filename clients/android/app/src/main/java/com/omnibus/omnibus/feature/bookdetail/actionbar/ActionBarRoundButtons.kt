package com.omnibus.omnibus.feature.bookdetail.actionbar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.ui.theme.OmnibusTheme

/**
 * The round buttons beside the main button, in the order of [actions]: Read or Listen, then Immersive read. Each is 52 dp
 * and circular. A disabled Listen is dimmed and does nothing on a tap.
 */
@Composable
internal fun RowScope.RoundButtons(
    actions: List<RoundAction>,
    listenColors: ListenButtonColors,
    onRead: (RoundAction.Read) -> Unit,
    onListen: (RoundAction.Listen) -> Unit,
    onImmersiveRead: (RoundAction.ImmersiveRead) -> Unit,
) {
    actions.forEach { action ->
        when (action) {
            is RoundAction.Read -> ReadRoundButton(onClick = { onRead(action) })
            is RoundAction.Listen -> ListenRoundButton(action, listenColors, onListen)
            is RoundAction.ImmersiveRead -> ImmersiveReadRoundButton(onClick = { onImmersiveRead(action) })
        }
    }
}

/** The shared 52 dp circle: a wash, an optional 1 dp rim, and the content centred inside. */
@Composable
private fun RoundButton(
    description: String,
    enabled: Boolean,
    tag: String,
    wash: Color,
    rim: Color?,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        Modifier
            .size(52.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(CircleShape)
            .background(wash)
            .then(if (rim != null) Modifier.border(1.dp, rim, CircleShape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                if (!enabled) disabled()
            }
            .testTag(tag),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** Read: a faint ink wash and the open book, shown when the main button is listening. */
@Composable
private fun ReadRoundButton(onClick: () -> Unit) {
    val palette = OmnibusTheme.palette
    RoundButton(
        description = stringResource(R.string.book_detail_listen_read),
        enabled = true,
        tag = ActionBarTestTags.ROUND_READ,
        wash = palette.ink0.copy(alpha = 0.1f),
        rim = null,
        onClick = onClick,
    ) {
        Icon(OpenBookIcon, contentDescription = null, tint = palette.ink0, modifier = Modifier.size(21.dp))
    }
}

/** Immersive read, shown as Read along: a faint ink wash and the book with a headphones badge. It is never dimmed. */
@Composable
private fun ImmersiveReadRoundButton(onClick: () -> Unit) {
    val palette = OmnibusTheme.palette
    RoundButton(
        description = stringResource(R.string.book_detail_listen_immersive_read),
        enabled = true,
        tag = ActionBarTestTags.ROUND_IMMERSIVE,
        wash = palette.ink0.copy(alpha = 0.1f),
        rim = null,
        onClick = onClick,
    ) {
        Icon(ReadAlongIcon, contentDescription = null, tint = palette.ink0, modifier = Modifier.size(28.dp))
    }
}

/** Listen: the book's accent wash with its rim, and the headphones. */
@Composable
private fun ListenRoundButton(
    action: RoundAction.Listen,
    colors: ListenButtonColors,
    onListen: (RoundAction.Listen) -> Unit,
) {
    RoundButton(
        description = stringResource(
            if (action.enabled) R.string.book_detail_listen_listen else R.string.book_detail_listen_listen_offline,
        ),
        enabled = action.enabled,
        tag = ActionBarTestTags.ROUND_LISTEN,
        wash = colors.wash,
        rim = colors.rim,
        onClick = { onListen(action) },
    ) {
        Icon(
            painterResource(R.drawable.ic_category_audiobooks),
            contentDescription = null,
            tint = OmnibusTheme.palette.ink0,
            modifier = Modifier.size(21.dp),
        )
    }
}
