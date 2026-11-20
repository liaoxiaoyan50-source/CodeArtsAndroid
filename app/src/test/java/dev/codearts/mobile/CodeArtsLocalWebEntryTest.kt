package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeArtsLocalWebEntryTest {
    @Test fun opensTheOfficialCliWebManagementRootOnItsDedicatedPort() {
        assertEquals(4097, CodeArtsLocalWebEntry.PORT)
        assertEquals("http://127.0.0.1:4097/", CodeArtsLocalWebEntry.HOME_URL)
    }

    @Test fun keepsOnlyTheLoopbackCodeArtsServiceOriginInsideTheLocalWebView() {
        assertTrue(CodeArtsLocalWebEntry.isLocalService("http", "127.0.0.1", 4097))
        assertTrue(CodeArtsLocalWebEntry.isLocalService("http", "localhost", 4097))
        assertFalse(CodeArtsLocalWebEntry.isLocalService("https", "127.0.0.1", 4097))
        assertFalse(CodeArtsLocalWebEntry.isLocalService("http", "192.168.1.10", 4097))
        assertFalse(CodeArtsLocalWebEntry.isLocalService("http", "127.0.0.1", 4096))
        assertFalse(CodeArtsLocalWebEntry.isLocalService("https", "devcloud.cn-north-4.huaweicloud.com", 443))
    }

    @Test fun doesNotEnableMdnsOrExposeTheLocalServiceToLan() {
        assertFalse(CodeArtsLocalWebEntry.ENABLE_MDNS)
        assertEquals("127.0.0.1", CodeArtsLocalWebEntry.BIND_HOST)
    }
}
