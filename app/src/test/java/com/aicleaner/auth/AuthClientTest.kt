package com.aicleaner.auth

import org.junit.Assert.*
import org.junit.Test

class AuthClientTest {

    @Test
    fun `parseSession reads token, account and quota`() {
        val session = AuthClient.parseSession(
            """{"token":"abc","isNew":true,"user":{"email":"a@b.c","name":"A","picture":""},
               "quota":{"remaining":1000,"total":1000,"isPremium":true,"resetAt":"2026-12-13T00:00:00.000Z"}}"""
        )

        assertEquals("abc", session.token)
        assertEquals(Account(email = "a@b.c", name = "A"), session.account)
        assertEquals(1000, session.quota?.remaining)
        assertTrue(session.quota?.isPremium == true)
    }

    @Test
    fun `parseSession works without quota`() {
        val session = AuthClient.parseSession("""{"token":"abc","user":{"email":"a@b.c"}}""")

        assertNull(session.quota)
        assertEquals("", session.account.name)
    }

    @Test
    fun `parseError keeps the server error code`() {
        val error = AuthClient.parseError(503, """{"error":"auth_not_configured","message":"nope"}""")

        assertEquals("auth_not_configured", error.code)
        assertEquals("nope", error.message)
    }

    @Test
    fun `parseError falls back to the http status for non-json bodies`() {
        val error = AuthClient.parseError(502, "<html>Bad Gateway</html>")

        assertEquals("http_502", error.code)
        assertEquals("Server error 502", error.message)
    }
}
