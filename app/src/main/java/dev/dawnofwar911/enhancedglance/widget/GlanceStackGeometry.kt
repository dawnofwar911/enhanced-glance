/*
 * Copyright (C) 2026 dawnofwar911
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedglance.widget

/**
 * Stack swipe: where AOSP StackView (android17-release, ITEMS_SLIDE_DOWN, 5 active views) puts
 * each card for the layout in glance_stack_body.xml, in the units of the widget's height. The
 * layout's weightSums are [HEIGHT_FACTOR] and [WIDTH_FACTOR]; GlanceStackGeometryTest checks
 * them against this and checks that a swipe shows one card at a time.
 *
 * Why (the 29 Dec 2026 19:39 recording, main-31 fff6163, Origami): with the stack only 1/0.9 of
 * the widget's height, StackView's swipe threshold (0.2 x 0.7 x the stack's height) let go of the
 * outgoing card after it had moved 16% of the widget's height, still at 71% opacity
 * (StackSlider.viewAlphaInterpolator), and it then took up to 400 ms
 * (DEFAULT_ANIMATION_DURATION) to slide 0.78 of a widget height down and fade, while the next
 * card was already at the front 100 ms after the release. The cards have no backgrounds of their
 * own, so the two cards' text showed on top of each other ("Tue 29 Dec" over "Spurs 0-0
 * Brighton"). A taller stack makes StackView's own distances (the threshold, the slide, the
 * spread of the cards behind) larger than the widget, so the card that leaves is out of view
 * before the next one comes in.
 */
internal object GlanceStackGeometry {

    /** The stack is this many times the bleed's height (the widget's height + 8dp) tall. */
    const val HEIGHT_FACTOR = 5f

    /** The stack is the bleed's width (the widget's width + 8dp) over this wide. */
    const val WIDTH_FACTOR = 0.9f

    // AOSP StackView constants.
    private const val SLIDE_UP_RATIO = 0.7f
    private const val SWIPE_THRESHOLD_RATIO = 0.2f
    private const val SCALE = 0.1f // PERSPECTIVE_SCALE_FACTOR
    private const val SHIFT_FACTOR = 0.1f // PERSPECTIVE_SHIFT_FACTOR_X / _Y
    private const val NUM_ACTIVE_VIEWS = 5

    /** The stack's height, for a widget [height] tall (both in the same units; frame padding [pad]). */
    fun stackHeight(height: Float, pad: Float): Float = (height + 2 * pad) * HEIGHT_FACTOR

    /** StackView.mSlideAmount: how far a card slides out (or in from) below its place. */
    fun slideAmount(height: Float, pad: Float): Float = SLIDE_UP_RATIO * stackHeight(height, pad)

    /** StackView.mSwipeThreshold: how far the finger drags the front card before StackView lets go. */
    fun swipeThreshold(height: Float, pad: Float): Float = SWIPE_THRESHOLD_RATIO * slideAmount(height, pad)

    /**
     * The top of the card at relative index [index] (1 = the front card, 2..4 behind it, 0 the
     * one that went out) at rest, in widget coordinates (0 = the widget's top), as
     * StackView.transformViewAtIndex places it. The card is [height] tall, its frame [pad]
     * bigger on each side; the stack is bottom aligned [pad] below the widget's bottom.
     */
    fun cardTop(index: Int, height: Float, pad: Float): Float {
        val stack = stackHeight(height, pad)
        val frame = height + 2 * pad
        // measureChildren: the frame is much shorter than 90% of the stack, so the shift is the rest.
        check(frame < (1 - SHIFT_FACTOR) * stack)
        val shiftY = stack - frame
        var i = NUM_ACTIVE_VIEWS - index - 1
        if (i == NUM_ACTIVE_VIEWS - 1) i--
        val r = i / (NUM_ACTIVE_VIEWS - 2f)
        val scale = 1 - SCALE * (1 - r)
        val transY = r * shiftY + (scale - 1) * (stack * (1 - SHIFT_FACTOR) / 2f)
        // The frame is laid out at the stack's top, then translated and scaled about its centre.
        val frameTop = transY + frame / 2f - scale * frame / 2f
        val stackTop = height + pad - stack // the stack's bottom is pad below the widget's bottom
        return stackTop + frameTop + scale * pad
    }

    /** The height a card at [index] is drawn at (scaled about its centre). */
    fun cardHeight(index: Int, height: Float): Float {
        var i = NUM_ACTIVE_VIEWS - index - 1
        if (i == NUM_ACTIVE_VIEWS - 1) i--
        val r = i / (NUM_ACTIVE_VIEWS - 2f)
        return (1 - SCALE * (1 - r)) * height
    }
}
