/*
 * Copyright (C) 2017 Moez Bhatti <moez.bhatti@gmail.com>
 *
 * This file is part of QKSMS.
 *
 * QKSMS is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * QKSMS is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with QKSMS.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.octoshrimpy.quik.mapper

import android.content.Context
import android.database.Cursor
import android.provider.ContactsContract.CommonDataKinds.Phone
import dev.octoshrimpy.quik.manager.PermissionManager
import dev.octoshrimpy.quik.model.Contact
import dev.octoshrimpy.quik.model.PhoneNumber
import javax.inject.Inject

class CursorToContactImpl @Inject constructor(
    private val context: Context,
    private val permissionManager: PermissionManager
) : CursorToContact {

    companion object {
        val URI = Phone.CONTENT_URI!!
        // No ACCOUNT_TYPE_AND_DATA_SET (or ACCOUNT_NAME/ACCOUNT_TYPE): Android 17 removes those
        // columns from contact data for apps targeting SDK 37, and asking for one fails the whole
        // query, which would leave every conversation showing bare numbers. Nothing read it.
        val PROJECTION = arrayOf(
                Phone._ID,
                Phone.LOOKUP_KEY,
                Phone.NUMBER,
                Phone.TYPE,
                Phone.LABEL,
                Phone.DISPLAY_NAME,
                Phone.PHOTO_URI,
                Phone.STARRED,
                Phone.CONTACT_LAST_UPDATED_TIMESTAMP
        )

        const val COLUMN_ID = 0
        const val COLUMN_LOOKUP_KEY = 1
        const val COLUMN_NUMBER = 2
        const val COLUMN_TYPE = 3
        const val COLUMN_LABEL = 4
        const val COLUMN_DISPLAY_NAME = 5
        const val COLUMN_PHOTO_URI = 6
        const val COLUMN_STARRED = 7
        const val CONTACT_LAST_UPDATED = 8
    }

    override fun map(from: Cursor) = Contact().apply {
        lookupKey = from.getString(COLUMN_LOOKUP_KEY)
        name = from.getString(COLUMN_DISPLAY_NAME) ?: ""
        photoUri = from.getString(COLUMN_PHOTO_URI)
        numbers = listOf(PhoneNumber(
                id = from.getLong(COLUMN_ID),
                address = from.getString(COLUMN_NUMBER) ?: "",
                type = Phone.getTypeLabel(context.resources, from.getInt(COLUMN_TYPE),
                        from.getString(COLUMN_LABEL)).toString(),
                contactLookupKey = lookupKey
        ))
        starred = from.getInt(COLUMN_STARRED) != 0
        lastUpdate = from.getLong(CONTACT_LAST_UPDATED)
    }

    override fun getContactsCursor(): Cursor? {
        return when (permissionManager.hasContacts()) {
            true -> context.contentResolver.query(URI, PROJECTION, null, null, null)
            false -> null
        }
    }

}
