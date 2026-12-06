package io.github.hamidbahreini.remember.data.drive

import java.io.File
import java.io.IOException
import java.nio.file.Files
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

    private fun answer(code: Int, body: String, location: String? = null) = server.enqueue(
        MockResponse.Builder().code(code).body(body).apply { location?.let { addHeader("Location", it) } }.build(),
    )

    private fun error(code: Int, reason: String) = answer(code, """{"error":{"code":$code,"message":"m","errors":[{"reason":"$reason"}]}}""")

    private inline fun refused(block: () -> Unit): DriveException {
        try {
            block()
        } catch (e: DriveException) {
            return e
        }
        fail("Drive's refusal was not reported")
        error("unreachable")
    }

    @Test
    fun `the account comes from about, with the token`() = runBlocking<Unit> {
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
    fun `the folder is found by name, type and not in the trash, the oldest first`() = runBlocking<Unit> {
        answer(200, """{"files":[{"id":"older"},{"id":"newer"}]}""")
        assertEquals("older", api.findFolder("t", "Remember backups"))
        val url = server.takeRequest().url
        assertEquals("/drive/v3/files", url.encodedPath)
        assertEquals("name = 'Remember backups' and mimeType = 'application/vnd.google-apps.folder' and trashed = false", url.queryParameter("q"))
        assertEquals("createdTime", url.queryParameter("orderBy"))
        assertEquals("drive", url.queryParameter("spaces"))
    }

    @Test
    fun `no folder yet`() = runBlocking<Unit> {
        answer(200, """{"files":[]}""")
        assertNull(api.findFolder("t", "Remember backups"))
    }

    @Test
    fun `quotes and backslashes in a name can't break the search`() {
        assertEquals("""Hamid\'s \\ backups""", DriveApi.quoted("""Hamid's \ backups"""))
    }

    @Test
    fun `a new folder is made at the top of my Drive`() = runBlocking<Unit> {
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
    fun `the Drive API turned off is recognized`() = runBlocking<Unit> {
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
    fun `a refused token is a 401, not a setup problem`() = runBlocking<Unit> {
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
    fun `an answer that is not Drive's is an error, not a crash`() = runBlocking<Unit> {
        answer(200, "<html>captive portal</html>")
        try {
            api.user("t")
            fail("an unreadable answer must throw")
        } catch (e: DriveException) {
            assertEquals(200, e.code)
        }
    }

    @Test
    fun `no network is a plain IOException`() = runBlocking<Unit> {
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

    @Test
    fun `an upload is resumable - the metadata first, then the file to the session Drive gives`() = runBlocking<Unit> {
        val file = Files.createTempFile("upload", ".zip").toFile().apply { writeText("zip bytes") }
        answer(200, "", location = server.url("/upload/session-1").toString())
        answer(200, """{"id":"f1","name":"remember-daily-x.zip","size":"9","sha256Checksum":"AB","md5Checksum":"cd","appProperties":{"remember":"backup"}}""")

        val item = api.upload("t0k", file, "remember-daily-x.zip", "folder-1", "application/zip", mapOf("remember" to "backup", "device" to "d"))
        assertEquals("f1", item.id)
        assertEquals(9L, item.bytes)

        val begin = server.takeRequest()
        assertEquals("POST", begin.method)
        assertEquals("resumable", begin.url.queryParameter("uploadType"))
        assertEquals("Bearer t0k", begin.headers["Authorization"])
        assertEquals("9", begin.headers["X-Upload-Content-Length"])
        val metadata = begin.body!!.utf8()
        assertTrue(metadata, metadata.contains("\"parents\":[\"folder-1\"]") && metadata.contains("\"device\":\"d\""))
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/upload/session-1", put.url.encodedPath)
        assertEquals("Bearer t0k", put.headers["Authorization"])
        assertEquals("zip bytes", put.body!!.utf8())
        file.delete()
    }

    @Test
    fun `a folder list is read to its last page`() = runBlocking<Unit> {
        answer(200, """{"nextPageToken":"p2","files":[{"id":"a"},{"id":"b"}]}""")
        answer(200, """{"files":[{"id":"c"}]}""")
        assertEquals(listOf("a", "b", "c"), api.children("t", "folder's").map { it.id })
        val first = server.takeRequest()
        assertEquals("'folder\\'s' in parents and trashed = false", first.url.queryParameter("q"))
        assertNull(first.url.queryParameter("pageToken"))
        assertEquals("p2", server.takeRequest().url.queryParameter("pageToken"))
    }

    @Test
    fun `the app's own files are found anywhere in my Drive by their private property`() = runBlocking<Unit> {
        answer(200, """{"files":[{"id":"r1","parents":["my-folder"]}]}""")
        assertEquals(listOf("r1"), api.withAppProperty("t", "remember", "record").map { it.id })
        assertEquals("appProperties has { key='remember' and value='record' } and trashed = false", server.takeRequest().url.queryParameter("q"))
    }

    @Test
    fun `trash is a move to Drive's trash, never a deletion`() = runBlocking<Unit> {
        answer(200, """{"id":"f1","trashed":true}""")
        api.trash("t", "f1")
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("""{"trashed":true}""", request.body!!.utf8())

        answer(200, """{"id":"f1","trashed":false}""")
        refused { api.trash("t", "f1") }
    }

    @Test
    fun `a file Drive doesn't know is null, other refusals are thrown`() = runBlocking<Unit> {
        error(404, "notFound")
        assertNull(api.item("t", "gone"))
        error(500, "backendError")
        assertTrue(refused { api.item("t", "x") }.temporary)
    }

    @Test
    fun `Drive's refusals are told apart`() = runBlocking<Unit> {
        error(403, "storageQuotaExceeded")
        val full = refused { api.createFolder("t", "x") }
        assertTrue(full.driveFull)
        assertFalse(full.temporary)

        error(403, "userRateLimitExceeded")
        assertTrue(refused { api.createFolder("t", "x") }.temporary)
        error(429, "rateLimitExceeded")
        assertTrue(refused { api.createFolder("t", "x") }.temporary)

        error(403, "accessNotConfigured")
        val off = refused { api.createFolder("t", "x") }
        assertTrue(off.apiOff)
        assertFalse(off.temporary)

        error(401, "authError")
        val auth = refused { api.createFolder("t", "x") }
        assertEquals(401, auth.code)
        assertFalse(auth.temporary || auth.driveFull || auth.apiOff)

        answer(502, "<html>Bad gateway</html>") // not JSON: still a refusal, and temporary
        assertTrue(refused { api.createFolder("t", "x") }.temporary)
    }

    @Test
    fun `a record larger than it may be is refused`() = runBlocking<Unit> {
        answer(200, "x".repeat(11))
        assertEquals(200, refused { api.downloadBytes("t", "r", 10) }.code)
        answer(200, "x".repeat(10))
        assertEquals(10, api.downloadBytes("t", "r", 10).size)
    }

    @Test
    fun `a download replaces the target`() = runBlocking<Unit> {
        val target = File.createTempFile("download", ".bin").apply { writeText("old content, longer") }
        answer(200, "new")
        api.download("t", "f", target)
        assertEquals("new", target.readText())
        assertEquals("media", server.takeRequest().url.queryParameter("alt"))
        target.delete()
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
