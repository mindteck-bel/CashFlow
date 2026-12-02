package com.cashflow.core.designsystem.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/**
 * Single-line label for chips, buttons, amounts, and dates.
 * Never wraps; uses ellipsis only when [allowEllipsis] is true, otherwise
 * scrolls horizontally so important financial text stays readable.
 */
@Composable
fun CashFlowSingleLineText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    allowEllipsis: Boolean = false,
    scrollWhenNeeded: Boolean = !allowEllipsis,
) {
    val scroll = rememberScrollState()
    Text(
        text = text,
        style = style,
        color = color,
        fontWeight = fontWeight,
        fontSize = fontSize,
        maxLines = 1,
        softWrap = false,
        overflow = if (allowEllipsis) TextOverflow.Ellipsis else TextOverflow.Visible,
        modifier = if (scrollWhenNeeded && !allowEllipsis) {
            modifier.horizontalScroll(scroll)
        } else {
            modifier
        },
    )
}
