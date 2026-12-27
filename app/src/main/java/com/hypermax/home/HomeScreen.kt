package com.hypermax.home

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.doOnLayout
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.compose.AndroidFragment
import com.hypermax.R
import com.hypermax.about.AboutPageFragment
import com.hypermax.glass.DrawablePainter
import com.hypermax.glass.GlassNavigationEvents
import com.hypermax.glass.ensureComposeOwners
import com.hypermax.glass.installGlassHeader
import com.hypermax.home.order.OnCompleteCallBack
import com.hypermax.home.utils.IntentUtils
import com.hypermax.settings.SettingsPageFragment
import com.hypermax.ui.HomePageActivity
import com.hypermax.utils.DialogHelper
import fan.appcompat.internal.app.widget.ActionBarView
import fan.core.utils.MiuiBlurUtils
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.*
import top.yukonga.miuix.kmp.material.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

fun installHome(activity: HomePageActivity) {
    ensureComposeOwners(activity, activity.window.decorView as ViewGroup)
    activity.setContentView(ComposeView(activity).apply {
        id = R.id.container
        setContent {
            val dark = isSystemInDarkTheme()
            MiuixTheme(remember(dark) { ThemeController() }) {
                HomeScreen(activity, dark)
            }
        }
    })
}

@Composable
private fun HomeScreen(activity: HomePageActivity, dark: Boolean) {
    val pager = rememberPagerState { 3 }
    val scope = rememberCoroutineScope()
    val scroll = MiuixScrollBehavior()
    val backdrop = rememberLayerBackdrop()
    var searching by rememberSaveable { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var headerHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val height = dimensionResource(R.dimen.os4_switch_view_height)
    val minInset = remember(density) {
        val res = activity.resources
        val id = res.getIdentifier("navigation_bar_height", "dimen", "android")
        if (id == 0) 0.dp else with(density) { res.getDimension(id).toDp() }
    }
    val margin = dimensionResource(R.dimen.os4_switch_view_margin_bottom) +
        maxOf(minInset, WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
    val clearance = height + margin
    val inset = with(density) { clearance.roundToPx() }
    val items = listOf(
        HOME_ICON to stringResource(R.string.navigation_home_title),
        SETTINGS_ICON to stringResource(R.string.navigation_settings_title),
        ABOUT_ICON to stringResource(R.string.navigation_about_title),
    ).map { (icon, label) -> GlassNavigationItem(icon, label, label) }

    Box(Modifier.fillMaxSize().clipToBounds()) {
        // Record the pages once, outside both bars. Neither bar samples itself.
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize()
                .then(if (searching) Modifier.clearAndSetSemantics {} else Modifier)
                .layerBackdrop(backdrop)
                .background(colorResource(com.hypermax.common.R.color.hc_os4_page)),
            beyondViewportPageCount = 2,
            userScrollEnabled = !searching,
            overscrollEffect = null,
        ) { page ->
            when (page) {
                0 -> HomeList(
                    activity, refresh, with(density) { headerHeight.toDp() }, clearance,
                    Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
                ) { searching = true }
                1 -> AndroidFragment<SettingsPageFragment>(Modifier.fillMaxSize()) { bindPage(it, inset) }
                2 -> AndroidFragment<AboutPageFragment>(Modifier.fillMaxSize()) { bindPage(it, inset) }
            }
        }
        if (searching) {
            GlassNavigationEvents(activity) { HomeSearch { searching = false } }
        } else {
            GlassTopAppBar(
                title = stringResource(com.hypermax.core.R.string.app_name),
                modifier = Modifier.offset {
                    IntOffset((pager.getOffsetDistanceInPages(0) * pager.layoutInfo.pageSize).roundToInt(), 0)
                }.onSizeChanged { headerHeight = it.height },
                isContentScrolled = true,
                progressiveBlur = remember { MiuiBlurUtils.isEffectEnable(activity) },
                backdrop = backdrop,
                scrollBehavior = scroll,
                actions = {
                    GlassIconButton(onClick = { DialogHelper.showRestartDialog(activity) }) {
                        Icon(remember { DrawablePainter(activity.getDrawable(com.hypermax.core.R.drawable.ic_reboot_small)!!) },
                            stringResource(R.string.hyperceiler_restart_quick), Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    GlassIconButton(onClick = {
                        IntentUtils.goToCustomOrderDialog(activity, object : OnCompleteCallBack {
                            override fun refresh() { refresh++ }
                            override fun onDismiss() {}
                        })
                    }) {
                        Icon(remember { DrawablePainter(activity.getDrawable(R.drawable.ic_function_setting)!!) },
                            stringResource(R.string.custom_order_title), Modifier.size(40.dp))
                    }
                },
            )
            GlassNavigationBar(
                items = items,
                selectedIndex = pager.currentPage,
                onSelect = { page -> scope.launch { pager.animateScrollToPage(page) } },
                backdrop = backdrop,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = margin)
                    .size(dimensionResource(R.dimen.switch_view_width), height),
                defaultWindowInsetsPadding = false,
                style = GlassDefaults.style(dark),
                shape = GlassShape(dimensionResource(R.dimen.os4_switch_card_view_radius)),
                visible = true,
                stroke = GlassEdgeStrokes.forTheme(dark),
                height = height,
                material = GlassMaterials.puredThinGlass(dark),
            )
        }
    }
}

// Settings and About retain their fan action bars until their content migrates.
private fun bindPage(fragment: Fragment, inset: Int) {
    fragment.requireView().doOnLayout { root ->
        root.findViewById<ActionBarView>(fan.appcompat.R.id.action_bar)?.let(::installGlassHeader)
        val list = root.findViewById<ViewGroup>(R.id.scrollview)
            ?: root.findViewById<ViewGroup>(fan.preference.R.id.recycler_view)
            ?: return@doOnLayout
        list.clipToPadding = false
        list.updatePadding(bottom = list.paddingBottom + inset)
    }
}
