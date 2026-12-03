package dev.caraalink.ui

import androidx.compose.runtime.Composable

/**
 * Delegates to the unified step-by-step Setup & Tutorial wizard so users always see
 * live configuration status alongside each tutorial step.
 */
@Composable
fun TutorialScreen(
    isOnboarding: Boolean,
    onDone: () -> Unit,
    onOpenNearby: () -> Unit = {},
) {
    SetupScreen(
        onDone = onDone,
        onOpenNearby = onOpenNearby,
        isReviewMode = !isOnboarding,
    )
}
