package com.hypermax.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.hypermax.R
import com.hypermax.common.log.LogStatusManager
import com.hypermax.core.R as CoreR
import com.hypermax.dashboard.SubSettings
import com.hypermax.glass.DrawablePainter
import com.hypermax.home.banner.BannerBean
import com.hypermax.home.banner.BannerCallback
import com.hypermax.home.banner.HomePageBannerManager
import com.hypermax.home.helper.CantSeeAppsFragment
import com.hypermax.home.utils.HeaderManager
import com.hypermax.ui.HomePageActivity
import com.hypermax.utils.SettingLauncherHelper
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun HomeList(
    activity: HomePageActivity,
    refresh: Int,
    top: Dp,
    bottom: Dp,
    modifier: Modifier,
    onSearch: () -> Unit,
) {
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(activity) {
        val reload = Runnable { revision++ }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) reload.run()
        }
        activity.lifecycle.addObserver(observer)
        HomePageBannerManager.setRefreshCallback(reload)
        LogStatusManager.onHealthCheckDone(reload)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            HomePageBannerManager.setRefreshCallback(null)
        }
    }
    val headers = remember(refresh, revision) {
        HeaderManager.getDisplayHeaders(activity, HeaderManager.loadHomeHeaders(activity))
    }
    val banners = remember(revision) { HomePageBannerManager.getLocalBannerBeans(activity) }
    Column(
        modifier.verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = top, bottom = bottom + 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InputField(
            query = "", onQueryChange = {}, onSearch = {}, expanded = false,
            onExpandedChange = { if (it) onSearch() },
            label = stringResource(R.string.miuix_appcompat_search_input_description),
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        )
        for (banner in banners) key(banner.id) { HomeBanner(banner) }
        if (headers.isNotEmpty()) Card(Modifier.fillMaxWidth()) {
            for (header in headers) key(header.id) { AppRow(header) }
        }
        if (HeaderManager.shouldShowCantSeeAppsGuide(activity)) {
            Text(stringResource(CoreR.string.preference_recommend_tip), Modifier.padding(start = 16.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp)
            Card(Modifier.fillMaxWidth()) {
                Text(
                    stringResource(CoreR.string.help_cant_see_apps_guide),
                    Modifier.fillMaxWidth().clickable {
                        SettingLauncherHelper.onStartSettingsForArguments(
                            activity, SubSettings::class.java, CantSeeAppsFragment::class.java.name,
                            CoreR.string.help_cant_see_apps_title,
                        )
                    }.padding(horizontal = 16.dp, vertical = 14.dp),
                    color = MiuixTheme.colorScheme.primary, fontSize = 17.sp,
                )
            }
        }
    }
}

@Composable
private fun AppRow(header: Header) {
    val context = LocalContext.current
    val res = context.resources
    val pkg = header.getSummary(res).toString()
    val size = res.getDimensionPixelSize(R.dimen.header_icon_size)
    val info by produceState(IconTitleLoader.getCached(context, pkg, size), pkg, size) {
        IconTitleLoader.load(context, pkg, size) { value = it }
    }
    Row(
        Modifier.fillMaxWidth().clickable {
            SubSettingLauncher(context).setDestination(header.fragment)
                .setTitleText(header.title).setTitleRes(header.titleRes)
                .setArguments(header.fragmentArguments).setInflatedXml(header.inflatedXml)
                .setIsSecondLayerPage(true).launch()
        }.heightIn(min = 70.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Image(remember(info) { DrawablePainter(info?.icon() ?: context.getDrawable(header.iconRes)!!) },
            null, Modifier.size(dimensionResource(R.dimen.header_icon_size)))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text((info?.label() ?: header.getTitle(res)).toString(), Modifier.weight(1f, fill = false),
                    fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (info?.hyperOsRuntime() == true) {
                    Text(stringResource(R.string.hyperos_runtime_label),
                        Modifier.padding(start = 8.dp).background(colorResource(R.color.hyperos_runtime_label_background),
                            RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                        color = colorResource(R.color.hyperos_runtime_label_foreground), fontSize = 11.sp)
                }
            }
            Text(pkg, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp)
        }
        Icon(
            rememberSymbolPainter(MiuixIcons.Symbol.ChevronForward, defaultSize = 16.dp), null,
            tint = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.4f),
        )
    }
}

@Composable
private fun HomeBanner(banner: BannerBean) {
    val context = LocalContext.current
    val background = remember(banner.backgroundColorResId) {
        DrawablePainter(context.getDrawable(banner.backgroundColorResId)!!)
    }
    Row(
        Modifier.fillMaxWidth().paint(background, sizeToIntrinsics = false, contentScale = ContentScale.FillBounds)
            .clickable(enabled = !banner.action.isNullOrEmpty() || !banner.url.isNullOrEmpty()) {
                BannerCallback().open(context, banner)
            }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (banner.iconResId != -1) {
            Image(remember(banner.iconResId) { DrawablePainter(context.getDrawable(banner.iconResId)!!) },
                null, Modifier.size(38.dp))
        }
        Column {
            banner.title?.let { Text(it, color = colorResource(banner.titleColorResId), fontSize = 17.sp) }
            banner.summary?.let { Text(it, color = colorResource(banner.subTitleColorResId), fontSize = 14.sp) }
        }
    }
}
