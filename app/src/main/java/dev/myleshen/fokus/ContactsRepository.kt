package dev.myleshen.fokus

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ContactItem(val id: Long, val name: String, val starred: Boolean)

data class StarChange(val changedRawIds: Set<Long>, val alreadyStarred: Boolean)

class ContactsRepository(private val context: Context) {

    fun hasReadPermission(): Boolean = granted(Manifest.permission.READ_CONTACTS)

    fun hasWritePermission(): Boolean = granted(Manifest.permission.WRITE_CONTACTS)

    suspend fun search(query: String): List<ContactItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val selection = buildString {
            append(ContactsContract.Contacts.HAS_PHONE_NUMBER).append(" = 1")
            if (trimmed.isNotEmpty()) {
                append(" AND ").append(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                append(" LIKE ? ESCAPE '\\'")
            }
        }
        val args = if (trimmed.isEmpty()) null else arrayOf("%${escapeLike(trimmed)}%")
        val sort = "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC LIMIT 300"
        try {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.Contacts._ID,
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                    ContactsContract.Contacts.STARRED,
                ),
                selection,
                args,
                sort,
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
                val nameIndex = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                val starredIndex = cursor.getColumnIndexOrThrow(ContactsContract.Contacts.STARRED)
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            ContactItem(
                                cursor.getLong(idIndex),
                                cursor.getString(nameIndex) ?: "(No name)",
                                cursor.getInt(starredIndex) != 0,
                            ),
                        )
                    }
                }
            } ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    suspend fun star(contactId: Long): Result<StarChange> = withContext(Dispatchers.IO) {
        try {
            val contact = queryContact(contactId)
                ?: return@withContext Result.failure(IllegalStateException("Contact not found"))
            if (contact.starred) {
                return@withContext Result.success(StarChange(emptySet(), true))
            }

            val values = ContentValues().apply {
                put(ContactsContract.RawContacts.STARRED, 1)
            }
            var changed: Long? = null
            for (rawId in rawIdsForContact(contactId)) {
                val rows = try {
                    context.contentResolver.update(
                        ContactsContract.RawContacts.CONTENT_URI,
                        values,
                        "${ContactsContract.RawContacts._ID} = ?",
                        arrayOf(rawId.toString()),
                    )
                } catch (error: SecurityException) {
                    throw error
                } catch (_: Exception) {
                    0
                }
                if (rows > 0) {
                    changed = rawId
                    break
                }
            }
            if (changed != null) {
                Result.success(StarChange(setOf(changed), false))
            } else {
                Result.failure(readOnlyFailure(contact.name))
            }
        } catch (error: SecurityException) {
            Result.failure(error)
        }
    }

    suspend fun unstar(rawIds: Set<Long>): Result<Int> = withContext(Dispatchers.IO) {
        if (rawIds.isEmpty()) return@withContext Result.success(0)
        try {
            val values = ContentValues().apply { put(ContactsContract.RawContacts.STARRED, 0) }
            var rows = 0
            for (rawId in rawIds) {
                rows += context.contentResolver.update(
                    ContactsContract.RawContacts.CONTENT_URI,
                    values,
                    "${ContactsContract.RawContacts._ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                    arrayOf(rawId.toString()),
                )
            }
            Result.success(rows)
        } catch (error: SecurityException) {
            Result.failure(error)
        }
    }

    suspend fun rawIdsForContact(contactId: Long): Set<Long> = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.query(
                ContactsContract.RawContacts.CONTENT_URI,
                arrayOf(ContactsContract.RawContacts._ID),
                "${ContactsContract.RawContacts.CONTACT_ID} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                arrayOf(contactId.toString()),
                null,
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(ContactsContract.RawContacts._ID)
                buildSet {
                    while (cursor.moveToNext()) add(cursor.getLong(idIndex))
                }
            } ?: emptySet()
        } catch (_: SecurityException) {
            emptySet()
        }
    }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun queryContact(contactId: Long): ContactItem? = context.contentResolver.query(
        ContactsContract.Contacts.CONTENT_URI,
        arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.STARRED,
        ),
        "${ContactsContract.Contacts._ID} = ?",
        arrayOf(contactId.toString()),
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            ContactItem(
                cursor.getLong(0),
                cursor.getString(1) ?: "(No name)",
                cursor.getInt(2) != 0,
            )
        } else {
            null
        }
    }

    private fun readOnlyFailure(name: String): IllegalStateException =
        IllegalStateException("Could not allow $name (read-only contact)")

    private fun escapeLike(value: String): String = value
        .replace("\\", "\\\\")
        .replace("%", "\\%")
        .replace("_", "\\_")
}
