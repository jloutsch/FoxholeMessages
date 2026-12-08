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
package dev.octoshrimpy.quik.interactor

import dev.octoshrimpy.quik.repository.ConversationRepository
import dev.octoshrimpy.quik.repository.SenderCategoryRuleRepository
import javax.inject.Inject

/**
 * "Move to…": puts conversations in an inbox tab, and remembers the choice as a sender rule for
 * each of their recipients so future messages from them sort the same way. Shared by the inbox
 * (selected conversations) and a conversation's Details screen (#207), so the two can't drift apart.
 */
class MoveConversationsToTab @Inject constructor(
    private val conversationRepo: ConversationRepository,
    private val senderCategoryRuleRepo: SenderCategoryRuleRepository
) : Interactor<MoveConversationsToTab.Params>() {

    data class Params(val threadIds: List<Long>, val category: String)

    override suspend fun perform(params: Params) {
        conversationRepo.updateCategoryOverride(params.threadIds, params.category)
        params.threadIds.forEach { threadId ->
            conversationRepo.getConversation(threadId)?.recipients?.forEach { recipient ->
                senderCategoryRuleRepo.setRule(recipient.address, params.category)
            }
        }
    }
}
