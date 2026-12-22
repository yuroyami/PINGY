package com.yuroyami.pingy.ui.main

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.yuroyami.pingy.CockpitState
import com.yuroyami.pingy.GraphStyle
import com.yuroyami.pingy.PanelLayout
import com.yuroyami.pingy.PingyViewmodel
import com.yuroyami.pingy.i18n.strings
import com.yuroyami.pingy.logic.Constants
import com.yuroyami.pingy.logic.TargetParse
import com.yuroyami.pingy.logic.parseTarget
import com.yuroyami.pingy.ui.Screen
import com.yuroyami.pingy.ui.adam.LocalViewmodel
import com.yuroyami.pingy.ui.main.components.PingGraphView
import com.yuroyami.pingy.ui.theme.Motion
import com.yuroyami.pingy.ui.theme.PingyDimens
import com.yuroyami.pingy.ui.theme.PingyTheme
import kotlinx.coroutines.delay

/** The neon PINGY wordmark: black outline pass under a gradient+glow pass.
 * Shared between the cockpit header and the about screen. */
@Composable
internal fun NeonWordmark(fontSize: TextUnit, modifier: Modifier = Modifier) {
    val colors = PingyTheme.colors
    val fontFamily = PingyTheme.type.family
    Box(modifier) {
        Text(
            text = "PINGY",
            letterSpacing = 1.sp,
            style = TextStyle(
                color = Color.Black,
                drawStyle = Stroke(miter = 0f, width = 5f, join = StrokeJoin.Round),
                fontFamily = fontFamily,
                fontSize = fontSize,
            )
        )
        Text(
            text = "PINGY",
            letterSpacing = 1.sp,
            style = TextStyle(
                brush = Brush.linearGradient(
                    colors = listOf(colors.brandGlint, colors.brand, colors.brandGlint)
                ),
                shadow = Shadow(color = colors.brand, offset = Offset(1f, 1f), blurRadius = 12f),
                fontFamily = fontFamily,
                fontSize = fontSize,
            )
        )
    }
}

/**
 * The cockpit. One dark space shared by chrome and panels: a compact neon
 * wordmark row (tap it for the about screen), a command strip whose preset
 * list morphs open OVER the panels (never pushing them), a preallocated
 * one-line notice slot, and
 * the panels in the user's chosen arrangement. Ambient auras and a vignette
 * are drawn behind everything, with no images anywhere.
 */
@Composable
fun MainScreenUI() {
    val viewmodel = LocalViewmodel.current
    val s = strings
    val colors = PingyTheme.colors
    val motion = PingyTheme.motion

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.cockpit)
            .drawBehind {
                // One whisper of brand green behind the header and a soft
                // vignette; the chrome stays neutral so data owns the color.
                drawRect(
                    brush = Brush.radialGradient(
                        0f to colors.brand.copy(alpha = 0.04f),
                        1f to Color.Transparent,
                        center = Offset(size.width * 0.16f, size.height * 0.10f),
                        radius = size.width * 0.55f,
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        0f to Color.Transparent,
                        1f to colors.shade,
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = size.height * 0.75f,
                    )
                )
            }
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            // The background above is deliberately edge to edge; only content
            // is inset. safeDrawing covers status bar, navigation bar, cutout
            // and IME in one, on every platform.
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = { CockpitHeader() },
        ) { pv ->
            val layout by viewmodel.panelLayout.collectAsState()
            val cockpit by viewmodel.cockpitState.collectAsState()

            // Consume the whole PaddingValues. Only the top was applied before,
            // so the last panel sat under the home indicator.
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(pv)
            ) {
            // A failed read used to be visible only on the empty screen, so
            // adding a panel hid it and every later save went nowhere in
            // silence. The bar stays until the store is readable again.
            if (cockpit is CockpitState.LoadFailed) StoreRecoveryBar()

            val contentModifier = Modifier.fillMaxSize()

            if (viewmodel.panels.isEmpty()) {
                Box(contentModifier) {
                    when (cockpit) {
                        is CockpitState.Loading -> CockpitLoading()
                        is CockpitState.FirstRun -> CockpitFirstRun()
                        is CockpitState.LoadFailed -> CockpitLoadFailed()
                        is CockpitState.Ready -> CockpitEmpty()
                    }
                }
                return@Column
            }

            when (layout) {
                PanelLayout.COLUMN -> LazyColumn(modifier = contentModifier) {
                    items(viewmodel.panels, key = { it.ip }) { panel ->
                        panel.PingGraphView()
                    }
                }

                // Adaptive rather than a hard two columns: two cells cramp a
                // narrow phone and waste a tablet or a wide desktop window.
                PanelLayout.GRID -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 320.dp),
                    modifier = contentModifier,
                ) {
                    items(viewmodel.panels.size, key = { viewmodel.panels[it].ip }) { index ->
                        viewmodel.panels[index].PingGraphView()
                    }
                }

                PanelLayout.PAGER -> Column(modifier = contentModifier) {
                    val pagerState = rememberPagerState { viewmodel.panels.size }
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        key = { viewmodel.panels[it].ip },
                    ) { page ->
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                        ) {
                            viewmodel.panels[page].PingGraphView()
                        }
                    }
                    if (viewmodel.panels.size > 1) {
                        val scope = rememberCoroutineScope()
                        val total = viewmodel.panels.size
                        val current = pagerState.currentPage
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .semantics {
                                    stateDescription = s.pagePosition(current + 1, total)
                                },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Explicit controls, because a horizontal swipe on
                            // a panel is already the graph's scrub gesture.
                            // Swipe-only paging would put the two in direct
                            // competition and leave neither reliable.
                            IconButton(
                                onClick = {
                                    scope.launch { pagerState.turnTo(current - 1, motion) }
                                },
                                enabled = current > 0,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = s.previousPanel,
                                    tint = if (current > 0) colors.brand else colors.stripBorder,
                                )
                            }
                            // A dot per panel needed 24 by 14dp plus two 48dp
                            // buttons at the supported cap, which is wider than
                            // the phones the app supports. A counter is bounded.
                            Text(
                                text = s.pagePosition(current + 1, total),
                                color = colors.brand,
                                style = PingyTheme.type.body,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                            IconButton(
                                onClick = {
                                    scope.launch { pagerState.turnTo(current + 1, motion) }
                                },
                                enabled = current < total - 1,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = s.nextPanel,
                                    tint = if (current < total - 1) colors.brand else colors.stripBorder,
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

/** Shows [page], or the nearest page there is. */
private suspend fun PagerState.turnTo(page: Int, motion: Motion) {
    val target = page.coerceIn(0, pageCount - 1)
    if (motion.reduced) scrollToPage(target) else animateScrollToPage(target)
}

/**
 * Shown while the saved cockpit could not be read.
 *
 * Saving is blocked in that state so the unreadable file is never overwritten,
 * which is right, but there was no way out of it: the user could build a whole
 * cockpit that was silently never saved.
 */
@Composable
private fun StoreRecoveryBar() {
    val viewmodel = LocalViewmodel.current
    val colors = PingyTheme.colors
    val type = PingyTheme.type
    val s = strings
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.faultFill)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = s.storeUnreadable,
            color = colors.faultText,
            style = type.label,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(
            text = s.storeRetry,
            color = colors.brand,
            style = type.small,
            modifier = Modifier
                .clickable(role = Role.Button) { viewmodel.retryLoad() }
                .padding(horizontal = 10.dp, vertical = 12.dp),
        )
        Text(
            text = s.storeStartFresh,
            color = colors.brand,
            style = type.small,
            modifier = Modifier
                .clickable(role = Role.Button) { viewmodel.resetStore() }
                .padding(horizontal = 10.dp, vertical = 12.dp),
        )
    }
}

/** How long a plain status line stays up. */
private const val NOTICE_MS = 6_000L

/**
 * How long a reversible one stays up.
 *
 * Longer than the plain case because acting on it is the point, and a person
 * has to read it, find the action and reach it before it goes.
 */
private const val ACTIONABLE_NOTICE_MS = 15_000L

@Composable
private fun CockpitHeader() {
    val viewmodel = LocalViewmodel.current
    val s = strings
    val colors = PingyTheme.colors
    val type = PingyTheme.type
    val motion = PingyTheme.motion

    // Edits made before the store has been read race the restore, which then
    // overwrites them or drops the entry as a duplicate without saying so.
    val cockpit by viewmodel.cockpitState.collectAsState()
    val ready = cockpit !is CockpitState.Loading

    Column(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
            )
            .padding(horizontal = PingyDimens.screenEdge)
    ) {
        // Wordmark row: neon PINGY (tap for about) left, layout + style right.
        Row(verticalAlignment = Alignment.CenterVertically) {
            NeonWordmark(
                fontSize = 26.sp,
                // The wordmark is the only route to About and Legal. Unlabelled
                // it announced as the brand text twice and read as decoration.
                modifier = Modifier
                    .clickable(role = Role.Button, onClickLabel = s.openAbout) {
                        viewmodel.backstack.add(Screen.About)
                    }
                    .semantics(mergeDescendants = true) { contentDescription = s.openAbout },
            )
            Spacer(Modifier.weight(1f))

            val layout by viewmodel.panelLayout.collectAsState()
            IconButton(enabled = ready, onClick = {
                val entries = PanelLayout.entries
                val next = entries[(layout.ordinal + 1) % entries.size]
                viewmodel.panelLayout.value = next
                viewmodel.notify(
                    when (next) {
                        PanelLayout.COLUMN -> s.layoutStack
                        PanelLayout.GRID -> s.layoutGrid
                        PanelLayout.PAGER -> s.layoutPages
                    }
                )
            }) {
                Icon(
                    imageVector = when (layout) {
                        PanelLayout.COLUMN -> Icons.Filled.ViewAgenda
                        PanelLayout.GRID -> Icons.Filled.GridView
                        PanelLayout.PAGER -> Icons.Filled.ViewCarousel
                    },
                    contentDescription = s.cyclePanelLayout,
                    tint = colors.label,
                )
            }

            val style by viewmodel.graphStyle.collectAsState()
            IconButton(enabled = ready, onClick = {
                val next = when (style) {
                    GraphStyle.PINGLETTES -> GraphStyle.MOUNTAIN_SLOPES
                    GraphStyle.MOUNTAIN_SLOPES -> GraphStyle.PINGLETTES
                }
                viewmodel.setGlobalStyle(next)
                val pinned = viewmodel.panelsWithOwnStyle()
                val text = if (next == GraphStyle.PINGLETTES) s.allPanelsBars else s.allPanelsRidge
                if (pinned > 0) {
                    viewmodel.notify(
                        text = text,
                        actionLabel = s.resetPanelSettings,
                        action = { viewmodel.clearStyleOverrides() },
                    )
                } else {
                    viewmodel.notify(text)
                }
            }) {
                // The icon previews the style a tap would switch every panel to.
                Icon(
                    imageVector = if (style == GraphStyle.MOUNTAIN_SLOPES) Icons.Filled.BarChart
                                  else Icons.AutoMirrored.Filled.ShowChart,
                    contentDescription = if (style == GraphStyle.MOUNTAIN_SLOPES) {
                        s.switchAllToBars
                    } else {
                        s.switchAllToRidge
                    },
                    tint = colors.label,
                )
            }
        }

        // Command strip. The presets are not a popup: the strip itself morphs
        // open, growing downward into the list, so field and menu are one
        // continuous surface with the same width and chassis.
        // Starts empty. Pre-filling it with the first preset meant the very
        // first Add always collided with the panel the app had already made.
        val txt = remember { mutableStateOf("") }
        val presetsOpen = remember { mutableStateOf(false) }
        val addTarget: () -> Unit = {
            presetsOpen.value = false
            when (val parsed = parseTarget(txt.value)) {
                is TargetParse.Invalid -> viewmodel.notify(parsed.reason.message(s))
                is TargetParse.Valid -> when (viewmodel.addPanel(parsed.host)) {
                    PingyViewmodel.AddResult.Added -> {
                        viewmodel.notify(s.targetAdded(parsed.host))
                        txt.value = ""
                    }
                    PingyViewmodel.AddResult.Duplicate ->
                        viewmodel.notify(s.targetAlreadyMonitored(parsed.host))
                    PingyViewmodel.AddResult.AtCapacity ->
                        viewmodel.notify(s.panelLimitReached)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The strip stays fixed-height; its preset list renders in an
            // overlay Popup anchored right under it, same width and chassis,
            // so opening it never pushes the panels below. The strip's bottom
            // corners animate flat while open, morphing into the list card.
            var stripSize by remember { mutableStateOf(IntSize.Zero) }
            val bottomCorner by animateDpAsState(
                targetValue = if (presetsOpen.value) 0.dp else PingyDimens.stripCorner,
                animationSpec = motion.tween(200),
            )
            Box(Modifier.weight(1f)) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { stripSize = it },
                    shape = RoundedCornerShape(
                        topStart = PingyDimens.stripCorner, topEnd = PingyDimens.stripCorner,
                        bottomStart = bottomCorner, bottomEnd = bottomCorner,
                    ),
                    color = colors.strip,
                    border = BorderStroke(PingyDimens.hairline, colors.stripBorder),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextField(
                            modifier = Modifier
                                .weight(1f)
                                .semantics { contentDescription = s.targetFieldDescription },
                            singleLine = true,
                            value = txt.value,
                            onValueChange = { txt.value = it },
                            label = { Text(s.targetFieldLabel, fontSize = 12.sp) },
                            keyboardOptions = KeyboardOptions(
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Go,
                            ),
                            keyboardActions = KeyboardActions(onGo = { addTarget() }),
                            textStyle = type.field.copy(color = colors.brand),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                cursorColor = colors.brand,
                            ),
                        )
                        val chevronAngle by animateFloatAsState(
                            targetValue = if (presetsOpen.value) 180f else 0f,
                            animationSpec = motion.tween(220),
                        )
                        IconButton(onClick = { presetsOpen.value = !presetsOpen.value }) {
                            Icon(
                                imageVector = Icons.Filled.ExpandMore,
                                contentDescription = s.presetTargets,
                                tint = colors.faint,
                                modifier = Modifier.rotate(chevronAngle),
                            )
                        }
                    }
                }

                val listState = remember { MutableTransitionState(false) }
                listState.targetState = presetsOpen.value
                if (listState.currentState || listState.targetState) {
                    val density = LocalDensity.current
                    Popup(
                        alignment = Alignment.TopStart,
                        // 1dp overlap swallows the strip's bottom hairline so
                        // the two surfaces read as one continuous chassis.
                        offset = IntOffset(0, stripSize.height - with(density) { 1.dp.roundToPx() }),
                        onDismissRequest = { presetsOpen.value = false },
                        properties = PopupProperties(
                            focusable = true,
                            dismissOnBackPress = true,
                            dismissOnClickOutside = true,
                        ),
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visibleState = listState,
                            enter = motion.enter(expandVertically(animationSpec = tween(240)) + fadeIn(tween(180))),
                            exit = motion.exit(shrinkVertically(animationSpec = tween(200)) + fadeOut(tween(120))),
                        ) {
                            Surface(
                                modifier = Modifier.width(with(density) { stripSize.width.toDp() }),
                                shape = RoundedCornerShape(
                                    topStart = 0.dp, topEnd = 0.dp,
                                    bottomStart = PingyDimens.stripCorner, bottomEnd = PingyDimens.stripCorner,
                                ),
                                color = colors.strip,
                                border = BorderStroke(PingyDimens.hairline, colors.stripBorder),
                            ) {
                                Column(
                                    Modifier
                                        .padding(bottom = 8.dp)
                                        // Bounded and scrollable: at large text
                                        // scales the list ran past the screen
                                        // with no way to reach the last entry.
                                        .heightIn(max = 320.dp)
                                        .verticalScroll(rememberScrollState())
                                        .selectableGroup(),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 18.dp)
                                            .height(1.dp)
                                            .background(colors.stripBorder.copy(alpha = 0.6f))
                                    )
                                    Constants.iplist.forEachIndexed { index, ip ->
                                        // Small stagger so the list lands top-down.
                                        val rowAlpha by animateFloatAsState(
                                            targetValue = if (presetsOpen.value) 1f else 0f,
                                            animationSpec = motion.tween(160, delayMs = 24 * index),
                                        )
                                        val isCurrent = txt.value.trim() == ip
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                // A real selectable with state,
                                                // so assistive technology can
                                                // say which entry is current.
                                                .selectable(
                                                    selected = isCurrent,
                                                    role = Role.RadioButton,
                                                    onClick = {
                                                        txt.value = ip
                                                        presetsOpen.value = false
                                                    },
                                                )
                                                .semantics {
                                                    if (isCurrent) stateDescription = s.currentlySelected
                                                }
                                                .padding(horizontal = 20.dp, vertical = 14.dp),
                                        ) {
                                            Box(
                                                Modifier
                                                    .size(6.dp)
                                                    .background(
                                                        colors.brand.copy(alpha = 0.8f * rowAlpha),
                                                        CircleShape
                                                    )
                                            )
                                            Text(
                                                text = ip,
                                                modifier = Modifier.padding(start = 12.dp),
                                                color = colors.title.copy(alpha = rowAlpha),
                                                style = type.row,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Surface(
                onClick = addTarget,
                enabled = ready,
                modifier = Modifier.padding(start = 10.dp).size(52.dp),
                shape = CircleShape,
                color = if (ready) colors.brand else colors.stripBorder,
                shadowElevation = 10.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = s.addTarget,
                        tint = colors.onBrand,
                    )
                }
            }
        }

        // Preallocated notice slot: always this tall, so a message never
        // shifts the panels below. Borderless, dim, one line, self-clearing.
        val noticeVal by viewmodel.notice.collectAsState()
        LaunchedEffect(noticeVal?.id) {
            val shown = noticeVal ?: return@LaunchedEffect
            // 2.2s was below the WCAG "enough time" guidance for a message a
            // reader must notice, parse and act on. An actionable notice needs
            // longer still, because acting on it is the point.
            delay(if (shown.action != null) ACTIONABLE_NOTICE_MS else NOTICE_MS)
            viewmodel.dismissNotice(shown.id)
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 3.dp, bottom = 3.dp)
                .heightIn(min = 24.dp)
                // A status line nobody is told about is not a status line.
                .semantics(mergeDescendants = true) {
                    liveRegion = LiveRegionMode.Polite
                    noticeVal?.let { contentDescription = it.text }
                },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = noticeVal,
                transitionSpec = { motion.swap(fadeIn(tween(160)) togetherWith fadeOut(tween(160))) },
            ) { n ->
                if (n != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = n.text,
                            color = colors.notice,
                            letterSpacing = 0.3.sp,
                            style = type.small,
                            maxLines = 2,
                            // Yields to the action beside it. A long hostname
                            // used to take the whole width and push Undo out.
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        val label = n.actionLabel
                        val act = n.action
                        if (label != null && act != null) {
                            Text(
                                text = label,
                                color = colors.brand,
                                style = type.small,
                                modifier = Modifier
                                    .padding(start = 14.dp)
                                    .clickable(role = Role.Button) {
                                        act()
                                        viewmodel.dismissNotice(n.id)
                                    }
                                    // Keeps the tap target at the platform
                                    // minimum without changing the visual size.
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
