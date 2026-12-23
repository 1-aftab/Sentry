package com.aesterisks.sentry.data.automation

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.util.Locale

/** Reads the phonebook for the contact importer. Sentry never dials. */
object ContactCaller {

    data class Contact(val name: String, val number: String)

    fun hasContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /**
     * Bulk-loads the phonebook (name + number, deduped by number) for the
     * Auto-Reply contact importer. Returns an empty list without READ_CONTACTS.
     * Must be called off the main thread.
     */
    fun loadPhoneContacts(context: Context): List<Contact> {
        if (!hasContactsPermission(context)) return emptyList()
        val resolver = context.contentResolver
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val byKey = LinkedHashMap<String, Contact>()
        try {
            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numberIdx = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val number = cursor.getString(numberIdx)?.trim().orEmpty()
                    if (name.isBlank() && number.isBlank()) continue
                    val key = number.filter { it.isDigit() }.ifBlank { name.lowercase(Locale.ROOT) }
                    if (key.isNotEmpty() && !byKey.containsKey(key)) {
                        byKey[key] = Contact(name, number)
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("ContactCaller", "Bulk contact query failed", e)
        }
        return byKey.values.toList()
    }
}
