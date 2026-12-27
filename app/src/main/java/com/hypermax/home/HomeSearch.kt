package com.hypermax.home

import android.database.sqlite.SQLiteException
import android.os.Bundle
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hypermax.R
import com.hypermax.dashboard.SubSettings
import com.hypermax.glass.DrawablePainter
import com.hypermax.home.utils.SearchHistorySPUtils
import com.hypermax.search.SearchHelper
import com.hypermax.search.data.ModEntity
import com.hypermax.utils.AppIconCache
import com.hypermax.utils.SettingLauncherHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val HISTORY = "tagSearchHistory"

@Composable
internal fun HomeSearch(close: () -> Unit) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf("") }
    val term = query.trim()
    val store = remember { SearchHistorySPUtils(context, "search_history") }
    var history by remember { mutableStateOf(store.loadDataList(HISTORY).toList()) }
    fun save() {
        if (term.isBlank()) return
        history = (history - term).takeLast(14) + term
        store.saveDataList(HISTORY, history)
    }
    val expand: (Boolean) -> Unit = { if (!it) close() }
    SearchBar(
        modifier = Modifier.fillMaxSize().background(colorResource(com.hypermax.common.R.color.hc_os4_page))
            .pointerInput(keyboard) { detectTapGestures { keyboard?.hide() } }
            .statusBarsPadding().imePadding().navigationBarsPadding(),
        expanded = true,
        onExpandedChange = expand,
        inputField = {
            InputField(query, { query = it }, { save(); keyboard?.hide() }, true, expand)
        },
        outsideEndAction = {
            Text(stringResource(R.string.miuix_appcompat_search_action_mode_cancel),
                Modifier.clickable(onClick = close).padding(12.dp), color = MiuixTheme.colorScheme.primary)
        },
    ) {
        if (term.isEmpty()) {
            if (history.isNotEmpty()) Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.search_history_description))
                    Text(stringResource(R.string.search_history_clear_description), Modifier.clickable {
                        store.removeDateList(HISTORY)
                        history = emptyList()
                    }, color = MiuixTheme.colorScheme.primary)
                }
                FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (entry in history.asReversed()) {
                        Text(entry, Modifier.background(MiuixTheme.colorScheme.surfaceContainerHigh, CircleShape)
                            .clickable { query = entry }.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
            }
        } else {
            val results by key(term) {
                produceState<List<ModEntity>?>(null) {
                    value = withContext(Dispatchers.IO) {
                        try {
                            SearchHelper.search(context, term)
                        } catch (_: SQLiteException) {
                            // An incomplete FTS expression can be invalid while typing.
                            emptyList()
                        }
                    }
                }
            }
            if (results == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            val groups = remember(results) { results.orEmpty().groupBy { it.groupName } }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(groups.values.toList()) { group ->
                    Card(Modifier.fillMaxWidth()) {
                        group.forEachIndexed { index, result ->
                            SearchRow(result, term, index == 0) { save() }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchRow(result: ModEntity, term: String, first: Boolean, save: () -> Unit) {
    val context = LocalContext.current
    val chinese = LocalConfiguration.current.locales[0].language == "zh"
    val title = remember(result.title, term, chinese) {
        buildAnnotatedString {
            append(result.title)
            val style = SpanStyle(color = Color(SearchHelper.MARK_COLOR_VIBRANT))
            val tokens = if (chinese) term.map { it.toString() } else listOf(term)
            for (token in tokens) {
                val index = result.title.indexOf(token, ignoreCase = true)
                if (index >= 0) addStyle(style, index, index + token.length)
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().clickable {
            val args = Bundle().apply {
                putString(":settings:fragment_args_key", result.key)
                putInt(":settings:fragment_resId", result.xmlResId)
            }
            SettingLauncherHelper.onStartSettingsForArguments(
                context, SubSettings::class.java, result.fragment, args, result.catTitleResId,
            )
            save()
        }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(36.dp)) {
            if (first && !result.groupName.isNullOrEmpty()) SearchIcon(result.groupName)
        }
        Column {
            Text(title, fontSize = 17.sp)
            result.breadcrumbs?.takeIf { '/' in it }?.let {
                Text(it, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun SearchIcon(group: String) {
    val context = LocalContext.current
    val icon = SearchHelper.getGroupIconMap()[group]
    val pkg = SearchHelper.getGroupPackageMap()[group]
    val size = with(LocalDensity.current) { 36.dp.roundToPx() }
    val drawable by key(group, size) {
        produceState(icon?.takeIf { it > 0 }?.let { context.getDrawable(it) }) {
            if (pkg != null && (value == null || icon == com.hypermax.core.R.drawable.ic_default)) {
                value = withContext(Dispatchers.IO) { AppIconCache.loadIcon(context, pkg, size) } ?: value
            }
        }
    }
    drawable?.let { Image(remember(it) { DrawablePainter(it) }, null, Modifier.fillMaxSize()) }
}
