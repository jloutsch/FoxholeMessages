package dev.octoshrimpy.quik.interactor

import dev.octoshrimpy.quik.model.Conversation
import dev.octoshrimpy.quik.model.Recipient
import dev.octoshrimpy.quik.repository.ConversationRepository
import dev.octoshrimpy.quik.repository.SenderCategoryRuleRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * "Move to…" from the inbox and from a conversation's Details screen (#207) both go through this:
 * the conversation changes tab, and every recipient gets a sender rule so their next text sorts
 * the same way.
 */
class MoveConversationsToTabTest {

    private val calls = mutableListOf<String>()

    private val conversations = mapOf(
        7L to Conversation(id = 7).apply { recipients = listOf(Recipient(address = "60996")) },
        8L to Conversation(id = 8).apply { recipients = listOf(Recipient(address = "+15551234"), Recipient(address = "+15559876")) }
    )

    private val conversationRepo = Proxy.newProxyInstance(
        ConversationRepository::class.java.classLoader, arrayOf(ConversationRepository::class.java)
    ) { _, method, args ->
        when (method.name) {
            "updateCategoryOverride" -> { calls += "override:${args[0]}:${args[1]}"; null }
            "getConversation" -> (args[0] as? Long)?.let(conversations::get)
            else -> null
        }
    } as ConversationRepository

    private val ruleRepo = Proxy.newProxyInstance(
        SenderCategoryRuleRepository::class.java.classLoader, arrayOf(SenderCategoryRuleRepository::class.java)
    ) { _, method, args ->
        if (method.name == "setRule") calls += "rule:${args[0]}:${args[1]}"
        null
    } as SenderCategoryRuleRepository

    @Test
    fun movesTheConversationsAndRemembersEverySender() = runTest {
        MoveConversationsToTab(conversationRepo, ruleRepo)
            .perform(MoveConversationsToTab.Params(listOf(7L, 8L), "TRANSACTIONAL"))

        assertEquals(
            listOf(
                "override:[7, 8]:TRANSACTIONAL",
                "rule:60996:TRANSACTIONAL",
                "rule:+15551234:TRANSACTIONAL",
                "rule:+15559876:TRANSACTIONAL"
            ),
            calls
        )
    }

    @Test
    fun aConversationThatIsGoneStillGetsNoRule() = runTest {
        MoveConversationsToTab(conversationRepo, ruleRepo)
            .perform(MoveConversationsToTab.Params(listOf(99L), "PROMOTIONAL"))

        assertEquals(listOf("override:[99]:PROMOTIONAL"), calls)
    }
}
