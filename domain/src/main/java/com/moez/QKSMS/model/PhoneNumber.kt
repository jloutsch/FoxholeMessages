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
package dev.octoshrimpy.quik.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity
open class PhoneNumber(
    @PrimaryKey var id: Long = 0,
    // No longer filled (Android 17 removed the column for apps targeting SDK 37); kept so the
    // database schema doesn't change. Nothing reads it.
    var accountType: String? = "",
    var address: String = "",
    var type: String = "",
    var isDefault: Boolean = false,
    // The contact this number belongs to (was Contact.numbers in Realm)
    @ColumnInfo(index = true) var contactLookupKey: String = ""
)