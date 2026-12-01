package com.cashflow.core.database.converter

import androidx.room.TypeConverter
import com.cashflow.core.money.CurrencyCode
import com.cashflow.core.security.SecurityEventSeverity
import com.cashflow.core.security.SecurityEventType
import java.time.Instant

class DatabaseConverters {

    @TypeConverter
    fun fromInstant(value: Instant?): Long? = value?.toEpochMilli()

    @TypeConverter
    fun toInstant(epochMs: Long?): Instant? = epochMs?.let(Instant::ofEpochMilli)

    @TypeConverter
    fun fromCurrencyCode(value: CurrencyCode?): String? = value?.isoCode

    @TypeConverter
    fun toCurrencyCode(isoCode: String?): CurrencyCode? =
        isoCode?.let(CurrencyCode::fromIsoCode)

    @TypeConverter
    fun fromSecurityEventType(value: SecurityEventType?): String? = value?.name

    @TypeConverter
    fun toSecurityEventType(name: String?): SecurityEventType? =
        name?.let { enumValueOf<SecurityEventType>(it) }

    @TypeConverter
    fun fromSecurityEventSeverity(value: SecurityEventSeverity?): String? = value?.name

    @TypeConverter
    fun toSecurityEventSeverity(name: String?): SecurityEventSeverity? =
        name?.let { enumValueOf<SecurityEventSeverity>(it) }
}
