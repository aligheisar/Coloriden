package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(32.dp),
    extraLarge = RoundedCornerShape(40.dp)
)

val AsymmetricCardShape = RoundedCornerShape(
    topStart = 28.dp,
    topEnd = 14.dp,
    bottomStart = 14.dp,
    bottomEnd = 28.dp
)

val SwatchPillShape = RoundedCornerShape(20.dp)
