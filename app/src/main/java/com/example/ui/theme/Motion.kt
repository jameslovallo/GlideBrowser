package com.example.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.IntOffset

/**
 * Shared Material 3 Expressive-inspired spring motion specifications so all
 * sheets, capsules, tab transitions, and bars move with cohesive physics.
 */
object GlideMotion {
    fun <T> spatialSpring() =
        spring<T>(
            dampingRatio = 0.8f,
            stiffness = 380f,
        )

    fun <T> spatialFastSpring() =
        spring<T>(
            dampingRatio = 0.82f,
            stiffness = 550f,
        )

    fun offsetSpring() =
        spring<IntOffset>(
            dampingRatio = 0.84f,
            stiffness = 420f,
        )

    fun <T> effectsSpring() =
        spring<T>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 500f,
        )
}
