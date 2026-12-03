package com.cashflow.core.branding

/**
 * Offline brand-key catalog for Indian banks and UPI apps.
 *
 * Maps institution names, SMS/notification sender codes, and UPI [sourceAppCode]
 * values onto stable icon keys bundled as monochrome badge drawables in `:core-ui`.
 * Unknown institutions resolve to null so callers can show a graceful letter fallback.
 */
object InstitutionBrandCatalog {

    data class BrandRef(
        val iconKey: String,
        val shortLabel: String,
        val displayName: String,
    )

    private val byIconKey: Map<String, BrandRef> = listOf(
        BrandRef("hdfc", "HD", "HDFC Bank"),
        BrandRef("icici", "IC", "ICICI Bank"),
        BrandRef("sbi", "SB", "State Bank of India"),
        BrandRef("sbi_card", "SC", "SBI Card"),
        BrandRef("axis", "AX", "Axis Bank"),
        BrandRef("kotak", "KT", "Kotak Mahindra Bank"),
        BrandRef("idfc", "ID", "IDFC FIRST Bank"),
        BrandRef("yes", "YB", "Yes Bank"),
        BrandRef("indusind", "II", "IndusInd Bank"),
        BrandRef("pnb", "PN", "Punjab National Bank"),
        BrandRef("bob", "BB", "Bank of Baroda"),
        BrandRef("canara", "CN", "Canara Bank"),
        BrandRef("federal", "FB", "Federal Bank"),
        BrandRef("union", "UB", "Union Bank of India"),
        BrandRef("indian", "IB", "Indian Bank"),
        BrandRef("rbl", "RB", "RBL Bank"),
        BrandRef("au", "AU", "AU Small Finance Bank"),
        BrandRef("hsbc", "HS", "HSBC"),
        BrandRef("sc", "SC", "Standard Chartered"),
        BrandRef("citi", "CI", "Citibank"),
        BrandRef("amex", "AX", "American Express"),
        BrandRef("onecard", "OC", "OneCard"),
        BrandRef("fi", "FI", "Fi Money"),
        BrandRef("jupiter", "JU", "Jupiter"),
        BrandRef("slice", "SL", "Slice"),
        BrandRef("bajaj", "BJ", "Bajaj Finserv"),
        BrandRef("phonepe", "PP", "PhonePe"),
        BrandRef("gpay", "GP", "Google Pay"),
        BrandRef("paytm", "PT", "Paytm"),
        BrandRef("bhim", "BH", "BHIM UPI"),
        BrandRef("cred", "CR", "CRED"),
        BrandRef("amazonpay", "AP", "Amazon Pay"),
        BrandRef("mobikwik", "MK", "MobiKwik"),
        BrandRef("freecharge", "FC", "Freecharge"),
        BrandRef("bharatpe", "BP", "BharatPe"),
        BrandRef("fampay", "FP", "FamPay"),
        BrandRef("airtel", "AT", "Airtel Payments Bank"),
        BrandRef("jiopay", "JP", "JioPay"),
        BrandRef("navi", "NV", "Navi"),
        BrandRef("pluxee", "PX", "Pluxee"),
        BrandRef("sodexo", "SX", "Sodexo"),
        BrandRef("zeta", "ZT", "Zeta"),
        BrandRef("edenred", "ED", "Edenred"),
    ).associateBy { it.iconKey }

    private val codeToIconKey: Map<String, String> = mapOf(
        "HDFCBK" to "hdfc", "HDFC" to "hdfc", "HDFCCC" to "hdfc",
        "ICICIB" to "icici", "ICICI" to "icici", "ICICIC" to "icici",
        "SBIINB" to "sbi", "SBIPSG" to "sbi", "CBSSBI" to "sbi", "SBIBNK" to "sbi",
        "SBIUPI" to "sbi", "ATMSBI" to "sbi", "SBI" to "sbi", "SBYONO" to "sbi",
        "SBICRD" to "sbi_card", "SBICAR" to "sbi_card",
        "AXISBK" to "axis", "AXISB" to "axis", "AXIS" to "axis", "AXISCC" to "axis",
        "KOTAKB" to "kotak", "KMBL" to "kotak", "KOTAK" to "kotak",
        "IDFCFB" to "idfc", "IDFCBK" to "idfc", "IDFC" to "idfc",
        "YESBNK" to "yes", "YESBK" to "yes", "YESB" to "yes",
        "INDUSB" to "indusind", "INDUS" to "indusind",
        "PNBSMS" to "pnb", "PNBBNK" to "pnb", "PUNBNK" to "pnb",
        "BOBTXN" to "bob", "BOBSMS" to "bob", "BARODA" to "bob", "BOBCRD" to "bob",
        "CANBNK" to "canara", "CANARA" to "canara",
        "FEDBNK" to "federal", "FEDERL" to "federal",
        "UNIONB" to "union", "UBOI" to "union", "UBIN" to "union",
        "INDBNK" to "indian", "INDNBK" to "indian",
        "RBLBNK" to "rbl", "RBLCRD" to "rbl",
        "AUBANK" to "au", "AUBNK" to "au",
        "HSBCIN" to "hsbc", "HSBC" to "hsbc",
        "SCBANK" to "sc", "STANCH" to "sc",
        "CITIBK" to "citi", "CITI" to "citi",
        "AMEXIN" to "amex", "AMEX" to "amex",
        "ONECARD" to "onecard", "ONECAR" to "onecard",
        "FIMONY" to "fi", "FIBANK" to "fi",
        "JUPITR" to "jupiter",
        "SLICE" to "slice", "SLICEI" to "slice",
        "BAJFIN" to "bajaj", "BAJAJF" to "bajaj", "BFLFIN" to "bajaj",
        "PHONPE" to "phonepe", "PHONEP" to "phonepe",
        "GPAY" to "gpay", "GOOGLP" to "gpay",
        "PAYTM" to "paytm", "PAYTMB" to "paytm", "PYTMBK" to "paytm", "PYTM" to "paytm",
        "BHIMUPI" to "bhim", "BHIM" to "bhim",
        "CRED" to "cred", "CREDIN" to "cred", "CREDCL" to "cred",
        "AMZPAY" to "amazonpay", "AZPAY" to "amazonpay", "AMZNP" to "amazonpay",
        "MBKWIK" to "mobikwik", "MOBIKW" to "mobikwik",
        "FREECH" to "freecharge",
        "BHARATPE" to "bharatpe",
        "FAMPAY" to "fampay",
        "AIRTEL" to "airtel",
        "JIOPAY" to "jiopay",
        "NAVI" to "navi", "NAVIFN" to "navi",
        "PLUXEE" to "pluxee",
        "SODEXO" to "sodexo", "SDXOIN" to "sodexo",
        "ZETA" to "zeta", "ZETAPY" to "zeta",
        "EDENRD" to "edenred",
    )

    private val nameHints: List<Pair<String, String>> = listOf(
        "HDFC" to "hdfc",
        "ICICI" to "icici",
        "SBI CARD" to "sbi_card",
        "STATE BANK" to "sbi",
        "SBI" to "sbi",
        "AXIS" to "axis",
        "KOTAK" to "kotak",
        "IDFC" to "idfc",
        "YES BANK" to "yes",
        "INDUSIND" to "indusind",
        "PUNJAB NATIONAL" to "pnb",
        "PNB" to "pnb",
        "BANK OF BARODA" to "bob",
        "BARODA" to "bob",
        "CANARA" to "canara",
        "FEDERAL" to "federal",
        "UNION BANK" to "union",
        "INDIAN BANK" to "indian",
        "RBL" to "rbl",
        "AU SMALL" to "au",
        "AU BANK" to "au",
        "HSBC" to "hsbc",
        "STANDARD CHARTERED" to "sc",
        "CITI" to "citi",
        "AMERICAN EXPRESS" to "amex",
        "AMEX" to "amex",
        "ONECARD" to "onecard",
        "FI MONEY" to "fi",
        "JUPITER" to "jupiter",
        "SLICE" to "slice",
        "BAJAJ" to "bajaj",
        "PHONEPE" to "phonepe",
        "GOOGLE PAY" to "gpay",
        "GPAY" to "gpay",
        "PAYTM" to "paytm",
        "BHIM" to "bhim",
        "CRED" to "cred",
        "AMAZON PAY" to "amazonpay",
        "MOBIKWIK" to "mobikwik",
        "FREECHARGE" to "freecharge",
        "BHARATPE" to "bharatpe",
        "FAMPAY" to "fampay",
        "AIRTEL" to "airtel",
        "JIOPAY" to "jiopay",
        "NAVI" to "navi",
        "PLUXEE" to "pluxee",
        "SODEXO" to "sodexo",
        "ZETA" to "zeta",
        "EDENRED" to "edenred",
    )

    fun resolve(
        institutionName: String? = null,
        senderOrSourceCode: String? = null,
        packageName: String? = null,
    ): BrandRef? {
        resolveCode(senderOrSourceCode)?.let { return it }
        resolveCode(packageNameToCode(packageName))?.let { return it }
        val name = institutionName?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        for ((hint, iconKey) in nameHints) {
            if (nameContainsHint(name, hint)) {
                return byIconKey[iconKey]
            }
        }
        return null
    }

    /** Whole-token matches only — avoids CRED matching CREDIT / UNION false positives. */
    private fun nameContainsHint(name: String, hint: String): Boolean {
        if (hint.contains(' ')) {
            return name.contains(hint)
        }
        val tokens = name.split(Regex("[^A-Z0-9]+")).filter { it.isNotEmpty() }
        return tokens.any { it == hint || it.startsWith(hint) && it.removePrefix(hint).all(Char::isDigit) }
    }

    fun resolveByIconKey(iconKey: String): BrandRef? = byIconKey[iconKey]

    fun allIconKeys(): Set<String> = byIconKey.keys

    private fun resolveCode(raw: String?): BrandRef? {
        val code = raw?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        val iconKey = codeToIconKey[code] ?: return null
        return byIconKey[iconKey]
    }

    private fun packageNameToCode(packageName: String?): String? = when (packageName?.lowercase()) {
        "com.google.android.apps.nbu.paisa.user" -> "GPAY"
        "com.phonepe.app" -> "PHONPE"
        "net.one97.paytm" -> "PAYTM"
        "in.org.npci.upiapp" -> "BHIMUPI"
        "com.dreamplug.androidapp" -> "CRED"
        "in.amazon.mShop.android.shopping" -> "AMZPAY"
        "com.mobikwik_new" -> "MBKWIK"
        "com.freecharge.android" -> "FREECH"
        "com.bharatpe.app" -> "BHARATPE"
        "in.fampay.app" -> "FAMPAY"
        "com.myairtelapp" -> "AIRTEL"
        "com.jio.myjio" -> "JIOPAY"
        "com.naviapp" -> "NAVI"
        "com.slice.android", "indwin.c3.shareapp" -> "SLICE"
        "com.sbi.upi" -> "SBIUPI"
        "com.snapwork.hdfc", "com.hdfcbank.android.now", "com.hdfcbank.payzapp" -> "HDFCBK"
        "com.csam.icici.bank.imobile" -> "ICICIB"
        "com.sbi.lotusintouch", "com.sbi.SBIFreedomPlus" -> "SBIINB"
        "com.sbicard.android" -> "SBICRD"
        "com.axis.mobile" -> "AXISBK"
        "com.msf.kbank.mobile", "com.kotak.bank.android" -> "KOTAKB"
        else -> null
    }
}
