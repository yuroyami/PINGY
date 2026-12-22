package com.yuroyami.pingy.ui.harness

import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.use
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
 * Draws [content] in a desktop scene with no window, one frame every [frameMs], and returns the
 * frames at [atMs]. Frame time and every `delay` run on [scheduler], so two runs give the same
 * pixels.
 *
 * [onFrame] runs before each frame with the scene and the frame time in milliseconds.
 */
@OptIn(ExperimentalCoroutinesApi::class)
fun renderFrames(
    size: SceneSize,
    atMs: List<Long>,
    frameMs: Long = 16,
    scheduler: TestCoroutineScheduler = TestCoroutineScheduler(),
    onFrame: (ImageComposeScene, Long) -> Unit = { _, _ -> },
    content: @Composable () -> Unit,
): List<PixelImage> = ImageComposeScene(
    width = size.widthPx,
    height = size.heightPx,
    density = Density(size.density, size.fontScale),
    layoutDirection = size.direction,
    coroutineContext = UnconfinedTestDispatcher(scheduler),
    content = content,
).use { scene ->
    val pictures = ArrayList<PixelImage>()
    for (at in 0..atMs.max() step frameMs) {
        onFrame(scene, at)
        val image = scene.render(at * 1_000_000)
        if (at in atMs) pictures += PixelImage.of(image)
        image.close()
        scheduler.advanceTimeBy(frameMs)
        scheduler.runCurrent()
    }
    check(pictures.size == atMs.size) { "$atMs is not on a step of $frameMs ms" }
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
private fun ImageComposeScene.findNode(matches: (SemanticsNode) -> Boolean): SemanticsNode? {
    fun search(node: SemanticsNode): SemanticsNode? =
        if (matches(node)) node else node.children.firstNotNullOfOrNull(::search)
    return semanticsOwners.firstNotNullOfOrNull { search(it.unmergedRootSemanticsNode) }
}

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
