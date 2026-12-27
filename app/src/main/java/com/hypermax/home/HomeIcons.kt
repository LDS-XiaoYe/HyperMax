package com.hypermax.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

internal val HOME_ICON = vector(
    "navigation_home",
    "M466.8,69.8c29.9,-20.3 69.2,-20.2 98.9,0.3L868.9,279.8a87.4,87.4 0,0 1,37.7 " +
        "71.9v481.2c0,48.3 -39.1,87.4 -87.4,87.4L207.5,920.2c-48.3,0 -87.4,-39.1 " +
        "-87.4,-87.4L120.2,352a87.4,87.4 0,0 1,38.2 -72.2zM688.1,701L338.6,701c-24.1,0 " +
        "-43.7,19.6 -43.7,43.7v1c0,24.1 19.6,43.7 43.7,43.7h349.5c24.1,0 43.7,-19.6 " +
        "43.7,-43.7v-1c0,-24.1 -19.6,-43.7 -43.7,-43.7z"
)

internal val SETTINGS_ICON = vector(
    "navigation_settings",
    "M411,79.7c60,-34.6 133.9,-34.6 193.9,0l230.2,132.9c60,34.6 96.9,98.6 " +
        "96.9,167.9v265.8c0,69.3 -37,133.3 -96.9,167.9L604.8,947.1c-60,34.6 " +
        "-133.9,34.6 -193.9,0L180.8,814.2c-60,-34.6 -96.9,-98.6 " +
        "-96.9,-167.9L83.8,380.5c0,-69.3 37,-133.3 96.9,-167.9zM507.9,339.7c-95.9,0 " +
        "-173.7,77.8 -173.7,173.7 0,95.9 77.8,173.7 173.7,173.7 95.9,0 " +
        "173.7,-77.8 173.7,-173.7 0,-95.9 -77.8,-173.7 -173.7,-173.7zM507.9,421.6c50.7,0 " +
        "91.8,41.1 91.8,91.8 0,50.7 -41.1,91.8 -91.8,91.8s-91.8,-41.1 " +
        "-91.8,-91.8c0,-50.7 41.1,-91.8 91.8,-91.8z"
)

internal val ABOUT_ICON = vector(
    "navigation_about",
    "M505.2,68.3c244.3,0 442.4,198.1 442.4,442.4S749.5,953 505.2,953 62.8,754.9 " +
        "62.8,510.6 260.9,68.3 505.2,68.3zM513.4,472.4c-22.6,0 -41,18.3 -41,41v172c0,22.6 " +
        "18.3,41 41,41 22.6,0 41,-18.3 41,-41L554.3,513.4c0,-22.6 -18.3,-41 " +
        "-41,-41zM513.4,330.4c-22.6,0 -41,18.3 -41,41 0,22.6 18.3,41 41,41 22.6,0 " +
        "41,-18.3 41,-41 0,-22.6 -18.3,-41 -41,-41z"
)

private fun vector(name: String, pathData: String): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 1024f,
    viewportHeight = 1024f,
).addPath(
    pathData = addPathNodes(pathData),
    fill = SolidColor(Color.Black),
).build()
