package com.cashflow.core.ui.branding

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cashflow.core.branding.InstitutionBrandCatalog
import com.cashflow.core.ui.R

/**
 * Offline institution / UPI brand badge. Resolves bundled vector drawables by catalog key;
 * falls back to a monochrome letter badge when unknown. Never fetches icons over the network.
 */
@Composable
fun InstitutionBrandIcon(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    institutionName: String? = null,
    senderOrSourceCode: String? = null,
    packageName: String? = null,
    contentDescription: String? = null,
) {
    val brand = remember(institutionName, senderOrSourceCode, packageName) {
        InstitutionBrandCatalog.resolve(
            institutionName = institutionName,
            senderOrSourceCode = senderOrSourceCode,
            packageName = packageName,
        )
    }
    val drawableRes = brand?.let { brandDrawableRes(it.iconKey) }
    val a11y = contentDescription
        ?: brand?.displayName
        ?: institutionName
        ?: senderOrSourceCode
        ?: "Account"

    if (drawableRes != null) {
        Image(
            painter = painterResource(drawableRes),
            contentDescription = a11y,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.22f))
                .semantics { this.contentDescription = a11y },
        )
    } else {
        val letters = remember(institutionName, senderOrSourceCode) {
            fallbackLetters(institutionName, senderOrSourceCode)
        }
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(size * 0.22f))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .semantics { this.contentDescription = a11y },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = letters,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.32f).sp,
                maxLines = 1,
            )
        }
    }
}

@DrawableRes
internal fun brandDrawableRes(iconKey: String): Int? = when (iconKey) {
    "hdfc" -> R.drawable.ic_brand_hdfc
    "icici" -> R.drawable.ic_brand_icici
    "sbi" -> R.drawable.ic_brand_sbi
    "sbi_card" -> R.drawable.ic_brand_sbi_card
    "axis" -> R.drawable.ic_brand_axis
    "kotak" -> R.drawable.ic_brand_kotak
    "idfc" -> R.drawable.ic_brand_idfc
    "yes" -> R.drawable.ic_brand_yes
    "indusind" -> R.drawable.ic_brand_indusind
    "pnb" -> R.drawable.ic_brand_pnb
    "bob" -> R.drawable.ic_brand_bob
    "canara" -> R.drawable.ic_brand_canara
    "federal" -> R.drawable.ic_brand_federal
    "union" -> R.drawable.ic_brand_union
    "indian" -> R.drawable.ic_brand_indian
    "rbl" -> R.drawable.ic_brand_rbl
    "au" -> R.drawable.ic_brand_au
    "hsbc" -> R.drawable.ic_brand_hsbc
    "sc" -> R.drawable.ic_brand_sc
    "citi" -> R.drawable.ic_brand_citi
    "amex" -> R.drawable.ic_brand_amex
    "onecard" -> R.drawable.ic_brand_onecard
    "fi" -> R.drawable.ic_brand_fi
    "jupiter" -> R.drawable.ic_brand_jupiter
    "slice" -> R.drawable.ic_brand_slice
    "bajaj" -> R.drawable.ic_brand_bajaj
    "phonepe" -> R.drawable.ic_brand_phonepe
    "gpay" -> R.drawable.ic_brand_gpay
    "paytm" -> R.drawable.ic_brand_paytm
    "bhim" -> R.drawable.ic_brand_bhim
    "cred" -> R.drawable.ic_brand_cred
    "amazonpay" -> R.drawable.ic_brand_amazonpay
    "mobikwik" -> R.drawable.ic_brand_mobikwik
    "freecharge" -> R.drawable.ic_brand_freecharge
    "bharatpe" -> R.drawable.ic_brand_bharatpe
    "fampay" -> R.drawable.ic_brand_fampay
    "airtel" -> R.drawable.ic_brand_airtel
    "jiopay" -> R.drawable.ic_brand_jiopay
    "navi" -> R.drawable.ic_brand_navi
    "pluxee" -> R.drawable.ic_brand_pluxee
    "sodexo" -> R.drawable.ic_brand_sodexo
    "zeta" -> R.drawable.ic_brand_zeta
    "edenred" -> R.drawable.ic_brand_edenred
    "generic" -> R.drawable.ic_brand_generic
    else -> null
}

private fun fallbackLetters(institutionName: String?, senderOrSourceCode: String?): String {
    val raw = (institutionName ?: senderOrSourceCode ?: "?").trim()
    if (raw.isEmpty()) return "?"
    val parts = raw.split(Regex("\\s+|[_-]+")).filter { it.isNotBlank() }
    return when {
        parts.size >= 2 -> "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
        raw.length >= 2 -> raw.take(2).uppercase()
        else -> raw.take(1).uppercase()
    }
}
