package com.aicleaner.history

import com.aicleaner.ai.provider.Message
import com.aicleaner.viewmodel.AgentMessageKind
import com.aicleaner.viewmodel.ChatMessage
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChatHistoryStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun store() = ChatHistoryStore(File(tmp.root, "chats"))

    private fun session(id: String, updatedAt: Long = 1000L) = ChatSession(
        id = id,
        title = "Scan HP gw",
        updatedAt = updatedAt,
        messages = listOf(
            ChatMessage.Agent(text = "Halo!", timestamp = 1L, kind = AgentMessageKind.GREETING),
            ChatMessage.User(text = "Scan HP gw", timestamp = 2L),
            ChatMessage.Agent(text = "Gagal \"konek\"\nbaris dua", success = false, timestamp = 3L),
            ChatMessage.System(text = "info", timestamp = 4L)
        ),
        conversation = listOf(
            Message(role = "user", content = "Scan HP gw"),
            Message(role = "assistant", content = "Udah kelar")
        )
    )

    @Test
    fun `save then load returns the same session`() {
        val store = store()
        val saved = session("abc-123")
        store.save(saved)

        assertEquals(saved, store.load("abc-123"))
    }

    @Test
    fun `list is newest first with message counts`() {
        val store = store()
        store.save(session("old", updatedAt = 1000L))
        store.save(session("new", updatedAt = 2000L))

        val list = store.list()
        assertEquals(listOf("new", "old"), list.map { it.id })
        assertEquals(4, list.first().messageCount)
        assertEquals("Scan HP gw", list.first().title)
    }

    @Test
    fun `saving again replaces the session`() {
        val store = store()
        store.save(session("a"))
        store.save(session("a").copy(title = "Baru", updatedAt = 5000L))

        assertEquals(1, store.list().size)
        assertEquals("Baru", store.load("a")?.title)
    }

    @Test
    fun `delete removes the session`() {
        val store = store()
        store.save(session("a"))
        store.delete("a")

        assertNull(store.load("a"))
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun `empty store and unknown id are handled`() {
        val store = store()
        assertTrue(store.list().isEmpty())
        assertNull(store.load("nope"))
    }

    @Test
    fun `corrupt file is skipped`() {
        val store = store()
        store.save(session("good"))
        File(tmp.root, "chats/bad.json").writeText("{not json")

        assertEquals(listOf("good"), store.list().map { it.id })
        assertNull(store.load("bad"))
    }

    @Test
    fun `ids that are not safe file names are rejected`() {
        val store = store()
        store.save(session("../escape"))

        assertFalse(File(tmp.root, "escape.json").exists())
        assertNull(store.load("../escape"))
        assertTrue(store.list().isEmpty())
    }
}
