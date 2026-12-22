package com.brycewg.rememos.data.images

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageAuthStoreTest {
    @Test
    fun addsAuthorizationOnlyForSameOriginUrls() {
        val store = ImageAuthStore()
        store.update("https://memos.example.com", "secret")

        assertEquals(
            "Bearer secret",
            store.authorizationFor("https://memos.example.com/file/attachments/a.png"),
        )
        assertEquals(
            "Bearer secret",
            store.authorizationFor("HTTPS://MEMOS.EXAMPLE.COM:443/file/attachments/a.png"),
        )
        assertNull(store.authorizationFor("https://cdn.example.com/a.png"))
        assertNull(store.authorizationFor("http://memos.example.com/file/a.png"))
        assertNull(store.authorizationFor("https://memos.example.com:8443/file/a.png"))
    }

    @Test
    fun clearRemovesCredentials() {
        val store = ImageAuthStore()
        store.update("https://memos.example.com", "secret")
        store.clear()
        assertNull(store.authorizationFor("https://memos.example.com/file/a.png"))
    }
}
