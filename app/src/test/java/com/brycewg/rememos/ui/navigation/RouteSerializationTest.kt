package com.brycewg.rememos.ui.navigation

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteSerializationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun allRoutesRoundTripThroughJson() {
        val stack: List<Route> = listOf(
            Route.Login,
            Route.Shell,
            Route.Detail("memos/sample-1"),
            Route.Editor(null),
            Route.Editor("memos/sample-2"),
        )

        val encoded = json.encodeToString(ListSerializer(Route.serializer()), stack)
        val decoded = json.decodeFromString(ListSerializer(Route.serializer()), encoded)

        assertEquals(stack, decoded)
        assertTrue(encoded.contains("\"type\":\"login\""))
        assertTrue(encoded.contains("\"type\":\"shell\""))
        assertTrue(encoded.contains("\"type\":\"detail\""))
        assertTrue(encoded.contains("\"type\":\"editor\""))
    }

    @Test
    fun editorNameDefaultsToNullAndRoundTrips() {
        val route = Route.Editor()

        assertEquals(null, route.name)

        val encoded = json.encodeToString(Route.serializer(), route)
        val decoded = json.decodeFromString(Route.serializer(), encoded)

        assertEquals(route, decoded)
    }
}
