package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficialWorkWebPolicyTest {
    @Test fun pointsToHuaweiCloudCodeArtsChatHome() {
        assertEquals(
            "https://devcloud.cn-north-4.huaweicloud.com/chat/home",
            OfficialWorkWebPolicy.HOME_URL,
        )
    }

    @Test fun keepsOfficialHuaweiCloudAndHuaweiLoginHostsInsideWebView() {
        assertTrue(OfficialWorkWebPolicy.shouldKeepInWebView("https", "devcloud.cn-north-4.huaweicloud.com"))
        assertTrue(OfficialWorkWebPolicy.shouldKeepInWebView("https", "auth.huaweicloud.com"))
        assertTrue(OfficialWorkWebPolicy.shouldKeepInWebView("https", "id1.cloud.huawei.com"))
    }

    @Test fun rejectsUnrelatedHostsAndLookalikeDomains() {
        assertFalse(OfficialWorkWebPolicy.shouldKeepInWebView("https", "example.com"))
        assertFalse(OfficialWorkWebPolicy.shouldKeepInWebView("https", "huaweicloud.com.attacker.example"))
        assertFalse(OfficialWorkWebPolicy.shouldKeepInWebView("https", "not-huawei.com"))
    }

    @Test fun requiresHttpsForCloudNavigation() {
        assertFalse(OfficialWorkWebPolicy.shouldKeepInWebView("http", "devcloud.cn-north-4.huaweicloud.com"))
        assertFalse(OfficialWorkWebPolicy.shouldKeepInWebView("file", "devcloud.cn-north-4.huaweicloud.com"))
    }
}
