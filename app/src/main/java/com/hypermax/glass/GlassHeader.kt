package com.hypermax.glass

import android.graphics.Rect
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.Density
import androidx.core.graphics.withSave
import androidx.core.view.children
import fan.appcompat.internal.app.widget.ActionBarContainer
import fan.appcompat.internal.app.widget.ActionBarOverlayLayout
import fan.appcompat.internal.app.widget.ActionBarView
import fan.core.utils.MiuiBlurUtils
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

// Keep fan's collapsing title, menu and touch handling above the glass background.
internal fun installGlassHeader(bar: ActionBarView) {
    val container = bar.parent as? ActionBarContainer ?: return
    val overlay = container.parent as? ActionBarOverlayLayout ?: return
    if (!overlay.isInOverlayMode || !MiuiBlurUtils.isEffectEnable(bar.context)) return
    val content = overlay.children.firstOrNull { it.id == android.R.id.content } ?: return
    val header = ComposeView(bar.context).apply {
        // The progressive blur fades out below the collapsed bar.
        clipChildren = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setContent {
            val pageColor = colorResource(com.hypermax.common.R.color.hc_os4_page)
            val source = remember(pageColor) { HeaderBackdrop(content, this, pageColor) }
            DisposableEffect(source) {
                val observer = content.viewTreeObserver
                observer.addOnScrollChangedListener(source)
                observer.addOnGlobalLayoutListener(source)
                onDispose {
                    if (observer.isAlive) {
                        observer.removeOnScrollChangedListener(source)
                        observer.removeOnGlobalLayoutListener(source)
                    }
                }
            }
            MiuixTheme(remember { ThemeController() }) {
                GlassTopAppBar(
                    title = "",
                    modifier = Modifier.fillMaxSize(),
                    expandable = false,
                    progressiveBlur = true,
                    backdrop = source,
                )
            }
        }
    }
    // ActionBarContainer measures MATCH_PARENT children against the whole window.
    container.addView(header, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, bar.top + bar.collapsedHeight))
    bar.addOnLayoutChangeListener { _, _, top, _, _, _, _, _, _ ->
        val height = top + bar.collapsedHeight
        val params = header.layoutParams
        if (params.height != height) {
            params.height = height
            header.layoutParams = params
        }
    }
}

// Only sample the sibling content. Drawing the entire overlay would include this bar.
private class HeaderBackdrop(
    private val content: View,
    private val header: View,
    private val pageColor: Color,
) : Backdrop, ViewTreeObserver.OnScrollChangedListener, ViewTreeObserver.OnGlobalLayoutListener {
    private val revision = mutableIntStateOf(0)
    private val visible = Rect()
    private val location = IntArray(2)
    override val isCoordinatesDependent = false

    override fun onScrollChanged() {
        if (header.isShown && header.getGlobalVisibleRect(visible)) revision.intValue++
    }

    override fun onGlobalLayout() = onScrollChanged()

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Float,
    ) {
        revision.intValue
        // The window background is outside content. Include it behind translucent scrollbars.
        drawRect(pageColor)
        header.getLocationInWindow(location)
        val x = location[0]
        val y = location[1]
        content.getLocationInWindow(location)
        drawContext.canvas.nativeCanvas.withSave {
            scale(1f / downscaleFactor, 1f / downscaleFactor)
            translate((location[0] - x - content.scrollX).toFloat(), (location[1] - y - content.scrollY).toFloat())
            content.draw(this)
        }
    }
}
