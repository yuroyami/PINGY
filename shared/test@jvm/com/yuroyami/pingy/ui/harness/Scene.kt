package com.yuroyami.pingy.ui.harness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.math.roundToInt

/** The window a scene is drawn in. */
data class SceneSize(
    val widthDp: Int,
    val heightDp: Int,
    val density: Float = 2f,
    val fontScale: Float = 1f,
    val direction: LayoutDirection = LayoutDirection.Ltr,
) {
    val widthPx: Int get() = (widthDp * density).roundToInt()
    val heightPx: Int get() = (heightDp * density).roundToInt()
}

/**
 * [content] in a desktop scene with no window. A test draws it frame by frame, one every [frameMs].
 *
 * Frame time and every `delay` run on [scheduler], so two runs give the same pixels.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SceneRun(
    size: SceneSize,
    val scheduler: TestCoroutineScheduler = TestCoroutineScheduler(),
    val frameMs: Long = 16,
    content: @Composable () -> Unit,
) : AutoCloseable {
    val scene = ImageComposeScene(
        width = size.widthPx,
        height = size.heightPx,
        density = Density(size.density, size.fontScale),
        layoutDirection = size.direction,
        coroutineContext = UnconfinedTestDispatcher(scheduler),
        content = content,
    )

    /** The time of the next frame. */
    var atMs = 0L
        private set

    fun frame(): PixelImage {
        val image = scene.render(atMs * 1_000_000)
        val picture = PixelImage.of(image)
        image.close()
        atMs += frameMs
        scheduler.advanceTimeBy(frameMs)
        scheduler.runCurrent()
        return picture
    }

    /** Draws the frames of [ms] milliseconds and returns the last one. */
    fun play(ms: Long): PixelImage {
        val untilMs = atMs + ms
        var last = frame()
        while (atMs < untilMs) last = frame()
        return last
    }

    /** True when the content wants to be drawn again. A frame loop asks for the next frame at once. */
    fun wantsFrame(): Boolean {
        Snapshot.sendApplyNotifications()
        return scene.hasInvalidations()
    }

    fun touch(type: PointerEventType, x: Float, y: Float) =
        scene.sendPointerEvent(type, Offset(x, y), timeMillis = atMs, type = PointerType.Touch)

    override fun close() = scene.close()
}

/**
 * The frames of [content] at [atMs], in a scene that starts at 0.
 *
 * [onFrame] runs before each frame with the scene and the frame time in milliseconds.
 */
fun renderFrames(
    size: SceneSize,
    atMs: List<Long>,
    scheduler: TestCoroutineScheduler = TestCoroutineScheduler(),
    onFrame: (ImageComposeScene, Long) -> Unit = { _, _ -> },
    content: @Composable () -> Unit,
): List<PixelImage> = SceneRun(size, scheduler, content = content).use { run ->
    val pictures = ArrayList<PixelImage>()
    while (run.atMs <= atMs.max()) {
        val now = run.atMs
        onFrame(run.scene, now)
        val picture = run.frame()
        if (now in atMs) pictures += picture
    }
    check(pictures.size == atMs.size) { "$atMs is not on the frame times" }
    pictures
}

/** The frame at [lastFrameMs]. See [renderFrames]. */
fun renderScene(
    size: SceneSize,
    lastFrameMs: Long = 0,
    scheduler: TestCoroutineScheduler = TestCoroutineScheduler(),
    onFrame: (ImageComposeScene, Long) -> Unit = { _, _ -> },
    content: @Composable () -> Unit,
): PixelImage = renderFrames(size, listOf(lastFrameMs), scheduler = scheduler, onFrame = onFrame, content = content)
    .single()

/** The first node on screen that [matches], in any semantics tree of the scene. */
fun ImageComposeScene.findNode(matches: (SemanticsNode) -> Boolean): SemanticsNode? {
    fun search(node: SemanticsNode): SemanticsNode? =
        if (matches(node)) node else node.children.firstNotNullOfOrNull(::search)
    return semanticsOwners.firstNotNullOfOrNull { search(it.unmergedRootSemanticsNode) }
}

/** The graph of [host]. Its description starts with the host. */
fun ImageComposeScene.graphOf(host: String): SemanticsNode =
    findNode { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("$host. ") } == true
    } ?: error("no graph of $host")

/** Presses the control that a screen reader calls [label]. */
fun ImageComposeScene.press(label: String) {
    val node = findNode { node ->
        SemanticsActions.OnClick in node.config && (
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true ||
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true ||
                node.children.any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true ||
                        child.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
                }
            )
    } ?: error("nothing to press is called \"$label\"")
    node.config[SemanticsActions.OnClick].action!!.invoke()
}
