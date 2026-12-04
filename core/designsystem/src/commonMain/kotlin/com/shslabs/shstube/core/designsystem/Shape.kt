package com.shslabs.shstube.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** Linear / Vercel radii. Buttons use medium (8dp) or smaller. */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

/** Flat surfaces: use an outline, never tonal or shadow elevation. */
object QtDepth {
    val Border = 1.dp
    val Elevation = 0.dp
}
