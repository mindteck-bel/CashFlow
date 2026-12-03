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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import com.cashflow.core.designsystem.theme.withTabularNumerals

/**
 * Single-line label for chips, buttons, short titles, dates, and amounts.
 *
 * Defaults to ellipsis (safe inside chips/buttons/rows). Set
 * [scrollWhenNeeded] for long financial period ranges that must stay fully
 * readable without wrapping.
 */
@Composable
fun CashFlowSingleLineText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null,
    allowEllipsis: Boolean = true,
    scrollWhenNeeded: Boolean = !allowEllipsis,
) {
    val scroll = rememberScrollState()
    val shouldScroll = scrollWhenNeeded && !allowEllipsis
    Text(
        text = text,
        style = style,
        color = color,
        fontWeight = fontWeight,
        fontSize = fontSize,
        textAlign = textAlign,
        maxLines = 1,
        softWrap = false,
        overflow = if (allowEllipsis) TextOverflow.Ellipsis else TextOverflow.Visible,
        modifier = if (shouldScroll) {
            modifier.horizontalScroll(scroll)
        } else {
            modifier
        },
    )
}

/**
 * Preformatted amount / numeric caption that always stays on one line with
 * tabular numerals. Prefer [com.cashflow.core.ui.components.MoneyText] when
 * you still have a [com.cashflow.core.money.Money] value.
 */
@Composable
fun CashFlowAmountText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = TextAlign.End,
    allowEllipsis: Boolean = true,
) {
    CashFlowSingleLineText(
        text = text,
        modifier = modifier,
        style = style.withTabularNumerals(),
        color = color,
        fontWeight = fontWeight,
        textAlign = textAlign,
        allowEllipsis = allowEllipsis,
        scrollWhenNeeded = false,
    )
}
