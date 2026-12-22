package dev.landen.env.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Your contacts that have a phone number, read from the phone's own contacts when a shake command
 * needs them. Kept in memory for a few minutes, never saved, logged or sent.
 */
class PeopleSource(private val context: Context) {
    @Volatile private var cached: List<Person> = emptyList()
    @Volatile private var readAt = 0L

    fun allowed(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Empty when contacts aren't allowed or can't be read. */
    suspend fun load(): List<Person> = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext emptyList()
        val now = System.currentTimeMillis()
        if (cached.isNotEmpty() && now - readAt < KEEP_MS) return@withContext cached
        val list = runCatching { read() }.getOrDefault(emptyList())
        cached = list
        readAt = now
        list
    }

    private class Building(val name: String, val starred: Boolean) {
        val numbers = LinkedHashMap<String, PhoneNumber>()
    }

    private fun read(): List<Person> {
        val phone = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val columns = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.STARRED,
        )
        val people = LinkedHashMap<String, Building>()
        context.contentResolver.query(phone, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val number = c.getString(2)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val b = people.getOrPut(id) { Building(name, c.getInt(6) == 1) }
                // The same number saved by two accounts counts once.
                val key = c.getString(3) ?: PeopleMatcher.digits(number)
                val kind = when (c.getInt(4)) {
                    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE, ContactsContract.CommonDataKinds.Phone.TYPE_WORK_MOBILE -> PhoneNumber.Kind.Mobile
                    ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> PhoneNumber.Kind.Home
                    ContactsContract.CommonDataKinds.Phone.TYPE_WORK, ContactsContract.CommonDataKinds.Phone.TYPE_COMPANY_MAIN -> PhoneNumber.Kind.Work
                    else -> PhoneNumber.Kind.Other
                }
                val preferred = c.getInt(5) == 1
                if (key !in b.numbers || preferred) b.numbers[key] = PhoneNumber(number, kind, preferred)
            }
        }
        val nicknames = HashMap<String, MutableList<String>>()
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.CONTACT_ID, ContactsContract.CommonDataKinds.Nickname.NAME),
            "${ContactsContract.Data.MIMETYPE} = ?",
            arrayOf(ContactsContract.CommonDataKinds.Nickname.CONTENT_ITEM_TYPE),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val n = c.getString(1)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                nicknames.getOrPut(id) { ArrayList() } += n
            }
        }
        return people.map { (id, b) -> Person(id, b.name, nicknames[id].orEmpty(), b.numbers.values.toList(), b.starred) }
    }

    private companion object {
        const val KEEP_MS = 5 * 60_000L
    }
}
