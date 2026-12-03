package com.antigravity.blemonitor.toggl

import com.antigravity.blemonitor.data.TogglStartRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

class TogglApiClientTest {
    @get:Rule
    val timeout: Timeout = Timeout.millis(1_000)

    @Test
    fun fetchesAccountWorkspacesAndSortedProjectsOffline() {
        val meJson =
            """{"email":"dev@example.com","fullname":"Ada","default_workspace_id":10}"""
        val service =
            TogglApiService(
                transport = { req ->
                    when (req.path) {
                        "/me" -> TogglApiResult.Success(meJson)
                        "/me/workspaces" -> TogglApiResult.Success("""[{"id":10,"name":"Main"}]""")
                        "/workspaces/10/projects?active=true" ->
                            TogglApiResult.Success(
                                """[{"id":2,"name":"Zeta"},{"id":1,"name":"Alpha"}]"""
                            )
                        else -> TogglApiResult.PermanentError("Unexpected path ${req.path}", 404)
                    }
                }
            )
        val res = service.fetchAccountAndProjects("secret-token") as TogglApiResult.Success
        assertEquals("Ada", res.data.accountName)
        assertEquals(10L, res.data.defaultWorkspaceId)
        assertEquals(listOf("Alpha", "Zeta"), res.data.projects.map { it.name })
    }

    @Test
    fun parsesNullAndActiveCurrentTimeEntry() {
        val nullService = TogglApiService(transport = { TogglApiResult.Success("null") })
        val nullRes = nullService.getCurrentTimeEntry("tok") as TogglApiResult.Success
        assertNull(nullRes.data)

        val entryJson =
            """{"id":99,"workspace_id":10,"start":"2025-12-01T09:00:00Z","description":"Build"}"""
        val activeService = TogglApiService(transport = { TogglApiResult.Success(entryJson) })
        val active = (activeService.getCurrentTimeEntry("tok") as TogglApiResult.Success).data!!
        assertEquals(99L, active.id)
        assertEquals("Build", active.description)
    }

    @Test
    fun stopsTimeEntryViaPatchFallbackWhenPutReturnsPermanentError() {
        val calls = mutableListOf<String>()
        val service =
            TogglApiService(
                transport = { req ->
                    calls.add("${req.method} ${req.path}")
                    if (req.method == "PUT") {
                        TogglApiResult.PermanentError("Rejected", 400)
                    } else {
                        TogglApiResult.Success("{}")
                    }
                }
            )
        val res = service.stopTimeEntryAt("tok", TogglStopRequest(10L, 55L, 1_000L, 61_000L))
        assertTrue(res is TogglApiResult.Success)
        assertEquals(
            listOf(
                "PUT /workspaces/10/time_entries/55",
                "PATCH /workspaces/10/time_entries/55/stop"
            ),
            calls
        )
    }

    @Test
    fun createsCompletedEntryWithExactDurationAndMapsHttpStatuses() {
        var capturedBody = ""
        val service =
            TogglApiService(
                transport = { req ->
                    capturedBody = req.jsonBody.orEmpty()
                    TogglApiResult.Success("""{"id":777}""")
                }
            )
        val req = TogglStartRequest(10L, "Deep", 5L, listOf("focus"), true, 1_000_000L, 1_120_000L)
        val res = service.createTimeEntry("tok", req) as TogglApiResult.Success
        assertEquals(777L, res.data)
        assertTrue(capturedBody.contains("\"duration\":120"))
        assertTrue(
            UrlConnectionTogglTransport.mapHttpStatus(401, "") is TogglApiResult.PermanentError
        )
        assertTrue(
            UrlConnectionTogglTransport.mapHttpStatus(429, "") is TogglApiResult.RetryableError
        )
    }
}
