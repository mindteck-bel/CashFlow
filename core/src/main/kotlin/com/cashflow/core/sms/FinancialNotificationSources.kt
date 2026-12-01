package com.cashflow.core.sms

enum class NotificationSourceCategory(
    val title: String,
    val description: String,
) {
    SMS_APPS(
        title = "SMS & Messaging Apps",
        description = "Standard Android & OEM SMS apps that deliver bank, card, and UPI text alerts",
    ),
    UPI_AND_WALLETS(
        title = "UPI & Digital Wallets",
        description = "Direct payment alerts from Google Pay, PhonePe, Paytm, BHIM, CRED, Amazon Pay, and wallets",
    ),
    BANKS_AND_CARDS(
        title = "Bank & Card Apps",
        description = "Official mobile banking, credit card, and neobank push transaction alerts",
    ),
}

data class FinancialNotificationSource(
    val packageName: String,
    val displayName: String,
    val category: NotificationSourceCategory,
    val canonicalSenderCode: String,
    val isSmsApp: Boolean = false,
)

data class NotificationCapturePreferences(
    val enabledCategories: Set<NotificationSourceCategory> = NotificationSourceCategory.entries.toSet(),
    val disabledPackages: Set<String> = emptySet(),
) {
    fun isCategoryEnabled(category: NotificationSourceCategory): Boolean = category in enabledCategories

    fun isPackageEnabled(packageName: String): Boolean {
        val source = FinancialNotificationSourceCatalog.findByPackageName(packageName) ?: return false
        return source.category in enabledCategories && packageName !in disabledPackages
    }

    fun isPackageAllowed(packageName: String): Boolean = isPackageEnabled(packageName)
}

/**
 * Curated, privacy-first allowlist of standard Android/OEM SMS apps and Indian UPI, bank,
 * credit card, and wallet apps.
 *
 * Personal chat and social media apps (WhatsApp, Telegram, Signal, Instagram, etc.) are
 * intentionally excluded and never inspected by CashFlow.
 */
object FinancialNotificationSourceCatalog {

    val defaultSources: List<FinancialNotificationSource> = listOf(
        // Standard Android & OEM SMS apps
        FinancialNotificationSource(
            packageName = "com.google.android.apps.messaging",
            displayName = "Google Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.samsung.android.messaging",
            displayName = "Samsung Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.android.mms",
            displayName = "Android Messages (AOSP)",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.android.messaging",
            displayName = "Android Messaging",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.oneplus.mms",
            displayName = "OnePlus Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.miui.mms",
            displayName = "Xiaomi / MIUI Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.coloros.mms",
            displayName = "OPPO / Realme Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.vivo.message",
            displayName = "Vivo Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.motorola.messaging",
            displayName = "Motorola Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.sonyericsson.conversations",
            displayName = "Sony Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.oplus.mms",
            displayName = "OnePlus / OPPO Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.nothing.mms",
            displayName = "Nothing Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.hihonor.mms",
            displayName = "Honor Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),
        FinancialNotificationSource(
            packageName = "com.transsion.mms",
            displayName = "Tecno / Infinix Messages",
            category = NotificationSourceCategory.SMS_APPS,
            canonicalSenderCode = "SMS",
            isSmsApp = true,
        ),

        // Major Indian UPI & Digital Wallets
        FinancialNotificationSource(
            packageName = "com.google.android.apps.nbu.paisa.user",
            displayName = "Google Pay",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "GPAY",
        ),
        FinancialNotificationSource(
            packageName = "com.phonepe.app",
            displayName = "PhonePe",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "PHONPE",
        ),
        FinancialNotificationSource(
            packageName = "net.one97.paytm",
            displayName = "Paytm",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "PAYTM",
        ),
        FinancialNotificationSource(
            packageName = "in.org.npci.upiapp",
            displayName = "BHIM UPI",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "BHIMUPI",
        ),
        FinancialNotificationSource(
            packageName = "com.dreamplug.androidapp",
            displayName = "CRED",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "CRED",
        ),
        FinancialNotificationSource(
            packageName = "in.amazon.mShop.android.shopping",
            displayName = "Amazon Pay",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "AMZPAY",
        ),
        FinancialNotificationSource(
            packageName = "com.mobikwik_new",
            displayName = "MobiKwik",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "MBKWIK",
        ),
        FinancialNotificationSource(
            packageName = "com.freecharge.android",
            displayName = "Freecharge",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "FREECH",
        ),
        FinancialNotificationSource(
            packageName = "com.bharatpe.app",
            displayName = "BharatPe",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "BHARATPE",
        ),
        FinancialNotificationSource(
            packageName = "in.fampay.app",
            displayName = "FamPay",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "FAMPAY",
        ),
        FinancialNotificationSource(
            packageName = "com.myairtelapp",
            displayName = "Airtel Thanks / Payments Bank",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "AIRTEL",
        ),
        FinancialNotificationSource(
            packageName = "com.jio.myjio",
            displayName = "JioPay",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "JIOPAY",
        ),
        FinancialNotificationSource(
            packageName = "com.naviapp",
            displayName = "Navi UPI",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "NAVI",
        ),
        FinancialNotificationSource(
            packageName = "com.slice.android",
            displayName = "Slice UPI",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "SLICE",
        ),
        FinancialNotificationSource(
            packageName = "com.sbi.upi",
            displayName = "BHIM SBI Pay",
            category = NotificationSourceCategory.UPI_AND_WALLETS,
            canonicalSenderCode = "SBIUPI",
        ),

        // Major Indian Bank, Neobank & Credit Card Apps
        FinancialNotificationSource(
            packageName = "com.snapwork.hdfc",
            displayName = "HDFC Bank MobileBanking",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "HDFCBK",
        ),
        FinancialNotificationSource(
            packageName = "com.hdfcbank.android.now",
            displayName = "HDFC Bank App",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "HDFCBK",
        ),
        FinancialNotificationSource(
            packageName = "com.hdfcbank.payzapp",
            displayName = "HDFC PayZapp",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "HDFCBK",
        ),
        FinancialNotificationSource(
            packageName = "com.csam.icici.bank.imobile",
            displayName = "ICICI iMobile Pay",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "ICICIB",
        ),
        FinancialNotificationSource(
            packageName = "com.sbi.lotusintouch",
            displayName = "SBI YONO",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "SBIINB",
        ),
        FinancialNotificationSource(
            packageName = "com.sbi.SBIFreedomPlus",
            displayName = "SBI YONO Lite",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "SBIINB",
        ),
        FinancialNotificationSource(
            packageName = "com.sbicard.android",
            displayName = "SBI Card",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "SBICRD",
        ),
        FinancialNotificationSource(
            packageName = "com.axis.mobile",
            displayName = "Axis Mobile",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "AXISBK",
        ),
        FinancialNotificationSource(
            packageName = "com.msf.kbank.mobile",
            displayName = "Kotak Mobile Banking",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "KOTAKB",
        ),
        FinancialNotificationSource(
            packageName = "com.kotak.bank.android",
            displayName = "Kotak811",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "KOTAKB",
        ),
        FinancialNotificationSource(
            packageName = "com.idfcfirstbank.optimus",
            displayName = "IDFC FIRST Bank",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "IDFCFB",
        ),
        FinancialNotificationSource(
            packageName = "com.fss.indus",
            displayName = "IndusMobile (IndusInd)",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "INDUSB",
        ),
        FinancialNotificationSource(
            packageName = "com.indusind.indie",
            displayName = "INDIE by IndusInd",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "INDUSB",
        ),
        FinancialNotificationSource(
            packageName = "indwin.c3.shareapp",
            displayName = "Slice",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "SLICE",
        ),
        FinancialNotificationSource(
            packageName = "money.jupiter",
            displayName = "Jupiter",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "JUPITR",
        ),
        FinancialNotificationSource(
            packageName = "com.epifi.paisa",
            displayName = "Fi Money",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "FIMONY",
        ),
        FinancialNotificationSource(
            packageName = "com.rblbank.mobank",
            displayName = "RBL MoBank",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "RBLBNK",
        ),
        FinancialNotificationSource(
            packageName = "com.yesbank.yesiris",
            displayName = "Yes Bank iris",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "YESBNK",
        ),
        FinancialNotificationSource(
            packageName = "com.fedmobile",
            displayName = "Federal Bank FedMobile",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "FEDBNK",
        ),
        FinancialNotificationSource(
            packageName = "com.bankofbaroda.mconnect",
            displayName = "Bank of Baroda bob World",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "BOBTXN",
        ),
        FinancialNotificationSource(
            packageName = "com.Version1",
            displayName = "PNB ONE",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "PNBSMS",
        ),
        FinancialNotificationSource(
            packageName = "com.canarabank.mobility",
            displayName = "Canara ai1",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "CANBNK",
        ),
        FinancialNotificationSource(
            packageName = "com.infrasofttech.indianbank",
            displayName = "Indian Bank IndOASIS",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "INDBNK",
        ),
        FinancialNotificationSource(
            packageName = "com.unionbank.ecommerce.mobile.android",
            displayName = "Union Bank Vyom",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "UNIONB",
        ),
        FinancialNotificationSource(
            packageName = "com.aubank.aubank0101",
            displayName = "AU 0101",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "AUBANK",
        ),
        FinancialNotificationSource(
            packageName = "com.fpl.onecard",
            displayName = "OneCard",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "ONECARD",
        ),
        FinancialNotificationSource(
            packageName = "com.americanexpress.android.acctsvcs.in",
            displayName = "American Express India",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "AMEXIN",
        ),
        FinancialNotificationSource(
            packageName = "com.bajajfinserv.app",
            displayName = "Bajaj Finserv",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "BAJFIN",
        ),
        FinancialNotificationSource(
            packageName = "in.co.bankofbaroda.mpassbook",
            displayName = "Bank of Baroda mPassbook",
            category = NotificationSourceCategory.BANKS_AND_CARDS,
            canonicalSenderCode = "BOBTXN",
        ),
    )

    private val byPackageName: Map<String, FinancialNotificationSource> =
        defaultSources.associateBy { it.packageName }

    fun findByPackageName(packageName: String): FinancialNotificationSource? =
        byPackageName[packageName]

    fun sourcesByCategory(category: NotificationSourceCategory): List<FinancialNotificationSource> =
        defaultSources.filter { it.category == category }
}
