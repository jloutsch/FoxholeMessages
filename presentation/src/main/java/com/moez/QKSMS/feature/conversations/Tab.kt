/*
 * Copyright (C) 2026 Foxhole Messages contributors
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
package dev.octoshrimpy.quik.feature.conversations

import android.content.Context
import dev.octoshrimpy.quik.R
import dev.octoshrimpy.quik.util.Preferences

enum class Tab(val category: String?, val titleRes: Int) {
    PERSONAL("PERSONAL", R.string.tab_personal),
    TRANSACTIONS("TRANSACTIONAL", R.string.tab_transactions),
    PROMOTIONS("PROMOTIONAL", R.string.tab_promotions),
    STARRED(null, R.string.tab_starred),
}

/** The tab's name as shown in the inbox, including any name the user gave it. */
fun Tab.displayName(context: Context, prefs: Preferences): String =
    prefs.tabTitle(name).get().takeIf { it.isNotBlank() } ?: context.getString(titleRes)

/**
 * A stored category's name as the inbox shows it: its tab's name. Unclassified has no tab of its
 * own (it shows in Personal), so it keeps its own name.
 */
fun categoryDisplayName(context: Context, prefs: Preferences, category: String): String =
    Tab.values().firstOrNull { it.category == category }?.displayName(context, prefs)
        ?: context.getString(R.string.message_sorting_category_unclassified)

/**
 * The choices in the inbox's "Move to…" dialog: each tab a conversation can be moved to (category
 * to label), named as the inbox shows it. Starred is a per-message flag, not a category, so it
 * isn't one.
 */
fun moveToChoices(context: Context, prefs: Preferences): List<Pair<String, String>> =
    Tab.values().mapNotNull { tab -> tab.category?.let { it to tab.displayName(context, prefs) } }

/**
 * The tab's title with its count. Starred counts every starred message and always shows it (#77);
 * the other tabs count unread conversations and hide zero.
 */
fun Tab.badgeText(label: String, count: Long): String =
    if (count > 0 || this == Tab.STARRED) "$label ($count)" else label
