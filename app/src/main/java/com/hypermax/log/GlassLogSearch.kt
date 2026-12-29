package com.hypermax.log

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.hypermax.R
import com.hypermax.glass.DrawablePainter
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SearchClearButton
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

internal class GlassLogSearch(activity: ComponentActivity, private val onChange: Runnable) : AbstractComposeView(activity) {
    private val state = TextFieldState()
    val query get() = state.text.toString()

    fun clear() = state.clearText()

    @Composable
    override fun Content() {
        LaunchedEffect(state) {
            snapshotFlow { query }.drop(1).collect { onChange.run() }
        }
        MiuixTheme(remember { ThemeController() }) {
            GlassTextField(
                state = state,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                label = stringResource(R.string.log_search_hint),
                useLabelAsPlaceholder = true,
                lineLimits = TextFieldLineLimits.SingleLine,
                insideMargin = DpSize(16.dp, 10.dp),
                cornerRadius = 24.dp,
                textStyle = MiuixTheme.textStyles.body1,
                leadingIcon = {
                    val icon = remember {
                        val attrs = context.obtainStyledAttributes(intArrayOf(fan.appcompat.R.attr.searchModeEditTextIcon))
                        val drawable = attrs.getDrawable(0)
                        attrs.recycle()
                        drawable?.let(::DrawablePainter)
                    }
                    if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.padding(start = 16.dp, end = 8.dp).size(20.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                },
                trailingIcon = {
                    if (query.isNotEmpty()) SearchClearButton(
                        onClick = { state.clearText() }, modifier = Modifier.padding(end = 12.dp).size(24.dp))
                },
            )
        }
    }
}
