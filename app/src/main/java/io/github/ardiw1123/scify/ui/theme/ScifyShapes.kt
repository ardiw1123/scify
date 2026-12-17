package io.github.ardiw1123.scify.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

object ScifyShapes {
    val HeroCard: Shape = RoundedCornerShape(28.dp)
    val StandardCard: Shape = RoundedCornerShape(20.dp)
    val InputOrChip: Shape = RoundedCornerShape(14.dp)
    val Pill: Shape = CircleShape
}

val ScifyMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(28.dp),
)
