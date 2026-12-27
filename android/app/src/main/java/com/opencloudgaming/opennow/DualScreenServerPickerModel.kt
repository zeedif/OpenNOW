package com.opencloudgaming.opennow

import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import com.opencloudgaming.opennow.ui.theme.LocalReduceMotion
import com.opencloudgaming.opennow.ui.theme.OpenNowPalette
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * Everything the server picker decides, shared by the single-screen sheet and the dual-screen
 * pair (top poster plus bottom list) so both screens read one selection.
 */
internal class PrintedWastePickerModel(
    val regionGroups: List<Pair<String, List<PrintedWasteLocation>>>,
    val locations: List<PrintedWasteLocation>,
    val autoLocation: PrintedWasteLocation?,
    val selectedZoneId: String?,
    val selectedZone: PrintedWasteZoneOption?,
    val pendingHigherPingLaunch: PrintedWasteZoneOption?,
    val select: (String) -> Unit,
    val launch: () -> Unit,
    val dismissHigherPingWarning: () -> Unit,
)

@Composable
internal fun rememberPrintedWastePicker(
    state: OpenNowUiState,
    game: GameInfo,
    viewModel: OpenNowViewModel,
): PrintedWastePickerModel {
    val queue = state.printedWasteQueue
    var queueTimeMs by remember(queue) { mutableStateOf(queue?.nowEpochMs() ?: 0L) }
    LaunchedEffect(queue) {
        if (queue == null) return@LaunchedEffect
        while (true) {
            val now = queue.nowEpochMs()
            queueTimeMs = now
            // Wake at the next zone's expiry, so an open selector cannot keep a dead choice.
            val nextExpiry = queue.zones.values
                .filter { isPrintedWasteQueueFresh(it.LastUpdated, now) }
                .minOfOrNull { printedWasteQueueExpiryMs(it.LastUpdated) }
                ?: break
            delay((nextExpiry - now).coerceIn(1, 60_000))
        }
    }
    val zones = remember(queue, state.printedWasteMapping, state.printedWastePings, state.regions, queueTimeMs) {
        printedWasteZoneOptions(queue, state.printedWasteMapping, state.regions, state.printedWastePings, queueTimeMs)
    }
    val autoZone = remember(zones) { recommendedPrintedWasteZone(zones) }
    LaunchedEffect(game, state.printedWasteLoading, autoZone == null) {
        if (!state.printedWasteLoading && autoZone == null) viewModel.onPrintedWasteOptionsExpired(game)
    }
    val regionGroups = remember(zones, state.printedWasteMapping) {
        val available = zones.filter { it.routingUrl != null }
        val maxPing = available.mapNotNull { it.pingMs }.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val maxQueue = available.mapNotNull { it.zone?.QueuePosition }.maxOrNull()?.coerceAtLeast(1) ?: 1
        printedWasteRegionGroups(
            printedWasteLocations(zones, state.printedWasteMapping),
            maxPing = maxPing,
            maxQueue = maxQueue,
        )
    }
    val locations = remember(regionGroups) { regionGroups.flatMap { it.second } }
    // Match by name, not by id: the recommendation and the fold use slightly different tiebreaks,
    // so the recommended server can end up as an alternate inside its location rather than its
    // primary. Matching on id there would drop the "best route" card entirely.
    val autoLocation = remember(locations, autoZone, state.printedWasteMapping) {
        val autoTitle = autoZone?.let {
            printedWasteZoneTitle(it.zoneId, state.printedWasteMapping[it.zoneId])
        }
        locations.firstOrNull { it.title == autoTitle }
    }
    var selectedZoneId by remember(game.id, locations) {
        mutableStateOf<String?>((autoLocation ?: locations.firstOrNull())?.primary?.zoneId)
    }
    val selectedZone = locations.firstOrNull { it.primary.zoneId == selectedZoneId }?.primary
    val selectableZones = remember(locations) { locations.map { it.primary } }
    var pendingHigherPingLaunch by remember(game.id) {
        mutableStateOf<String?>(null)
    }
    return PrintedWastePickerModel(
        regionGroups = regionGroups,
        locations = locations,
        autoLocation = autoLocation,
        selectedZoneId = selectedZoneId,
        selectedZone = selectedZone,
        pendingHigherPingLaunch = zones.firstOrNull { it.zoneId == pendingHigherPingLaunch },
        select = { selectedZoneId = it },
        launch = {
            selectedZone?.let { zone ->
                if (
                    !state.settings.higherPingWarningDismissed &&
                    hasHigherPingThanClosestPrintedWasteZone(zone, selectableZones)
                ) {
                    pendingHigherPingLaunch = zone.zoneId
                } else {
                    launchPrintedWasteZone(viewModel, zone)
                }
            }
        },
        dismissHigherPingWarning = { pendingHigherPingLaunch = null },
    )
}

private fun launchPrintedWasteZone(viewModel: OpenNowViewModel, zone: PrintedWasteZoneOption) {
    val url = zone.routingUrl
    if (url != null) viewModel.launchWithPrintedWaste(url) else viewModel.refreshPrintedWasteQueues()
}

/** Confirms a launch on a server with more latency than the closest one. */
@Composable
internal fun PrintedWasteHigherPingDialog(
    zone: PrintedWasteZoneOption,
    state: OpenNowUiState,
    viewModel: OpenNowViewModel,
    onDismiss: () -> Unit,
) {
    var dismissHigherPingWarning by remember(zone.zoneId) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {
            dismissHigherPingWarning = false
            onDismiss()
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.queue_higher_ping_warning),
                    color = Color(0xffff8d8d),
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { dismissHigherPingWarning = !dismissHigherPingWarning }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(
                        checked = dismissHigherPingWarning,
                        onCheckedChange = { dismissHigherPingWarning = it },
                    )
                    Text(
                        stringResource(R.string.queue_higher_ping_dont_show_again),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (dismissHigherPingWarning) {
                        viewModel.updateSettings(
                            state.settings.copy(higherPingWarningDismissed = true),
                        )
                    }
                    dismissHigherPingWarning = false
                    onDismiss()
                    launchPrintedWasteZone(viewModel, zone)
                },
            ) {
                Text(stringResource(R.string.action_ok))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    dismissHigherPingWarning = false
                    onDismiss()
                },
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
