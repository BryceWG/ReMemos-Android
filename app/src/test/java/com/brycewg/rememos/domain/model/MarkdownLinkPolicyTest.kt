package com.brycewg.rememos.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownLinkPolicyTest {
    @Test
    fun allowsHttpHttpsAndMailtoOnly() {
        assertTrue(isAllowedExternalUri("https://example.com/path?q=1"))
        assertTrue(isAllowedExternalUri("http://example.com"))
        assertTrue(isAllowedExternalUri("mailto:user@example.com"))

        assertFalse(isAllowedExternalUri("javascript:alert(1)"))
        assertFalse(isAllowedExternalUri("file:///data/data/secret"))
        assertFalse(isAllowedExternalUri("content://provider/item"))
        assertFalse(isAllowedExternalUri("rememos://internal"))
        assertFalse(isAllowedExternalUri("https:///missing-host"))
        assertFalse(isAllowedExternalUri(""))
        assertFalse(isAllowedExternalUri("not a uri"))
    }
}
