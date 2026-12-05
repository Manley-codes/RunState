package com.runstate.mobile.music

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.ImagesApi
import com.spotify.android.appremote.api.PlayerApi
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.TestSpotifyAppRemote
import com.spotify.android.appremote.api.UserApi
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.client.CallResult
import com.spotify.protocol.client.RemoteClient
import com.spotify.protocol.client.ResultUtils
import com.spotify.protocol.client.Subscription
import com.spotify.protocol.types.Album
import com.spotify.protocol.types.Artist
import com.spotify.protocol.types.Capabilities
import com.spotify.protocol.types.Empty
import com.spotify.protocol.types.ImageUri
import com.spotify.protocol.types.PlayerOptions
import com.spotify.protocol.types.PlayerRestrictions
import com.spotify.protocol.types.PlayerState
import com.spotify.protocol.types.Track
import com.spotify.protocol.types.Types
import com.spotify.sdk.android.auth.AuthorizationResponse
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the production connection owner with controlled SDK callbacks, never real Spotify. */
@RunWith(AndroidJUnit4::class)
class SpotifyAppRemoteConnectionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private lateinit var preferences: SharedPreferences
    private lateinit var connector: ControlledConnector
    private lateinit var connection: SpotifyAppRemoteConnection

    @Before fun setUp() = onMain {
        // A dedicated injected test file; never RunState's actual Spotify settings or grant.
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        check(preferences.edit().clear().putString("authorized_client", CLIENT).commit())
        connector = ControlledConnector()
        connection = SpotifyAppRemoteConnection(context, connector, preferences, CLIENT)
    }

    @After fun tearDown() = onMain {
        if (::connection.isInitialized) connection.disconnect()
        if (::preferences.isInitialized) preferences.edit().clear().commit()
        context.deleteSharedPreferences(PREFERENCES)
    }

    @Test fun notLoggedInThenReturningFromSpotifyRetriesWithoutNewAuthorization() = onMain {
        connection.onForeground()
        connector.attempts.single().listener.onFailure(NotLoggedInException("Test session unavailable", null))
        assertTrue("A missing Spotify login is not revoked app consent", connection.hasRememberedAuthorization)
        assertEquals(SpotifyRemoteConnectionStatus.ERROR, connection.state.value.status)
        connection.onBackground()
        connection.onForeground()
        assertEquals(2, connector.attempts.size)
        assertFalse(connector.attempts.last().params.shouldShowAuthView())
        connector.succeed(1, FakeRemote().remote)
        assertTrue(connection.livePlayer.value.connected)
    }

    @Test fun playerOpenCanRetryTransientFailureWithoutStartingPlayback() = onMain {
        connection.onForeground()
        connector.attempts.single().listener.onFailure(IllegalStateException("Test service unavailable"))
        connection.connectSilently()
        assertEquals(2, connector.attempts.size)
        val fake = FakeRemote()
        connector.succeed(1, fake.remote)
        assertTrue(connection.livePlayer.value.connected)
        assertEquals("Test song", connection.livePlayer.value.title)
        assertTrue(connection.livePlayer.value.paused)
        assertEquals(0, fake.transportCalls)
    }

    @Test fun foregroundAndPlayerOpenShareOnePendingConnection() = onMain {
        connection.onForeground()
        repeat(4) { connection.connectSilently(); connection.onForeground() }
        assertEquals(1, connector.attempts.size)
        assertEquals(SpotifyRemoteConnectionStatus.CONNECTING, connection.state.value.status)
        assertTrue(connector.attempts.none { it.params.shouldShowAuthView() })
    }

    @Test fun noGrantAndExplicitDisconnectNeverSilentlyAuthorize() = onMain {
        preferences.edit().remove("authorized_client").commit()
        connection.onForeground()
        connection.connectSilently()
        assertTrue(connector.attempts.isEmpty())
        preferences.edit().putString("authorized_client", CLIENT).commit()
        connection.onForeground()
        assertEquals(1, connector.attempts.size)
        connection.disconnect()
        connection.onForeground()
        connection.connectSilently()
        assertFalse(connection.hasRememberedAuthorization)
        assertEquals(1, connector.attempts.size)
    }

    @Test fun genuineAuthorizationFailuresRequireExplicitPermissionAgain() = onMain {
        listOf(UserNotAuthorizedException("Test revoked grant", null),
            AuthenticationFailedException("Test client authentication", null)).forEach { failure ->
            preferences.edit().putString("authorized_client", CLIENT).commit()
            connection.onForeground()
            val attempt = connector.attempts.last()
            attempt.listener.onFailure(failure)
            assertFalse(connection.hasRememberedAuthorization)
            assertEquals(SpotifyRemoteConnectionStatus.NEEDS_AUTH, connection.state.value.status)
            val count = connector.attempts.size
            connection.onForeground()
            connection.connectSilently()
            assertEquals(count, connector.attempts.size)
        }
    }

    @Test fun backgroundCancelsAttemptAndOldCallbacksCannotOverwriteNewOne() = onMain {
        connection.onForeground()
        val old = connector.attempts.single()
        connection.onBackground()
        connection.connectSilently()
        assertEquals(1, connector.attempts.size)
        connection.onForeground()
        assertEquals(2, connector.attempts.size)
        old.listener.onFailure(UserNotAuthorizedException("Obsolete failure", null))
        assertTrue(connection.hasRememberedAuthorization)
        assertEquals(SpotifyRemoteConnectionStatus.CONNECTING, connection.state.value.status)
        val late = FakeRemote()
        old.listener.onConnected(late.remote)
        assertFalse(late.remote.connectedForTest)
        assertEquals(listOf(late.remote), connector.disconnected)
        val current = FakeRemote()
        connector.succeed(1, current.remote)
        assertTrue(connection.livePlayer.value.connected)
    }

    @Test fun healthyConnectionIsReusedAndDeadReadyHandleReconnects() = onMain {
        val fake = FakeRemote()
        connection.onForeground()
        connector.succeed(0, fake.remote)
        assertEquals(SpotifyRemoteConnectionStatus.READY, connection.state.value.status)
        connection.connectSilently()
        connection.onForeground()
        assertEquals(1, connector.attempts.size)
        assertEquals(0, fake.transportCalls)
        fake.remote.connectedForTest = false
        connection.connectSilently()
        assertEquals(2, connector.attempts.size)
        assertFalse(connection.livePlayer.value.connected)
        assertNull(connection.livePlayer.value.title)
    }

    @Test fun automaticReturnReusesOnlyFreshlyConfirmedCoverAndNeverRestoresCommands() = onMain {
        val firstCover = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val replacement = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val imageId = "spotify:image:test"
        connection.onForeground()
        connector.succeed(0, FakeRemote(imageId = imageId, cover = firstCover).remote)
        assertSame(firstCover, connection.livePlayer.value.artwork)

        connection.onBackground()
        connection.onForeground()
        val waiting = connection.livePlayer.value
        assertTrue(waiting.connecting)
        assertFalse(waiting.canConnect)
        assertNull(waiting.artwork)
        assertNull(waiting.trackUri)
        assertFalse(waiting.canTogglePlayback || waiting.canSkipNext || waiting.canSkipPrevious)
        connection.next()
        val same = FakeRemote(imageId = imageId, cover = replacement)
        connector.succeed(1, same.remote)
        assertSame(firstCover, connection.livePlayer.value.artwork)
        assertEquals(0, same.imageRequests)
        assertEquals(0, same.transportCalls)

        connection.onBackground()
        connection.onForeground()
        val newUri = "spotify:track:ABCDEFGHIJKL0123456789"
        val differentTrack = FakeRemote(trackUri = newUri, imageId = imageId, cover = replacement)
        connector.succeed(2, differentTrack.remote)
        assertSame(replacement, connection.livePlayer.value.artwork)
        assertEquals(1, differentTrack.imageRequests)

        connection.disconnect()
        assertNull(connection.livePlayer.value.artwork)
        assertFalse(connection.livePlayer.value.connecting)
        assertTrue(connection.livePlayer.value.canConnect)
        preferences.edit().putString("authorized_client", CLIENT).commit()
        connection.onForeground()
        val newGrant = FakeRemote(trackUri = newUri, imageId = imageId, cover = firstCover)
        connector.succeed(3, newGrant.remote)
        assertSame(firstCover, connection.livePlayer.value.artwork)
        assertEquals(1, newGrant.imageRequests)
    }

    @Test fun explicitConnectWithRememberedGrantDoesNotOpenApprovalAgain() = onMain {
        assertNull(connection.connectFromUserAction(Activity()))
        assertEquals(1, connector.attempts.size)
        assertFalse(connector.attempts.single().params.shouldShowAuthView())
        assertNull(connection.connectFromUserAction(Activity()))
        assertEquals(1, connector.attempts.size)
    }

    @Test fun lateAuthorizationResultCannotUndoExplicitDisconnect() = withActivity { activity ->
        preferences.edit().remove("authorized_client").commit()
        assertNotNull(connection.connectFromUserAction(activity))
        assertTrue(preferences.getBoolean("authorization_pending", false))
        connection.onBackground()
        connection.disconnect()
        assertFalse(preferences.getBoolean("authorization_pending", false))
        connection.onAuthorizationResult(Activity.RESULT_OK, successfulAuthorizationResult())
        assertFalse("An obsolete approval must not undo Disconnect", connection.hasRememberedAuthorization)
        assertTrue(connector.attempts.isEmpty())
        connection.onForeground()
        connection.connectSilently()
        assertTrue(connector.attempts.isEmpty())
    }

    @Test fun backgroundAuthorizationResultWaitsForForegroundBeforeConnecting() = withActivity { activity ->
        preferences.edit().remove("authorized_client").commit()
        // Build the real SDK login intent, but never launch its screen or contact Spotify.
        assertNotNull(connection.connectFromUserAction(activity))
        connection.onBackground()
        connection.onAuthorizationResult(Activity.RESULT_OK, successfulAuthorizationResult())
        assertTrue(connection.hasRememberedAuthorization)
        assertFalse(preferences.getBoolean("authorization_pending", false))
        assertFalse(preferences.all.containsValue("test-only-code"))
        assertTrue("An approval result is not a foreground lifecycle event", connector.attempts.isEmpty())
        connection.connectSilently()
        assertTrue(connector.attempts.isEmpty())
        connection.onForeground()
        assertEquals(1, connector.attempts.size)
        val fake = FakeRemote()
        connector.succeed(0, fake.remote)
        assertTrue(connection.livePlayer.value.connected)
        // A duplicate delivered result cannot clear the now-ready connection or start another.
        connection.onAuthorizationResult(Activity.RESULT_OK, successfulAuthorizationResult())
        assertEquals(1, connector.attempts.size)
        assertTrue(connection.livePlayer.value.connected)
        assertEquals(0, fake.transportCalls)
    }

    @Test fun restoredAuthorizationResultSurvivesOwnerRecreationButWaitsForForeground() = withActivity { activity ->
        preferences.edit().remove("authorized_client").commit()
        assertNotNull(connection.connectFromUserAction(activity))
        assertTrue(preferences.getBoolean("authorization_pending", false))
        connection.onBackground()
        assertTrue(connector.attempts.isEmpty())

        // A recreated process receives its ActivityResult with a new connection owner. Only the
        // pending explicit-approval marker survives; no response code or token is persisted.
        connection = SpotifyAppRemoteConnection(context, connector, preferences, CLIENT)
        connection.onBackground()
        connection.onAuthorizationResult(Activity.RESULT_OK, successfulAuthorizationResult())
        assertTrue(connection.hasRememberedAuthorization)
        assertFalse(preferences.getBoolean("authorization_pending", false))
        assertFalse(preferences.all.containsValue("test-only-code"))
        assertTrue(connector.attempts.isEmpty())
        connection.onForeground()
        assertEquals(1, connector.attempts.size)
        assertFalse(connector.attempts.single().params.shouldShowAuthView())
        val fake = FakeRemote()
        connector.succeed(0, fake.remote)
        assertTrue(connection.livePlayer.value.connected)
        assertEquals(0, fake.transportCalls)
    }

    @Test fun retryDoesNotReplaceRemoteWhileManualCommandIsUnsettled() = onMain {
        val fake = FakeRemote()
        connection.onForeground()
        connector.succeed(0, fake.remote)
        connection.next()
        assertEquals(1, fake.transportCalls)
        assertTrue(connection.livePlayer.value.busy)
        fake.remote.connectedForTest = false
        connection.connectSilently()
        connection.onForeground()
        assertEquals("Retry must wait for the old playback command", 1, connector.attempts.size)
        assertTrue(connection.livePlayer.value.busy)
        fake.command.deliverResult(ResultUtils.createSuccessfulResult(Empty()))
        connection.connectSilently()
        assertEquals(2, connector.attempts.size)
        assertEquals("Recovery must never replay Next", 1, fake.transportCalls)
    }

    @Test fun retryWaitsForPassageOwnershipToRelease() = onMain {
        val fake = FakeRemote()
        connection.onForeground()
        connector.succeed(0, fake.remote)
        val passage = requireNotNull(connection.newPassageSession())
        fake.remote.connectedForTest = false
        connection.connectSilently()
        connection.onForeground()
        assertEquals(1, connector.attempts.size)
        runBlocking { passage.release() }
        connection.connectSilently()
        assertEquals(2, connector.attempts.size)
        assertEquals(0, fake.transportCalls)
    }

    @Test fun droppedForegroundConnectionRecoversWithoutPlaybackOrNewApproval() {
        val first = FakeRemote()
        onMain {
            connection.onForeground()
            connector.succeed(0, first.remote)
            first.failPlayer(IllegalStateException("Test dropped transport"))
            assertEquals(SpotifyRemoteConnectionStatus.ERROR, connection.state.value.status)
            assertTrue(connection.hasRememberedAuthorization)
        }
        awaitAttempts(2)
        onMain {
            val recovered = FakeRemote()
            connector.succeed(1, recovered.remote)
            assertTrue(connection.livePlayer.value.connected)
            assertTrue("Recovery must preserve Spotify's reported pause", connection.livePlayer.value.paused)
            assertEquals(0, first.transportCalls + recovered.transportCalls)
            assertTrue(connector.attempts.none { it.params.shouldShowAuthView() })
        }
    }

    @Test fun failedResumeAfterManualPauseRecoversFreshStateWithoutReplayingResume() {
        val first = FakeRemote(paused = false)
        onMain {
            connection.onForeground()
            connector.succeed(0, first.remote)
            connection.togglePlayback()
            assertEquals(listOf("pause"), first.transportActions)
            first.reportPaused(true)
            first.command.deliverResult(ResultUtils.createSuccessfulResult(Empty()))
            assertTrue(connection.livePlayer.value.paused)
            connection.togglePlayback()
            assertEquals(listOf("pause", "resume"), first.transportActions)
            first.command.deliverError(IllegalStateException("Test lost acknowledgement"))
            assertFalse(connection.livePlayer.value.connected)
            assertFalse(connection.livePlayer.value.canTogglePlayback)
        }
        awaitAttempts(2)
        onMain {
            // Spotify may have accepted Resume before its acknowledgement was lost.
            val recovered = FakeRemote(paused = false)
            connector.succeed(1, recovered.remote)
            assertFalse(connection.livePlayer.value.paused)
            assertTrue(connection.livePlayer.value.canTogglePlayback)
            assertEquals(2, first.transportCalls)
            assertEquals("Reconnecting must never repeat the uncertain Resume", 0, recovered.transportCalls)
        }
    }

    @Test fun automaticRecoveryStopsAfterTwoAttemptsUntilAnExplicitRetry() {
        onMain {
            connection.onForeground()
            connector.attempts[0].listener.onFailure(IllegalStateException("First transient failure"))
        }
        awaitAttempts(2)
        onMain { connector.attempts[1].listener.onFailure(IllegalStateException("Second transient failure")) }
        awaitAttempts(3)
        onMain { connector.attempts[2].listener.onFailure(IllegalStateException("Third transient failure")) }
        SystemClock.sleep(3_200L)
        onMain {
            assertEquals(3, connector.attempts.size)
            assertTrue(connection.hasRememberedAuthorization)
            assertEquals(SpotifyRemoteConnectionStatus.ERROR, connection.state.value.status)
            connection.connectSilently()
            assertEquals(4, connector.attempts.size)
            assertTrue(connector.attempts.none { it.params.shouldShowAuthView() })
        }
    }

    @Test fun backgroundCancelsQueuedAutomaticRecovery() {
        onMain {
            connection.onForeground()
            connector.attempts[0].listener.onFailure(IllegalStateException("Test failure"))
            connection.onBackground()
        }
        SystemClock.sleep(1_200L)
        onMain {
            assertEquals(1, connector.attempts.size)
            connection.onForeground()
            assertEquals(2, connector.attempts.size)
        }
    }

    @Test fun explicitDisconnectCancelsQueuedAutomaticRecovery() {
        onMain {
            connection.onForeground()
            connector.attempts[0].listener.onFailure(IllegalStateException("Test failure"))
            connection.disconnect()
        }
        SystemClock.sleep(1_200L)
        onMain {
            assertEquals(1, connector.attempts.size)
            assertFalse(connection.hasRememberedAuthorization)
        }
    }

    @Test fun authorizationRejectionAndMissingLoginNeverScheduleRecovery() {
        onMain {
            connection.onForeground()
            connector.attempts[0].listener.onFailure(UserNotAuthorizedException("Revoked", null))
        }
        SystemClock.sleep(1_200L)
        onMain {
            assertEquals(1, connector.attempts.size)
            assertFalse(connection.hasRememberedAuthorization)
            preferences.edit().putString("authorized_client", CLIENT).commit()
            connection.connectSilently()
            connector.attempts[1].listener.onFailure(NotLoggedInException("Signed out", null))
        }
        SystemClock.sleep(1_200L)
        onMain {
            assertEquals(2, connector.attempts.size)
            assertTrue(connection.hasRememberedAuthorization)
        }
    }

    @Test fun automaticRecoveryWaitsForOwnedPassageCleanup() {
        val first = FakeRemote()
        lateinit var passage: SongPassageSession
        onMain {
            connection.onForeground()
            connector.succeed(0, first.remote)
            passage = requireNotNull(connection.newPassageSession())
            first.failPlayer(IllegalStateException("Test passage connection loss"))
        }
        SystemClock.sleep(1_200L)
        onMain {
            assertEquals(1, connector.attempts.size)
            runBlocking { passage.release() }
        }
        awaitAttempts(2)
        onMain {
            val recovered = FakeRemote()
            connector.succeed(1, recovered.remote)
            assertEquals(0, first.transportCalls + recovered.transportCalls)
            assertTrue(connection.livePlayer.value.paused)
        }
    }

    @Test fun unresponsiveReadyHandleRecoversAndLateQueryCannotOverwriteNewPausedState() {
        val first = FakeRemote(paused = false)
        lateinit var oldQuery: CallResult<PlayerState>
        onMain {
            connection.onForeground()
            connector.succeed(0, first.remote)
            first.answerPlayerQueries = false
            connection.connectSilently()
            oldQuery = first.playerQueries.last()
        }
        awaitAttempts(2)
        onMain {
            val recovered = FakeRemote(paused = true)
            connector.succeed(1, recovered.remote)
            oldQuery.deliverResult(ResultUtils.createSuccessfulResult(first.player))
            assertTrue(connection.livePlayer.value.connected)
            assertTrue(connection.livePlayer.value.paused)
            assertEquals(0, first.transportCalls + recovered.transportCalls)
        }
    }

    @Test fun freshSubscriptionStateKeepsHealthyLinkWhenAQueryDoesNotReturn() {
        val first = FakeRemote(paused = false)
        onMain {
            connection.onForeground()
            connector.succeed(0, first.remote)
            first.answerPlayerQueries = false
            connection.connectSilently()
            first.reportPaused(true)
        }
        SystemClock.sleep(3_200L)
        onMain {
            assertEquals(1, connector.attempts.size)
            assertTrue(connection.livePlayer.value.connected)
            assertTrue(connection.livePlayer.value.paused)
            assertEquals(0, first.transportCalls)
        }
    }

    private fun awaitAttempts(expected: Int) {
        val deadline = SystemClock.elapsedRealtime() + 6_000L
        var count = 0
        while (SystemClock.elapsedRealtime() < deadline) {
            onMain { count = connector.attempts.size }
            if (count >= expected) break
            SystemClock.sleep(25L)
        }
        onMain { assertEquals(expected, connector.attempts.size) }
    }

    private fun onMain(action: () -> Unit) {
        var failure: Throwable? = null
        instrumentation.runOnMainSync { try { action() } catch (caught: Throwable) { failure = caught } }
        failure?.let { throw it }
    }

    private fun withActivity(action: (Activity) -> Unit) {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var activity: Activity
            scenario.onActivity { activity = it }
            onMain { action(activity) }
        }
    }

    private fun successfulAuthorizationResult(): Intent {
        val response = AuthorizationResponse.Builder().setType(AuthorizationResponse.Type.CODE)
            .setCode("test-only-code").build()
        // The pinned Spotify auth SDK 5.0.0's LoginActivity uses this nested response bundle.
        return Intent().putExtra("EXTRA_AUTH_RESPONSE", Bundle().apply { putParcelable("response", response) })
    }

    private class ControlledConnector : Connector {
        data class Attempt(val params: ConnectionParams, val listener: Connector.ConnectionListener)
        val attempts = mutableListOf<Attempt>()
        val disconnected = mutableListOf<SpotifyAppRemote>()
        override fun connect(context: Context, params: ConnectionParams, listener: Connector.ConnectionListener) {
            attempts += Attempt(params, listener)
        }
        override fun disconnect(remote: SpotifyAppRemote) {
            disconnected += remote
            (remote as TestSpotifyAppRemote).connectedForTest = false
        }
        fun succeed(index: Int, remote: SpotifyAppRemote) = attempts[index].listener.onConnected(remote)
    }

    private class FakeRemote(trackUri: String = "spotify:track:0123456789ABCDEFGHIJKL",
                             imageId: String = "", cover: Bitmap? = null, paused: Boolean = true) {
        var transportCalls = 0
        val transportActions = mutableListOf<String>()
        var imageRequests = 0
        var command = CallResult<Empty>(Types.RequestId.from(3))
        var answerPlayerQueries = true
        val playerQueries = mutableListOf<CallResult<PlayerState>>()
        private val track = Track(Artist("Test artist", ""), emptyList(), Album("Test album", ""),
            180_000L, "Test song", trackUri, ImageUri(imageId), false, false)
        var player = PlayerState(track, paused, if (paused) 0f else 1f, 30_000L, PlayerOptions.DEFAULT,
            PlayerRestrictions(true, true, true, true, true, true))
            private set
        private val client = proxy(RemoteClient::class.java) { name ->
            check(name == "unsubscribe") { "Unexpected SDK client call: $name" }; null
        }
        private val playerSubscription = Subscription<PlayerState>(Types.RequestId.from(1), client).apply {
            deliverResult(ResultUtils.createSuccessfulResult(player))
        }
        private val capabilitiesSubscription = Subscription<Capabilities>(Types.RequestId.from(2), client).apply {
            deliverResult(ResultUtils.createSuccessfulResult(Capabilities(true)))
        }
        private val playerApi = proxy(PlayerApi::class.java) { name ->
            when (name) {
                "getPlayerState" -> CallResult<PlayerState>(Types.RequestId.NONE).also {
                    playerQueries += it
                    if (answerPlayerQueries) it.deliverResult(ResultUtils.createSuccessfulResult(player))
                }
                "subscribeToPlayerState" -> playerSubscription
                "skipNext", "pause", "resume" -> {
                    transportCalls++
                    transportActions += name
                    CallResult<Empty>(Types.RequestId.from(3 + transportCalls)).also { command = it }
                }
                else -> error("Unexpected playback call: $name")
            }
        }
        private val userApi = proxy(UserApi::class.java) { name ->
            when (name) {
                "getCapabilities" -> completed(Capabilities(true))
                "subscribeToCapabilities" -> capabilitiesSubscription
                else -> error("Unexpected user call: $name")
            }
        }
        private val imagesApi = proxy(ImagesApi::class.java) { name ->
            check(name == "getImage")
            imageRequests++
            completed(requireNotNull(cover))
        }
        val remote = TestSpotifyAppRemote(playerApi, userApi, imagesApi)

        // The pinned SDK dispatches success and failure through separate delivery methods;
        // deliverResult(error) would invoke the success callback with null player data.
        fun failPlayer(failure: Throwable) = playerSubscription.deliverError(failure)

        fun reportPaused(paused: Boolean) {
            player = PlayerState(track, paused, if (paused) 0f else 1f, 30_000L, PlayerOptions.DEFAULT,
                PlayerRestrictions(true, true, true, true, true, true))
            playerSubscription.deliverResult(ResultUtils.createSuccessfulResult(player))
        }

        private fun <T> completed(value: T) = CallResult<T>(Types.RequestId.NONE).apply {
            deliverResult(ResultUtils.createSuccessfulResult(value))
        }
        private fun <T : Any> proxy(type: Class<T>, invoke: (String) -> Any?): T = requireNotNull(type.cast(
            Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { instance, method, args ->
                when (method.name) {
                    "toString" -> "Controlled${type.simpleName}"
                    "hashCode" -> System.identityHashCode(instance)
                    "equals" -> instance === args?.firstOrNull()
                    else -> invoke(method.name)
                }
            }))
    }

    private companion object {
        const val CLIENT = "11111111111111111111111111111111"
        const val PREFERENCES = "spotify-connection-test-only"
    }
}
