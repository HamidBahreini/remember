package io.github.hamidbahreini.remember.data.drive

import java.io.IOException
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The Drive REST calls (SPEC §9.1), against a local server that answers like Drive does. */
class DriveApiTest {
    private val server = MockWebServer()
    private lateinit var api: DriveApi

    @Before
    fun start() {
        server.start()
        api = DriveApi(OkHttpClient(), server.url("/"))
    }

    @After
    fun stop() = server.close()

    private fun answer(code: Int, body: String) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun `the account comes from about, with the token`() = runBlocking {
        answer(200, """{"user":{"kind":"drive#user","displayName":"A Learner","emailAddress":"learner@example.com","me":true}}""")
        val user = api.user("token-1")
        assertEquals("learner@example.com", user.emailAddress)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/drive/v3/about", request.url.encodedPath)
        assertEquals("user(emailAddress,displayName)", request.url.queryParameter("fields"))
        assertEquals("Bearer token-1", request.headers["Authorization"])
    }

    @Test
    fun `the folder is found by name, type and not in the trash, the oldest first`() = runBlocking {
        answer(200, """{"files":[{"id":"older"},{"id":"newer"}]}""")
        assertEquals("older", api.findFolder("t", "Remember backups"))
        val url = server.takeRequest().url
        assertEquals("/drive/v3/files", url.encodedPath)
        assertEquals("name = 'Remember backups' and mimeType = 'application/vnd.google-apps.folder' and trashed = false", url.queryParameter("q"))
        assertEquals("createdTime", url.queryParameter("orderBy"))
        assertEquals("drive", url.queryParameter("spaces"))
    }

    @Test
    fun `no folder yet`() = runBlocking {
        answer(200, """{"files":[]}""")
        assertNull(api.findFolder("t", "Remember backups"))
    }

    @Test
    fun `quotes and backslashes in a name can't break the search`() {
        assertEquals("""Hamid\'s \\ backups""", DriveApi.quoted("""Hamid's \ backups"""))
    }

    @Test
    fun `a new folder is made at the top of my Drive`() = runBlocking {
        answer(200, """{"id":"folder-1"}""")
        assertEquals("folder-1", api.createFolder("t", "Remember Dev backups"))
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("id", request.url.queryParameter("fields"))
        val body = request.body!!.utf8()
        assertTrue(body, body.contains(""""name":"Remember Dev backups""""))
        assertTrue(body, body.contains(""""mimeType":"application/vnd.google-apps.folder""""))
        assertTrue(body, body.contains(""""parents":["root"]"""))
        assertTrue(request.headers["Content-Type"]!!.startsWith("application/json"))
    }

    @Test
    fun `the Drive API turned off is recognized`() = runBlocking {
        answer(
            403,
            """{"error":{"code":403,"message":"Google Drive API has not been used in project 1 before or it is disabled.","errors":[{"message":"…","domain":"usageLimits","reason":"accessNotConfigured"}],"status":"PERMISSION_DENIED"}}""",
        )
        try {
            api.user("t")
            fail("a refused request must throw")
        } catch (e: DriveException) {
            assertEquals(403, e.code)
            assertTrue(e.apiOff)
            assertTrue(e.message!!, e.message!!.contains("has not been used"))
        }
    }

    @Test
    fun `a refused token is a 401, not a setup problem`() = runBlocking {
        answer(401, """{"error":{"code":401,"message":"Request had invalid authentication credentials.","errors":[{"reason":"authError"}],"status":"UNAUTHENTICATED"}}""")
        try {
            api.user("t")
            fail("a refused request must throw")
        } catch (e: DriveException) {
            assertEquals(401, e.code)
            assertEquals("authError", e.reason)
            assertFalse(e.apiOff)
        }
    }

    @Test
    fun `an answer that is not Drive's is an error, not a crash`() = runBlocking {
        answer(200, "<html>captive portal</html>")
        try {
            api.user("t")
            fail("an unreadable answer must throw")
        } catch (e: DriveException) {
            assertEquals(200, e.code)
        }
    }

    @Test
    fun `no network is a plain IOException`() = runBlocking {
        val url = server.url("/")
        server.close()
        try {
            DriveApi(OkHttpClient(), url).user("t")
            fail("no server must throw")
        } catch (e: DriveException) {
            fail("no network is not a Drive answer: $e")
        } catch (e: IOException) {
            // expected
        }
    }
}

/** Which answers from Google Play services mean "this copy of the app is not registered". */
class DriveNotSetUpTest {
    @Test
    fun `Google's answer for an app it doesn't know, as seen on a phone`() {
        assertTrue(PlayServicesDriveAuthorizer.isNotSetUp(8, "[8] Unknown error [status=UNREGISTERED_ON_API_CONSOLE]."))
    }

    @Test
    fun `a developer error counts too`() {
        assertTrue(PlayServicesDriveAuthorizer.isNotSetUp(10, null))
    }

    @Test
    fun `other internal errors do not`() {
        assertFalse(PlayServicesDriveAuthorizer.isNotSetUp(8, "[8] Unknown error"))
        assertFalse(PlayServicesDriveAuthorizer.isNotSetUp(7, null))
    }
}
