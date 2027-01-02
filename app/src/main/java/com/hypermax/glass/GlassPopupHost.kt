/*
 * This file is part of HyperMax.
 *
 * HyperMax is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
// miuix-glass 0.9.5-rc07 exposes custom motion only on its internal popup surface.
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.hypermax.glass

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import android.app.Activity
import android.graphics.drawable.ColorDrawable
import kotlin.math.roundToInt
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import android.graphics.Rect as AndroidRect
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.hypermax.R
import com.hypermax.common.utils.GlassMenuItem
import com.hypermax.common.utils.GlassPopupBridge
import com.hypermax.common.utils.Os4Appearance
import fan.appcompat.widget.Spinner
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.keyframes
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalLayoutDirection
import top.yukonga.miuix.kmp.glass.GlassDropdownDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassPopupSurface
import top.yukonga.miuix.kmp.glass.arcFrame
import top.yukonga.miuix.kmp.glass.GlassPopup
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupVisuals
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.material.GlassMaterials
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.OnBackInvokedOverlayInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.compose.runtime.key
import java.util.function.Consumer
import java.util.function.IntConsumer

/**
 * One miuix 4 glass overlay per activity. The overlay draws the activity window into a
 * backdrop layer so [GlassPopup] can refract it, like the glass floating navigation bar does.
 */
class GlassPopupHost private constructor(private val activity: Activity) {

    private class HostState {
        var popup by mutableStateOf<HostPopup?>(null)
    }

    private sealed class HostPopup {
        var show by mutableStateOf(false)
    }

    private class DropdownPopup(
        val anchor: Rect,
        val row: View,
        val valueView: View?,
        val value: Rect,
        val entries: List<String>,
        val selectedIndex: Int,
        val onSelected: IntConsumer,
    ) : HostPopup()

    private class MenuPopup(
        val anchor: Rect,
        val items: List<GlassMenuItem>,
    ) : HostPopup()

    private class InputPopup(val title: String, val initial: String, val cancelable: Boolean, val confirm: Consumer<String>) : HostPopup()

    fun showInput(title: String, initial: String, cancelable: Boolean, confirm: Consumer<String>): Boolean {
        if (activity.isFinishing || activity.isDestroyed || !canHost(activity.window.decorView) || !attach()) return false
        return present(InputPopup(title, initial, cancelable, confirm))
    }

    private class SheetPopup(val content: View, val dismissible: Boolean, val onClosed: Runnable) : HostPopup()

    fun showSheet(view: View, dismissible: Boolean, onClosed: Runnable): Boolean {
        // The View-based sheet exposes its nested controls directly to touch exploration.
        if (activity.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
                ?.isTouchExplorationEnabled == true) return false
        if (activity.isFinishing || activity.isDestroyed || !canHost(activity.window.decorView) || !attach()) return false
        return present(SheetPopup(view, dismissible, onClosed))
    }

    private class DialogPopup(val title: String, val message: String?, val choices: Array<out String>,
                              val initialSelection: BooleanArray, val multiSelect: Boolean, val showCancel: Boolean, val dismissible: Boolean, val confirmLabel: String,
                              val onConfirm: Consumer<IntArray>) : HostPopup()

    fun showDialog(title: String, message: String?, choices: Array<out String>, initialSelection: BooleanArray, multiSelect: Boolean, showCancel: Boolean, dismissible: Boolean,
                   confirmLabel: String, onConfirm: Consumer<IntArray>): Boolean {
        if (activity.isFinishing || activity.isDestroyed || !canHost(activity.window.decorView) || !attach()) return false
        return present(DialogPopup(title, message, choices, initialSelection, multiSelect, showCancel, dismissible, confirmLabel, onConfirm))
    }

    private val state = HostState()
    private val overlayView = ComposeView(activity)

    init {
        (activity as? LifecycleOwner)?.lifecycle?.addObserver(object : DefaultLifecycleObserver {
            override fun onPause(owner: LifecycleOwner) {
                dismiss()
            }
        })
    }

    fun showDropdown(anchor: View, entries: List<String>, selectedIndex: Int,
                     onSelected: IntConsumer): Boolean {
        if (entries.isEmpty() || !canHost(anchor) || !attach()) return false
        val value = findView(anchor) { it is Spinner && it.isShown && it.width > 0 && it.height > 0 }
            ?: anchor.findViewById<View>(android.R.id.summary)?.takeIf { it.isShown }
        return present(DropdownPopup(windowBounds(anchor), anchor, value, windowBounds(value ?: anchor),
            entries, selectedIndex, onSelected))
    }

    fun showMenu(anchor: View, items: List<GlassMenuItem>): Boolean {
        if (items.isEmpty() || !canHost(anchor) || !attach()) return false
        // GlassPopup aligns its top edge to the anchor. Start below the toolbar button.
        val bounds = windowBounds(anchor)
        return present(MenuPopup(bounds.copy(top = bounds.bottom), items))
    }

    private fun present(popup: HostPopup): Boolean {
        if (popup is DropdownPopup) {
            popup.show = true
        } else {
            // Mount with show=false so GlassPopup can play its enter animation.
            overlayView.post { if (state.popup === popup) popup.show = true }
        }
        state.popup = popup
        return true
    }

    fun dismiss() {
        val popup = state.popup ?: return
        if (!popup.show) return
        popup.show = false
        if (popup !is MenuPopup) return
        overlayView.postDelayed({
            if (state.popup === popup && !popup.show) state.popup = null
        }, POPUP_EXIT_MS)
    }

    private fun canHost(anchor: View): Boolean {
        if (!Os4Appearance.isActive(activity)) return false
        if (!anchor.isAttachedToWindow) return false
        return anchor.rootView === activity.window.decorView
    }

    private fun attach(): Boolean {
        if (overlayView.parent != null) return true
        val decor = activity.window.decorView as? ViewGroup ?: return false

        // fan.appcompat does not install the ViewTree owners ComposeView needs.
        (activity as? LifecycleOwner)?.let {
            decor.setViewTreeLifecycleOwner(it)
            overlayView.setViewTreeLifecycleOwner(it)
        }
        (activity as? ViewModelStoreOwner)?.let {
            decor.setViewTreeViewModelStoreOwner(it)
            overlayView.setViewTreeViewModelStoreOwner(it)
        }
        (activity as? SavedStateRegistryOwner)?.let {
            decor.setViewTreeSavedStateRegistryOwner(it)
            overlayView.setViewTreeSavedStateRegistryOwner(it)
        }

        overlayView.setContent { MiuixTheme(remember { ThemeController() }) { HostLayer() } }
        overlayView.isClickable = false
        overlayView.isFocusable = false
        overlayView.isFocusableInTouchMode = false
        decor.addView(overlayView, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return true
    }

    @Composable
    private fun HostLayer() {
        val popup = state.popup ?: return
        val night = isSystemInDarkTheme()
        val backdrop = rememberLayerBackdrop()
        Box(Modifier.fillMaxSize()) {
            // A dropdown draws over the live row, so its value can fade without a window snapshot.
            if (popup !is DropdownPopup) Box(
                Modifier.fillMaxSize()
                    .layerBackdrop(backdrop)
                    .drawBehind {
                        drawWindowContent(this)
                    }
            )
            when (popup) {
                is SheetPopup, is DialogPopup, is InputPopup -> key(popup) {
                    if (popup.show) BackHandlerEffect(activity) {
                        when (popup) {
                            is InputPopup -> if (popup.cancelable) dismiss()
                            is DialogPopup -> if (popup.dismissible) dismiss()
                            else -> dismiss()
                        }
                    }
                    val dispatcher = remember { NavigationEventDispatcher() }
                    val owner = remember { NavigationEventDispatcherOwner(dispatcher) }
                    DisposableEffect(dispatcher) {
                        dispatcher.addInput(OnBackInvokedOverlayInput(activity.onBackInvokedDispatcher))
                        onDispose { dispatcher.dispose() }
                    }
                    CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                        val finish: () -> Unit = { if (state.popup === popup && !popup.show) state.popup = null }
                        if (popup is SheetPopup) {
                            DisposableEffect(popup) { onDispose { popup.onClosed.run() } }
                            Scaffold(containerColor = Color.Transparent) {
                                GlassBottomSheet(show = popup.show, backdrop = backdrop, onDismissRequest = ::dismiss,
                                    allowDismiss = popup.dismissible, enableNestedScroll = popup.dismissible,
                                    onDismissFinished = finish, insideMargin = DpSize.Zero) {
                                    AndroidView(factory = { popup.content }, modifier = Modifier.fillMaxWidth())
                                }
                            }
                        } else if (popup is InputPopup) {
                            GlassInputDialog(popup.show, backdrop, popup.title, popup.initial, popup.cancelable, ::dismiss, finish) { value ->
                                if (state.popup === popup && popup.show) {
                                    dismiss()
                                    popup.confirm.accept(value)
                                }
                            }
                        } else if (popup is DialogPopup) RestartGlassDialog(popup.show, backdrop, popup.title, popup.message,
                            popup.choices, popup.initialSelection, popup.multiSelect, popup.showCancel, popup.dismissible, popup.confirmLabel, ::dismiss, finish) { indices ->
                            if (state.popup === popup && popup.show) {
                                dismiss()
                                popup.onConfirm.accept(indices)
                            }
                        }
                    }
                }
                is DropdownPopup -> key(popup) {
                    if (popup.show) BackHandlerEffect(activity, ::dismiss)
                    DropdownContent(popup, night)
                }
                is MenuPopup -> {
                    if (popup.show) BackHandlerEffect(activity, ::dismiss)
                    MenuContent(popup, backdrop, night)
                }
            }
        }
    }

    @Composable
    private fun BoxScope.DropdownContent(
        popup: DropdownPopup,
        night: Boolean,
    ) {
        val valueView = popup.valueView
        val originalAlpha = remember { valueView?.alpha ?: 1f }
        // Start at the first visible OS4 frame; composition and measurement already follow the tap.
        val motion = remember { Animatable(.12f) }
        val opacity = remember { Animatable(.25f) }
        DisposableEffect(valueView) {
            valueView?.alpha = originalAlpha * (1f - opacity.value)
            onDispose { valueView?.alpha = originalAlpha }
        }
        val highlight = remember { Animatable(.075f) }
        // Let the preference row clip its own highlight to the card outline.
        val tint = remember(night) {
            ColorDrawable(if (night) android.graphics.Color.WHITE else android.graphics.Color.BLACK).apply {
                setBounds(0, 0, popup.row.width, popup.row.height)
                alpha = (255 * highlight.value).roundToInt()
            }
        }
        DisposableEffect(tint) {
            popup.row.overlay.add(tint)
            onDispose { popup.row.overlay.remove(tint) }
        }
        val shown = popup.show
        LaunchedEffect(shown) {
            if (shown) {
                launch {
                    opacity.animateTo(1f, tween(48, easing = CubicBezierEasing(.2f, .5f, .45f, 1f))) {
                        valueView?.alpha = originalAlpha * (1f - value)
                    }
                }
                launch {
                    highlight.animateTo(.075f, keyframes {
                        durationMillis = 410
                        .14f at 40
                        .14f at 160
                        .10f at 245
                    }) { tint.alpha = (value * 255).roundToInt() }
                }
                motion.animateTo(1f, tween(250, easing = CubicBezierEasing(.2f, .61f, .35f, 1f)))
            } else {
                // OS4 fades the panel as it contracts, then restores the row value with the highlight.
                val exit = tween<Float>(200, easing = CubicBezierEasing(.2f, .12f, .32f, 1f))
                launch { opacity.animateTo(0f, exit) }
                launch { motion.animateTo(0f, exit) }
                val restore = tween<Float>(120, delayMillis = 165)
                launch {
                    highlight.animateTo(0f, restore) { tint.alpha = (value * 255).roundToInt() }
                }
                Animatable(valueView?.alpha ?: originalAlpha).animateTo(originalAlpha, restore) {
                    valueView?.alpha = value
                }
                if (state.popup === popup) state.popup = null
            }
        }

        val sizing = remember { GlassPopupSizing(minWidth = 188.dp) }
        val direction = LocalLayoutDirection.current
        Box(Modifier.fillMaxSize()) {
            GlassPopupSurface(
                onDismissRequest = ::dismiss,
                backdrop = null,
                sizing = sizing,
                visuals = popupVisuals(night),
                contentPadding = PaddingValues(vertical = 6.dp),
                panelLayer = { alpha = opacity.value },
                shadowAlpha = { motion.value },
                overlay = {},
                frame = { end, window ->
                    arcFrame(
                        popup.anchor, popup.value, end, window, sizing.safeMargin.toPx(),
                        motion.value, motion.value, GlassDropdownDefaults.CornerRadius,
                        GlassDropdownDefaults.CornerRadius, direction,
                    )
                },
                contentLayer = { _, _ ->
                    scaleX = .69f + .31f * motion.value
                    scaleY = scaleX
                },
                interactive = shown,
            ) {
                popup.entries.forEachIndexed { index, text ->
                    GlassPopupItem(
                        text = text,
                        onClick = {
                            popup.onSelected.accept(index)
                            dismiss()
                        },
                        selected = index == popup.selectedIndex,
                    )
                }
            }
        }
    }

    @Composable
    private fun BoxScope.MenuContent(
        popup: MenuPopup,
        backdrop: Backdrop,
        night: Boolean,
    ) {
        var path by remember(popup) { mutableStateOf<List<GlassMenuItem>>(emptyList()) }
        GlassPopup(
            show = popup.show,
            onDismissRequest = ::dismiss,
            anchorBounds = popup.anchor,
            backdrop = backdrop,
            visuals = popupVisuals(night),
        ) {
            if (path.isNotEmpty()) {
                GlassPopupItem(
                    text = "‹ " + path.last().title,
                    onClick = { path = path.dropLast(1) },
                )
            }
            val items = path.lastOrNull()?.children ?: popup.items
            items.forEach { item ->
                GlassPopupItem(
                    text = item.title,
                    enabled = item.enabled,
                    selected = item.selected,
                    showArrow = item.children != null,
                    onClick = {
                        if (item.children != null) {
                            path = path + item
                        } else {
                            dismiss()
                            item.onClick?.run()
                        }
                    },
                )
            }
        }
    }

    @Composable
    private fun popupVisuals(night: Boolean): GlassPopupVisuals = GlassPopupDefaults.visuals(
        style = GlassDefaults.style(night),
        stroke = GlassEdgeStrokes.forTheme(night),
        material = GlassMaterials.popupViewGlass(night),
    )

    /** Draws the real window content into the Compose backdrop layer. */
    private fun drawWindowContent(scope: DrawScope) {
        val decor = activity.window.decorView as? ViewGroup ?: return
        val overlay = overlayView
        if (!overlay.isAttachedToWindow) return

        val origin = IntArray(2)
        overlay.getLocationInWindow(origin)
        val size = scope.size

        scope.drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val checkpoint = native.save()
            try {
                native.clipRect(0f, 0f, size.width, size.height)
                val saved = native.save()
                native.translate(-origin[0].toFloat(), -origin[1].toFloat())
                decor.background?.let { background ->
                    val bounds = AndroidRect()
                    background.copyBounds(bounds)
                    background.setBounds(0, 0, decor.width, decor.height)
                    background.draw(native)
                    background.setBounds(bounds)
                }
                val location = IntArray(2)
                for (index in 0 until decor.childCount) {
                    val child = decor.getChildAt(index)
                    if (child === overlay || child.visibility != View.VISIBLE) continue
                    child.getLocationInWindow(location)
                    val childCheckpoint = native.save()
                    native.translate(
                        (location[0] - origin[0]).toFloat(),
                        (location[1] - origin[1]).toFloat(),
                    )
                    child.draw(native)
                    native.restoreToCount(childCheckpoint)
                }
                native.restoreToCount(saved)
            } finally {
                native.restoreToCount(checkpoint)
            }
        }
    }

    private fun windowBounds(view: View): Rect {
        val origin = IntArray(2)
        overlayView.getLocationInWindow(origin)
        val location = IntArray(2)
        view.getLocationInWindow(location)
        return Rect(
            (location[0] - origin[0]).toFloat(),
            (location[1] - origin[1]).toFloat(),
            (location[0] - origin[0] + view.width).toFloat(),
            (location[1] - origin[1] + view.height).toFloat(),
        )
    }

    private fun findView(view: View, predicate: (View) -> Boolean): View? {
        if (predicate(view)) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val found = findView(view.getChildAt(index), predicate)
                if (found != null) return found
            }
        }
        return null
    }

    companion object {
        private const val POPUP_EXIT_MS = 320L
        private const val POPUP_EXIT_FALLBACK_MS = 1200L

        @JvmStatic
        fun of(activity: Activity): GlassPopupHost? {
            if (!Os4Appearance.isActive(activity)) return null
            val decor = activity.window.decorView
            (decor.getTag(R.id.tag_glass_popup_host) as? GlassPopupHost)?.let { return it }
            return GlassPopupHost(activity).also { decor.setTag(R.id.tag_glass_popup_host, it) }
        }
    }
}

/** Connects View-based popup callers to the per-activity glass host. */
class GlassPopupBridgeImpl : GlassPopupBridge.Host {
    override fun bindBackButton(activity: Activity) = installGlassBackButton(activity)

    override fun bindToolbarActions(activity: Activity) = installGlassToolbarActions(activity)

    override fun showDialog(context: Context, title: String, message: String?, choices: Array<out String>,
                            initialSelection: BooleanArray, multiSelect: Boolean, showCancel: Boolean, dismissible: Boolean, confirmLabel: String, onConfirm: Consumer<IntArray>): Boolean {
        val activity = context.findActivity() ?: return false
        return GlassPopupHost.of(activity)?.showDialog(title, message, choices, initialSelection, multiSelect, showCancel, dismissible, confirmLabel, onConfirm) == true
    }

    override fun showInput(activity: Activity, title: String, initial: String, cancelable: Boolean, confirm: Consumer<String>) =
        GlassPopupHost.of(activity)?.showInput(title, initial, cancelable, confirm) == true

    override fun showDropdown(anchor: View, entries: Array<out CharSequence>,
                              selectedIndex: Int, onSelected: IntConsumer): Boolean {
        val activity = anchor.context.findActivity() ?: return false
        val host = GlassPopupHost.of(activity) ?: return false
        return host.showDropdown(
            anchor,
            entries.map { it.toString() },
            selectedIndex,
            onSelected,
        )
    }

    override fun showMenu(anchor: View, items: List<GlassMenuItem>): Boolean {
        val activity = anchor.context.findActivity() ?: return false
        val host = GlassPopupHost.of(activity) ?: return false
        return host.showMenu(anchor, items)
    }
}

private fun Context.findActivity(): Activity? {
    var context = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}

@Composable
private fun BackHandlerEffect(activity: Activity, onBack: () -> Unit) {
    val owner = activity as? LifecycleOwner ?: return
    val dispatcher = (activity as? ComponentActivity)?.onBackPressedDispatcher ?: return
    DisposableEffect(activity) {
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = onBack()
        }
        dispatcher.addCallback(owner, callback)
        onDispose { callback.remove() }
    }
}