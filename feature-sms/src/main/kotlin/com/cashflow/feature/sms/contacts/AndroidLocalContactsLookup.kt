package com.cashflow.feature.sms.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.cashflow.core.intelligence.LocalContactEntry
import com.cashflow.core.intelligence.LocalContactsLookup
import com.cashflow.core.settings.AppPreferencesStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Strictly opt-in, read-only, 100% on-device contact lookup.
 *
 * Returns [emptyList] immediately unless BOTH:
 * 1. The user explicitly turned on Contact Matching in Privacy & Data settings, AND
 * 2. Android `READ_CONTACTS` runtime permission is currently granted.
 *
 * Contacts are never persisted, cached to disk, or logged.
 */
@Singleton
class AndroidLocalContactsLookup @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appPreferencesStore: AppPreferencesStore,
) : LocalContactsLookup {

    override suspend fun getContactsIfPermitted(): List<LocalContactEntry> {
        if (!appPreferencesStore.contactMatchingEnabled.value) {
            return emptyList()
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            return emptyList()
        }
        return withContext(Dispatchers.IO) {
            runCatching { queryLocalContacts() }.getOrDefault(emptyList())
        }
    }

    private fun queryLocalContacts(): List<LocalContactEntry> {
        val grouped = LinkedHashMap<String, LinkedHashSet<String>>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            null,
        )?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            if (nameIdx < 0 || numIdx < 0) return emptyList()
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx)?.trim().orEmpty()
                val number = cursor.getString(numIdx)?.trim().orEmpty()
                if (name.isEmpty()) continue
                val bucket = grouped.getOrPut(name) { LinkedHashSet() }
                if (number.isNotEmpty()) {
                    bucket += number
                }
            }
        }
        return grouped.entries.map { (name, numbers) ->
            LocalContactEntry(displayName = name, phoneNumbers = numbers.toList())
        }
    }
}
