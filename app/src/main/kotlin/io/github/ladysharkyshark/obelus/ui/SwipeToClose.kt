package io.github.ladysharkyshark.obelus.ui

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

/** A slower swipe closes the page only if it has moved far enough. */
private val FAST = 400.dp

/** How much of its height a page has to move down to close without speed. */
private const val FAR = 1f / 3

/**
 * Lets a swipe down close this page. It is a back gesture that starts anywhere instead of at the
 * edge, so the page below appears just as it does for Android's own. The page has to move by its
 * height while that goes from 0 to 1, or it wouldn't stay below the finger.
 *
 * Whatever scrolls inside the page goes first, and [canStart] can refuse the rest.
 */
@Composable
fun Modifier.swipeDownToClose(canStart: () -> Boolean): Modifier {
    val dispatcher =
        checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
    val fast = with(LocalDensity.current) { FAST.toPx() }
    val swipe = remember(fast) { SwipeToClose(fast, canStart) }
    DisposableEffect(dispatcher, swipe) {
        dispatcher.addInput(swipe.back)
        onDispose {
            swipe.cancel()
            dispatcher.removeInput(swipe.back)
        }
    }
    return onSizeChanged { swipe.height = it.height.toFloat() }
        .nestedScroll(swipe)
        // Where nothing scrolls.
        .draggable(
            rememberDraggableState { swipe.moveBy(it) },
            Orientation.Vertical,
            onDragStopped = { swipe.release(it) },
        )
}

private class SwipeToClose(private val fast: Float, private val canStart: () -> Boolean) :
    NestedScrollConnection {
    val back = DirectNavigationEventInput()
    var height = 0f

    /** How far the page has moved down. */
    private var distance = 0f

    /** Returns how much of [delta] moved the page. */
    fun moveBy(delta: Float): Float {
        val before = distance
        if (before == 0f && (delta <= 0 || height == 0f || !canStart())) return 0f
        distance = (before + delta).coerceIn(0f, height)
        val event = NavigationEvent(progress = distance / height)
        when {
            distance == 0f -> back.backCancelled()
            before == 0f -> back.backStarted(event)
            else -> back.backProgressed(event)
        }
        return distance - before
    }

    fun release(velocity: Float) {
        if (distance == 0f) return
        if (velocity > fast || (velocity > -fast && distance > height * FAR)) {
            distance = 0f
            back.backCompleted()
        } else {
            cancel()
        }
    }

    fun cancel() {
        if (distance == 0f) return
        distance = 0f
        back.backCancelled()
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource) =
        // Once the page has moved, it has to be back in its place before anything else scrolls.
        if (distance > 0 && source == NestedScrollSource.UserInput) {
            Offset(0f, moveBy(available.y))
        } else {
            Offset.Zero
        }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
        if (source == NestedScrollSource.UserInput) Offset(0f, moveBy(available.y)) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (distance == 0f) return Velocity.Zero
        release(available.y)
        return available
    }
}
