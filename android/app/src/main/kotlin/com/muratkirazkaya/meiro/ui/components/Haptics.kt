package com.muratkirazkaya.meiro.ui.components

import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/**
 * The touch feedback the gestures give (through `LocalHapticFeedback`, so a test can listen): one tick when a drag crosses
 * its commit point and another when it crosses back, a firm one for a pick-up or a long press, a light tick for each slot
 * a held row passes, the lightest for grabbing the seek knob, a toggle for the heart, a closing one for a committed swipe.
 */
object Haptics {
    val Cross: HapticFeedbackType get() = HapticFeedbackType.GestureThresholdActivate
    val CrossBack: HapticFeedbackType get() = HapticFeedbackType.SegmentTick
    val PickUp: HapticFeedbackType get() = HapticFeedbackType.LongPress
    val Slot: HapticFeedbackType get() = HapticFeedbackType.SegmentFrequentTick
    val Grab: HapticFeedbackType get() = HapticFeedbackType.TextHandleMove
    val On: HapticFeedbackType get() = HapticFeedbackType.ToggleOn
    val Off: HapticFeedbackType get() = HapticFeedbackType.ToggleOff
    val Commit: HapticFeedbackType get() = HapticFeedbackType.GestureEnd
}

/**
 * Tells when a drag crosses a commit point, once per crossing and not once per frame: [update] gets whether the drag is
 * past the point now and answers [Haptics.Cross] when it just went past, [Haptics.CrossBack] when it just came back,
 * null while it stays on the same side. A new touch starts on the near side ([reset]).
 */
class Crossing {
    private var past = false

    fun update(pastNow: Boolean): HapticFeedbackType? {
        if (pastNow == past) return null
        past = pastNow
        return if (pastNow) Haptics.Cross else Haptics.CrossBack
    }

    fun reset() { past = false }
}
