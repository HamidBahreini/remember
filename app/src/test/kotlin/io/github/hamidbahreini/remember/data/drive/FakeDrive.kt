package io.github.hamidbahreini.remember.data.drive

import java.security.MessageDigest
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect

/**
 * Google Drive for tests: the calls [DriveApi] makes, against files kept in memory, with Drive's rules as far as the
 * app relies on them: a resumable upload creates its file only when all of it arrived; checksums and sizes are
 * Drive's own; lists come in pages; the trash hides a file and everything in a folder that is in the trash.
 *
 * It can also misbehave: lose the network ([offline], or after some uploads or downloads, [cutAfterUploads],
 * [cutAfterDownloads]), lose the answer to an upload that did arrive ([loseAnswerOfUpload]), report no SHA-256
 * ([reportSha256]), change what arrives ([corruptUploads], [corruptDownloads]), or answer anything else ([override]).
 */
class FakeDrive(var now: Instant = Instant.parse("2026-12-05T18:00:00Z")) : Dispatcher() {
    class Item(
        val id: String,
        var name: String,
        val mimeType: String,
        var parents: List<String>,
        var content: ByteArray?,
        val createdTime: Instant,
        var trashed: Boolean = false,
        val appProperties: Map<String, String> = emptyMap(),
    )

    private val lock = Any()
    private val items = LinkedHashMap<String, Item>()
    private val sessions = mutableMapOf<String, JsonObject>()
    private var nextId = 1

    var reportSha256 = true
    var pageSize = 3
    @Volatile var offline = false

    /** After this many more uploads arrived, the network goes away (as in airplane mode). */
    var cutAfterUploads: Int? = null

    /** The answer to the next upload number N (counting from 1) is lost: the file is in Drive, the app hears nothing. */
    var loseAnswerOfUpload: Int? = null
    var corruptUploads = false

    /** After this many more downloads arrived whole, the next one breaks off halfway and the network goes away. */
    var cutAfterDownloads: Int? = null

    /** Downloads arrive changed on the way (Drive itself still reports the right checksums). */
    var corruptDownloads = false

    /** Whether the answer to an upload has the file's checksums (later answers always have them). */
    var checksumsInUploadAnswer = true
    var override: ((RecordedRequest) -> MockResponse?)? = null

    /** The names of the files that arrived, in order. */
    val uploaded = mutableListOf<String>()

    /** The names of the files downloaded whole, in order. */
    val downloaded = mutableListOf<String>()

    /** Every request, as "METHOD /path". */
    val requests = mutableListOf<String>()

    fun all(): List<Item> = synchronized(lock) { items.values.toList() }

    fun get(id: String): Item? = synchronized(lock) { items[id] }

    /** What I see in a folder of my Drive, not in the trash. */
    fun inFolder(folderId: String): List<Item> = synchronized(lock) { items.values.filter { folderId in it.parents && !isTrashed(it) } }

    fun folder(name: String, parent: String = "root"): String = synchronized(lock) { add(name, DriveApi.FolderType, listOf(parent), null).id }

    /** A file I (or another app) put there myself. */
    fun file(name: String, parent: String, content: ByteArray, appProperties: Map<String, String> = emptyMap()): String =
        synchronized(lock) { add(name, "application/octet-stream", listOf(parent), content, appProperties).id }

    fun trash(id: String) = synchronized(lock) { items.getValue(id).trashed = true }

    /** The file now holds [content]: Drive's size and checksums follow, its name and properties stay. */
    fun replace(id: String, content: ByteArray) = synchronized(lock) { items.getValue(id).content = content }

    /** Moved by me to the folder [parent] (Drive's "Move to"). */
    fun move(id: String, parent: String) = synchronized(lock) { items.getValue(id).parents = listOf(parent) }

    /** Deleted for good (emptied from the trash), with everything in it. */
    fun delete(id: String): Unit = synchronized(lock) {
        items.remove(id)
        items.values.filter { id in it.parents }.map { it.id }.forEach { delete(it) }
    }

    private fun add(name: String, type: String, parents: List<String>, content: ByteArray?, properties: Map<String, String> = emptyMap()): Item {
        val item = Item("id${nextId++}", name, type, parents, content, now, appProperties = properties)
        items[item.id] = item
        return item
    }

    private fun isTrashed(item: Item): Boolean = item.trashed || item.parents.any { parent -> items[parent]?.let(::isTrashed) == true }

    override fun dispatch(request: RecordedRequest): MockResponse = synchronized(lock) {
        val path = request.url.encodedPath
        requests += "${request.method} $path"
        if (offline) return cut()
        override?.invoke(request)?.let { return it }
        if (request.headers["Authorization"]?.startsWith("Bearer ") != true) return error(401, "authError")
        val segments = path.trim('/').split('/')
        when {
            path == "/drive/v3/about" -> json("""{"user":{"emailAddress":"learner@example.com","displayName":"A Learner"}}""")
            path == "/drive/v3/files" && request.method == "GET" -> list(request)
            path == "/drive/v3/files" && request.method == "POST" -> {
                val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
                val parents = body["parents"]?.let { array -> (array as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content } } ?: listOf("root")
                json(describe(add(body.getValue("name").jsonPrimitive.content, body["mimeType"]?.jsonPrimitive?.content ?: "", parents, null)))
            }
            segments.size == 4 && segments.take(3) == listOf("drive", "v3", "files") -> {
                val item = items[segments[3]] ?: return error(404, "notFound")
                when (request.method) {
                    "GET" -> if (request.url.queryParameter("alt") == "media") {
                        download(item)
                    } else {
                        json(describe(item))
                    }
                    "PATCH" -> {
                        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
                        body["trashed"]?.jsonPrimitive?.booleanOrNull?.let { item.trashed = it }
                        json(describe(item))
                    }
                    else -> error(405, "methodNotAllowed")
                }
            }
            path == "/upload/drive/v3/files" && request.method == "POST" -> {
                if (request.url.queryParameter("uploadType") != "resumable") return error(400, "badRequest")
                val session = "s${nextId++}"
                sessions[session] = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
                val location = request.url.newBuilder().encodedPath("/upload/session/$session").query(null).build()
                MockResponse.Builder().code(200).addHeader("Location", location.toString()).build()
            }
            segments.size == 3 && segments.take(2) == listOf("upload", "session") && request.method == "PUT" -> {
                val metadata = sessions.remove(segments[2]) ?: return error(404, "notFound")
                var content = request.body?.toByteArray() ?: ByteArray(0)
                if (corruptUploads && content.isNotEmpty()) content = content.copyOf().also { it[0] = (it[0] + 1).toByte() }
                val parents = (metadata["parents"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content }
                val properties = (metadata["appProperties"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.content }.orEmpty()
                val item = add(metadata.getValue("name").jsonPrimitive.content, metadata.getValue("mimeType").jsonPrimitive.content, parents, content, properties)
                uploaded += item.name
                cutAfterUploads?.let { left ->
                    cutAfterUploads = left - 1
                    if (left - 1 < 0) {
                        // The network went away before this one arrived.
                        items.remove(item.id)
                        uploaded.removeAt(uploaded.lastIndex)
                        offline = true
                        return cut()
                    }
                }
                if (loseAnswerOfUpload == uploaded.size) return cut() // it is there, but the app never hears so
                val answer = describe(item)
                json(if (checksumsInUploadAnswer) answer else JsonObject(answer - "md5Checksum" - "sha256Checksum"))
            }
            else -> error(404, "notFound")
        }
    }

    private fun download(item: Item): MockResponse {
        var content = item.content ?: ByteArray(0)
        if (corruptDownloads && content.isNotEmpty()) content = content.copyOf().also { it[it.lastIndex] = (it[it.lastIndex] + 1).toByte() }
        val response = MockResponse.Builder().code(200).body(okio.Buffer().write(content))
        cutAfterDownloads?.let { left ->
            cutAfterDownloads = left - 1
            if (left - 1 < 0) {
                offline = true
                return response.onResponseBody(SocketEffect.ShutdownConnection).build() // part of it, then nothing
            }
        }
        downloaded += item.name
        return response.build()
    }

    private fun list(request: RecordedRequest): MockResponse {
        val clauses = clauses(request.url.queryParameter("q").orEmpty())
        val matching = items.values.filter { item ->
            clauses.all { clause ->
                when {
                    clause.endsWith(" in parents") -> unquote(clause.removeSuffix(" in parents")) in item.parents
                    clause.startsWith("name = ") -> item.name == unquote(clause.removePrefix("name = "))
                    clause.startsWith("mimeType = ") -> item.mimeType == unquote(clause.removePrefix("mimeType = "))
                    clause.startsWith("appProperties has ") -> {
                        val (key, value) = AppProperty.matchEntire(clause)?.destructured ?: throw IllegalArgumentException("The fake Drive can't read \"$clause\"")
                        item.appProperties[unquote(key)] == unquote(value)
                    }
                    clause == "trashed = false" -> !isTrashed(item)
                    clause == "trashed = true" -> isTrashed(item)
                    else -> throw IllegalArgumentException("The fake Drive doesn't know \"$clause\"")
                }
            }
        }.sortedBy { it.createdTime } // stable: items made at the same time stay in the order they were made
        val start = request.url.queryParameter("pageToken")?.toInt() ?: 0
        val size = minOf(pageSize, request.url.queryParameter("pageSize")?.toInt() ?: 100)
        val page = matching.drop(start).take(size)
        val next = if (start + size < matching.size) (start + size).toString() else null
        val body = buildJsonObject {
            put("files", buildJsonArray { page.forEach { add(describe(it)) } })
            if (next != null) put("nextPageToken", next)
        }
        return json(body.toString())
    }

    private fun describe(item: Item): JsonObject = buildJsonObject {
        put("id", item.id)
        put("name", item.name)
        put("mimeType", item.mimeType)
        item.content?.let { content ->
            put("size", content.size.toString())
            put("md5Checksum", hash("MD5", content))
            if (reportSha256) put("sha256Checksum", hash("SHA-256", content))
        }
        put("createdTime", item.createdTime.toString())
        put("trashed", isTrashed(item))
        put("appProperties", JsonObject(item.appProperties.mapValues { JsonPrimitive(it.value) }))
        put("parents", buildJsonArray { item.parents.forEach { add(JsonPrimitive(it)) } })
    }

    private fun json(body: JsonObject) = json(body.toString())

    private fun json(body: String) = MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build()

    private fun error(code: Int, reason: String) =
        MockResponse.Builder().code(code).body("""{"error":{"code":$code,"message":"$reason","errors":[{"reason":"$reason"}]}}""").build()

    private fun cut() = MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build()

    companion object {
        fun hash(algorithm: String, bytes: ByteArray): String = MessageDigest.getInstance(algorithm).digest(bytes).joinToString("") { "%02x".format(it) }

        fun driveError(code: Int, reason: String) =
            MockResponse.Builder().code(code).body("""{"error":{"code":$code,"message":"$reason","errors":[{"reason":"$reason"}]}}""").build()

        /** The parts of a Drive search joined by "and", outside quotes. */
        private fun clauses(q: String): List<String> {
            val parts = mutableListOf<String>()
            val current = StringBuilder()
            var quoted = false
            var braces = 0 // "and" inside { … } belongs to an appProperties clause
            var i = 0
            while (i < q.length) {
                val c = q[i]
                when {
                    c == '\\' && quoted && i + 1 < q.length -> current.append(c).append(q[++i])
                    c == '\'' -> current.append(c).also { quoted = !quoted }
                    !quoted && c == '{' -> current.append(c).also { braces++ }
                    !quoted && c == '}' -> current.append(c).also { braces-- }
                    !quoted && braces == 0 && q.startsWith(" and ", i) -> {
                        parts += current.toString().trim()
                        current.clear()
                        i += 4
                    }
                    else -> current.append(c)
                }
                i++
            }
            if (current.isNotBlank()) parts += current.toString().trim()
            return parts
        }

        private val AppProperty = Regex("""appProperties has \{ key=('(?:[^'\\]|\\.)*') and value=('(?:[^'\\]|\\.)*') }""")

        private fun unquote(text: String): String {
            val inner = text.trim().removePrefix("'").removeSuffix("'")
            return inner.replace("\\'", "'").replace("\\\\", "\\")
        }
    }
}

/** Google's side of the authorization for tests: answers in order (the last one again and again). */
class FakeAuthorizer : DriveAuthorizer {
    val answers = ArrayDeque<DriveAuthorization>().apply { add(DriveAuthorization.Granted("token-1")) }
    var next: DriveAuthorization
        get() = answers.first()
        set(value) {
            answers.clear()
            answers.add(value)
        }
    var revokeWorks = true
    val asked = mutableListOf<String?>()
    val revoked = mutableListOf<String>()
    val cleared = mutableListOf<String>()

    override suspend fun authorize(account: String?): DriveAuthorization {
        asked += account
        return if (answers.size > 1) answers.removeFirst() else answers.first()
    }

    override fun fromConsent(resultCode: Int, data: android.content.Intent?): DriveAuthorization = next

    override suspend fun revoke(account: String): Boolean {
        revoked += account
        return revokeWorks
    }

    override suspend fun clearToken(token: String) {
        cleared += token
    }
}

/** The background uploads for tests: what was asked. */
class FakeUploadSchedule : DriveUploadSchedule {
    val requested = mutableListOf<Boolean>()
    var cancelled = 0
    val state = kotlinx.coroutines.flow.MutableStateFlow(DriveUploadWork.None)

    override suspend fun request(now: Boolean) {
        requested += now
    }

    override fun cancel() {
        cancelled++
    }

    override val work = state
}
