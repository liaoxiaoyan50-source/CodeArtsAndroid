package dev.codearts.mobile

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerSessionTest {
    @Test fun createsNonemptySessionCredentials() {
        val (username, password) = ServerSession.create()
        assertTrue(username.startsWith("mobile-"))
        assertTrue(password.length >= 40)
        assertNotEquals(username, password)
    }

    @Test fun rotatesCredentials() {
        assertNotEquals(ServerSession.create(), ServerSession.create())
    }

    @Test fun clearsCredentials() {
        ServerSession.create()
        ServerSession.clear()
        assertNull(ServerSession.username)
        assertNull(ServerSession.password)
    }
}
