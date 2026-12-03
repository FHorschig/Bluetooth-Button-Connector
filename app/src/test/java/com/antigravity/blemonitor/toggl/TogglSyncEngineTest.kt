package com.antigravity.blemonitor.toggl

import com.antigravity.blemonitor.data.TogglAccountConfig
import com.antigravity.blemonitor.data.TogglStartRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout

class TogglSyncEngineTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val timeout: Timeout = Timeout.millis(1_000)

    private fun configuredStore(name: String): TogglQueueStore {
        val store = TogglQueueStore(tempFolder.newFolder(name))
        store.saveConfig(TogglAccountConfig(apiToken = "tok", defaultWorkspaceId = 10L))
        return store
    }

    @Test
    fun drainsCompletedOfflineEntryAndStopsEarlierRemoteTimer() {
        val store = configuredStore("drain-ok")
        store.enqueueStart(TogglStartRequest(10L, "Offline", null, emptyList(), false, 200_000L))
        store.enqueueStop(10L, 260_000L)

        val calls = mutableListOf<String>()
        val api =
            TogglApiService(
                transport = { req ->
                    calls.add("${req.method} ${req.path}")
                    when (req.path) {
                        "/me/time_entries/current" ->
                            TogglApiResult.Success(
                                """{"id":5,"workspace_id":10,"start":"1970-01-01T00:01:40Z"}"""
                            )
                        else -> TogglApiResult.Success("""{"id":9}""")
                    }
                }
            )
        val outcome = TogglSyncEngine(api, clock = { 300_000L }).drainQueue(store)
        assertEquals(TogglSyncOutcome.SUCCESS, outcome)
        assertTrue(store.getQueue().isEmpty())
        assertEquals("Synced 1 Toggl action", store.syncState.value.lastMessage)
        assertEquals(3, calls.size)
    }

    @Test
    fun keepsQueueIntactOnRetryableAndAuthErrors() {
        val store = configuredStore("retry-auth")
        store.enqueueStart(TogglStartRequest(10L, "Work", null, emptyList(), false, 10_000L))

        val retryApi =
            TogglApiService(transport = { TogglApiResult.RetryableError("Offline", 503) })
        assertEquals(TogglSyncOutcome.RETRY, TogglSyncEngine(retryApi).drainQueue(store))
        assertEquals(1, store.getQueue().size)

        val authApi =
            TogglApiService(transport = { TogglApiResult.PermanentError("Bad token", 401) })
        assertEquals(TogglSyncOutcome.FAILURE, TogglSyncEngine(authApi).drainQueue(store))
        assertEquals(1, store.getQueue().size)
    }

    @Test
    fun dropsMalformedNonAuthOpOnPermanentError() {
        val store = configuredStore("perm-400")
        store.enqueueStart(TogglStartRequest(10L, "Bad", null, emptyList(), false, 10_000L))

        val badReqApi =
            TogglApiService(transport = { TogglApiResult.PermanentError("Bad body", 400) })
        assertEquals(TogglSyncOutcome.FAILURE, TogglSyncEngine(badReqApi).drainQueue(store))
        assertTrue(store.getQueue().isEmpty())
    }

    @Test
    fun convertsUploadedStartIntoStopWhenUserStoppedMidUpload() {
        val store = configuredStore("race")
        val uploaded =
            store.enqueueStart(
                TogglStartRequest(10L, "Live", null, emptyList(), false, 10_000L)
            )
        store.enqueueStop(10L, 40_000L)
        store.removeOpIfUnchanged(uploaded)
        assertEquals(1, store.getQueue().size)
        assertEquals(40_000L, store.getQueue().first().stopEpochMs)
    }
}
