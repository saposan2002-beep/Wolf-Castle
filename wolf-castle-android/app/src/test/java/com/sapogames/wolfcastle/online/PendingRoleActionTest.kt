package com.sapogames.wolfcastle.online

import com.sapogames.wolfcastle.PendingRoleAction
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class PendingRoleActionTest {
    @Test
    fun decodesTheDeployedMyPendingActionsRpcShape() {
        val action = Json.decodeFromString<PendingRoleAction>(
            """
            {
              "id": 42,
              "kind": "shot",
              "round": 3,
              "candidates": [
                "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
              ]
            }
            """.trimIndent()
        )

        assertEquals(42L, action.actionId)
        assertEquals("shot", action.kind)
        assertEquals(3, action.roundNo)
        assertEquals(2, action.candidates?.size)
        assertEquals("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", action.candidates?.first())
    }
}
