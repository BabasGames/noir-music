package fr.babas.noir

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateValueAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.babas.noir.i18n.LocalStrings
import fr.babas.noir.i18n.Strings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Guided tours: one on the player, one the first time the lyrics open, one the first time car mode opens. */
enum class TourKind { PLAYER, LYRICS, CAR }

/**
 * One bubble. [targets]: ids of the elements it points at, the first one on screen wins; empty for a
 * bubble about a gesture, shown in the middle of the screen. [swipe]: animated finger hint above it.
 */
class TourStep(val targets: List<String>, val text: String, val swipe: Boolean = false)

/** Where the elements that bubbles can point at are on screen, and which tour the current screen calls for. */
@Stable
class TourState {
    /**
     * Keyed by the element instance, not by its id: during a layout crossfade the same button exists twice,
     * and the leaving one must not erase the bounds of the arriving one when it goes away.
     */
    private val bounds = mutableStateMapOf<Any, Pair<String, Rect>>()

    /** Set by the player from its current mode */
    var wanted by mutableStateOf<TourKind?>(null)

    fun rect(id: String): Rect? = bounds.values.lastOrNull { it.first == id }?.second
    fun has(id: String) = rect(id) != null

    internal fun put(owner: Any, id: String, r: Rect) {
        if (bounds[owner] != (id to r)) bounds[owner] = id to r
    }

    internal fun remove(owner: Any) {
        bounds.remove(owner)
    }
}

val LocalTour = staticCompositionLocalOf<TourState?> { null }

/** Makes this element something a tour bubble can point at. No-op outside the player (settings, screen saver). */
@Composable
fun Modifier.tourTarget(id: String): Modifier {
    val tour = LocalTour.current ?: return this
    val owner = remember { Any() }
    DisposableEffect(tour, owner) { onDispose { tour.remove(owner) } }
    return onGloballyPositioned { tour.put(owner, id, it.boundsInRoot()) }
}

private fun Prefs.tourDone(kind: TourKind) = when (kind) {
    TourKind.PLAYER -> tourPlayerDone
    TourKind.LYRICS -> tourLyricsDone
    TourKind.CAR -> tourCarDone
}

private fun Prefs.finishTour(kind: TourKind) = when (kind) {
    TourKind.PLAYER -> tourPlayerDone = true
    TourKind.LYRICS -> tourLyricsDone = true
    TourKind.CAR -> tourCarDone = true
}

/** The element whose presence means the screen is ready for that tour. */
private fun anchor(kind: TourKind) = when (kind) {
    TourKind.PLAYER -> "gear"
    // Lyrics loaded (the source label only exists then): pointing at an empty panel would be pointless
    TourKind.LYRICS -> "lyricsSource"
    TourKind.CAR -> "car"
}

/**
 * Dims the screen except the element being explained, with a bubble next to it: "Next", "Skip".
 * Blocks every touch below while it shows; a tap anywhere moves on. Place it above everything else.
 * [paused]: hidden but kept at the same bubble (standby took over the screen: a bubble left on it would
 * burn into the AMOLED, and the touch that wakes standby up must reach it).
 */
@Composable
fun TourOverlay(tour: TourState, prefs: Prefs, night: Boolean, paused: Boolean, steps: (TourKind) -> List<TourStep>) {
    val kind = tour.wanted?.takeIf { !prefs.tourDone(it) }
    var active by remember { mutableStateOf<TourKind?>(null) }
    var list by remember { mutableStateOf(emptyList<TourStep>()) }
    var index by remember { mutableIntStateOf(0) }

    LaunchedEffect(kind) {
        active = null
        if (kind == null) return@LaunchedEffect
        // Let the layout settle first (crossfade between modes, camera hole, shared elements)
        delay(700)
        val a = anchor(kind)
        snapshotFlow { tour.has(a) }.first { it }
        // Only the bubbles whose element is on screen: no ♥ if the app has none, no app name if hidden…
        list = steps(kind).filter { s -> s.targets.isEmpty() || s.targets.any(tour::has) }
        index = 0
        if (list.isNotEmpty()) active = kind else prefs.finishTour(kind)
    }

    val current = active
    val skip = {
        prefs.skipTours()
        active = null
    }
    val next = {
        if (current != null) {
            if (index < list.lastIndex) index++ else {
                prefs.finishTour(current)
                active = null
            }
        }
    }
    BackHandler(enabled = current != null && !paused) { skip() }

    AnimatedVisibility(current != null && !paused, enter = fadeIn(motion(tween(300))), exit = fadeOut(motion(tween(200)))) {
        val step = list.getOrNull(index) ?: return@AnimatedVisibility
        var origin by remember { mutableStateOf(Offset.Zero) }
        val target = step.targets.firstNotNullOfOrNull(tour::rect)?.translate(-origin)
        // The highlight glides from one element to the next instead of jumping
        val hole by animateValueAsState(
            target ?: Rect.Zero, Rect.VectorConverter, motion(tween(350)), label = "tourHole",
        )
        val anim = LocalAnimations.current

        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { origin = it.positionInRoot() }
                .pointerInput(Unit) { detectTapGestures { next() } },
        ) {
            Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
                drawRect(Color.Black.copy(alpha = 0.8f))
                if (target != null) {
                    val pad = 8.dp.toPx()
                    val r = hole.inflate(pad)
                    val corner = CornerRadius(minOf(r.width, r.height, 48.dp.toPx()) / 2)
                    drawRoundRect(Color.Black, r.topLeft, r.size, corner, blendMode = BlendMode.Clear)
                    drawRoundRect(Color.White.copy(alpha = 0.6f), r.topLeft, r.size, corner, style = Stroke(1.5.dp.toPx()))
                }
            }
            if (step.swipe) SwipeHint(anim, Modifier.align(Alignment.Center).padding(bottom = 220.dp))
            BubbleLayout(if (target != null) hole else null) {
                Bubble(
                    text = step.text,
                    count = "${index + 1}/${list.size}",
                    last = index == list.lastIndex,
                    night = night,
                    onSkip = skip,
                    onNext = next,
                )
            }
        }
    }
}

/** Places the bubble below the element if it's in the upper half of the screen, above it otherwise. */
@Composable
private fun BubbleLayout(hole: Rect?, content: @Composable () -> Unit) {
    Layout(content, Modifier.fillMaxSize()) { measurables, c ->
        val margin = 20.dp.roundToPx()
        val width = minOf(c.maxWidth - 2 * margin, 420.dp.roundToPx())
        val p = measurables.first().measure(Constraints(maxWidth = width))
        layout(c.maxWidth, c.maxHeight) {
            val gap = 20.dp.roundToPx()
            val y = when {
                hole == null -> (c.maxHeight - p.height) / 2
                hole.center.y < c.maxHeight / 2 -> hole.bottom.toInt() + gap
                else -> hole.top.toInt() - gap - p.height
            }
            p.place((c.maxWidth - p.width) / 2, y.coerceIn(margin, (c.maxHeight - p.height - margin).coerceAtLeast(margin)))
        }
    }
}

@Composable
private fun Bubble(text: String, count: String, last: Boolean, night: Boolean, onSkip: () -> Unit, onNext: () -> Unit) {
    val s = LocalStrings.current
    // At night a white card would light up the room: the same gray as the night text
    val bg = if (night) Color(0xFF8C8C8C) else Color.White
    Column(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            // Taps on the card itself don't count as "next": only its buttons do
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(start = 20.dp, end = 8.dp, top = 18.dp, bottom = 6.dp),
    ) {
        Text(text, color = Color.Black, fontSize = 17.sp, lineHeight = 24.sp, modifier = Modifier.padding(end = 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(count, color = Color(0xFF6A6A6A), fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            if (!last) TextButton(onClick = onSkip) { Text(s.skip, color = Color(0xFF555555), fontSize = 15.sp) }
            TextButton(onClick = onNext) {
                Text(if (last) s.letsGo else s.nextPage, color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** A fingertip sliding right to left, over and over (static when animations are off). */
@Composable
private fun SwipeHint(animate: Boolean, modifier: Modifier) {
    val travel = 140f
    val progress = if (animate) {
        val t = rememberInfiniteTransition(label = "swipeHint")
        t.animateFloat(
            0f, 1f,
            infiniteRepeatable(
                keyframes {
                    durationMillis = 2000
                    0f at 0
                    1f at 1300 using LinearEasing
                    1f at 2000
                },
                RepeatMode.Restart,
            ),
            label = "swipe",
        ).value
    } else 0.5f
    Box(
        modifier
            .size(28.dp)
            .graphicsLayer {
                translationX = (travel / 2 - progress * travel) * density
                alpha = when {
                    !animate -> 1f
                    progress < 0.1f -> progress * 10f
                    progress > 0.85f -> (1f - progress) / 0.15f
                    else -> 1f
                }
            }
            .clip(RoundedCornerShape(50))
            .background(Color.White),
    )
}

/** The bubbles of each tour, in order; those whose element isn't on screen are dropped when the tour starts. */
fun tourSteps(kind: TourKind, s: Strings, prefs: Prefs): List<TourStep> = when (kind) {
    TourKind.PLAYER -> listOf(
        TourStep(emptyList(), if (prefs.gestures) s.tourSwipe + "\n" + s.tourLongPress else s.tourSwipe, swipe = true),
        TourStep(listOf("title"), s.tourTitle),
        TourStep(listOf("lyricsButton"), s.tourLyricsButton),
        // The time, or the date line when the clock is hidden: both open the sleep timer
        TourStep(listOf("clock", "info"), s.tourClock),
        TourStep(listOf("source"), s.tourSource),
        TourStep(listOf("like"), if (prefs.gestures) s.tourLike + " " + s.tourDoubleTap else s.tourLike),
        TourStep(listOf("car"), s.tourCar),
        TourStep(listOf("gear"), s.tourGear),
    )
    TourKind.LYRICS -> listOf(
        // Only tagged for synced lyrics: plain ones can't be tapped to seek
        TourStep(listOf("lyricsLines"), s.tourLyricsLines),
        TourStep(listOf("lyricsFull"), s.tourLyricsFull),
        TourStep(listOf("lyricsSource"), if (prefs.lyricsFallback) s.tourLyricsSource else s.tourLyricsSourceSingle),
    )
    TourKind.CAR -> listOf(
        TourStep(emptyList(), s.tourCarIntro),
        TourStep(listOf("car"), s.tourCarExit),
    )
}
