package com.example.applemaps.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.tween
import com.example.applemaps.ui.anim.AppleDuration
import com.example.applemaps.ui.anim.AppleEasing

/** Popover "pop" — scale .5→1 + fade, extracted overshoot easing cubic-bezier(.25,.1,.25,1.3). */
@Composable
fun PopoverPop(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = androidx.compose.animation.scaleIn(tween(AppleDuration.Popover, easing = AppleEasing.Overshoot), initialScale = 0.5f) +
            androidx.compose.animation.fadeIn(tween(AppleDuration.Popover)),
        exit = androidx.compose.animation.scaleOut(tween(150), targetScale = 0.85f) +
            androidx.compose.animation.fadeOut(tween(150)),
        modifier = modifier,
    ) { content() }
}

/** [PopoverPop] variant driven by a MutableTransitionState, so a caller hosting the popover in a
 *  Popup window can keep the window mounted through the 150ms exit (P1 audit 3.3). Same extracted
 *  specs as [PopoverPop]: scale .5→1 overshoot bezier + fade in 200ms; scale→.85 + fade out 150ms. */
@Composable
fun PopoverPop(visibleState: androidx.compose.animation.core.MutableTransitionState<Boolean>, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(
        visibleState = visibleState,
        enter = androidx.compose.animation.scaleIn(tween(AppleDuration.Popover, easing = AppleEasing.Overshoot), initialScale = 0.5f) +
            androidx.compose.animation.fadeIn(tween(AppleDuration.Popover)),
        exit = androidx.compose.animation.scaleOut(tween(150), targetScale = 0.85f) +
            androidx.compose.animation.fadeOut(tween(150)),
        modifier = modifier,
    ) { content() }
}
