package com.yuroyami.pingy.ui.cockpit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.yuroyami.pingy.PanelLayout
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.state.Panel
import com.yuroyami.pingy.ui.theme.Motion
import com.yuroyami.pingy.ui.theme.PingyTheme
import kotlinx.coroutines.launch

/** A panel is never narrower than this in the grid. */
private val GridCellWidth = 320.dp

/** True when the window has room for two columns of the grid. */
@Composable
internal fun gridFits(): Boolean {
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues()
    val direction = LocalLayoutDirection.current
    val width = LocalWindowInfo.current.containerDpSize.width -
        sides.calculateLeftPadding(direction) - sides.calculateRightPadding(direction)
    return width >= GridCellWidth * 2
}

/** Every panel in the [layout] that the user chose. It scrolls to the panel of [added] and then calls [onShown]. */
@Composable
internal fun PanelArea(
    panels: List<Panel>,
    layout: PanelLayout,
    added: String?,
    onShown: () -> Unit,
    panel: @Composable (Panel) -> Unit,
) {
    val motion = PingyTheme.motion
    val index = if (added == null) -1 else panels.indexOfFirst { it.settings.host == added }
    when (layout) {
        PanelLayout.COLUMN -> {
            val list = rememberLazyListState()
            ShowAdded(index, onShown) { if (motion.reduced) list.scrollToItem(it) else list.animateScrollToItem(it) }
            LazyColumn(Modifier.fillMaxSize(), list) {
                items(panels, key = { it.settings.host }) { panel(it) }
            }
        }
        PanelLayout.GRID -> {
            val grid = rememberLazyGridState()
            ShowAdded(index, onShown) { if (motion.reduced) grid.scrollToItem(it) else grid.animateScrollToItem(it) }
            LazyVerticalGrid(GridCells.Adaptive(GridCellWidth), Modifier.fillMaxSize(), grid) {
                items(panels, key = { it.settings.host }) { panel(it) }
            }
        }
        PanelLayout.PAGER -> {
            val pages = rememberPagerState { panels.size }
            ShowAdded(index, onShown) { pages.turnTo(it, motion) }
            PanelPager(panels, pages, panel)
        }
    }
}

@Composable
private fun ShowAdded(index: Int, onShown: () -> Unit, scrollTo: suspend (Int) -> Unit) = LaunchedEffect(index) {
    if (index < 0) return@LaunchedEffect
    scrollTo(index)
    onShown()
}

@Composable
private fun PanelPager(
    panels: List<Panel>,
    pages: PagerState,
    panel: @Composable (Panel) -> Unit,
) = Column(Modifier.fillMaxSize()) {
    HorizontalPager(
        state = pages,
        modifier = Modifier.fillMaxWidth().weight(1f),
        key = { panels[it].settings.host },
    ) { page ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { panel(panels[page]) }
    }
    if (panels.size > 1) PageButtons(pages)
}

/** Buttons, because a sideways drag on a panel holds its graph and does not turn the page. */
@Composable
private fun PageButtons(pages: PagerState) {
    val s = strings
    val motion = PingyTheme.motion
    val scope = rememberCoroutineScope()
    val current = pages.currentPage
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PageButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, s.previousPanel, enabled = current > 0) {
            scope.launch { pages.turnTo(current - 1, motion) }
        }
        Text(
            text = s.pagePosition(current + 1, pages.pageCount),
            color = PingyTheme.colors.brand,
            style = PingyTheme.type.body,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        PageButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, s.nextPanel, enabled = current < pages.pageCount - 1) {
            scope.launch { pages.turnTo(current + 1, motion) }
        }
    }
}

@Composable
private fun PageButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = PingyTheme.colors
    IconButton(onClick, enabled = enabled) {
        Icon(icon, contentDescription = label, tint = if (enabled) colors.brand else colors.stripBorder)
    }
}

/** Shows [page], or the nearest page there is. */
private suspend fun PagerState.turnTo(page: Int, motion: Motion) {
    val target = page.coerceIn(0, pageCount - 1)
    if (motion.reduced) scrollToPage(target) else animateScrollToPage(target)
}
