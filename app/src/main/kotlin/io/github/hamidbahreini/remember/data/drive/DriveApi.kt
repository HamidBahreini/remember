package io.github.hamidbahreini.remember.data.drive

import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * The Drive REST API v3 calls the app makes (SPEC §9.1), each with a token from [DriveAuthorizer].
 * With the `drive.file` scope Drive shows the app only the files it created, so a search finds nothing else.
 */
class DriveApi(private val http: OkHttpClient, private val baseUrl: HttpUrl = GoogleApis) {

    /** The Google account the token belongs to (about.get), to show me which Drive the backups go to. */
    suspend fun user(token: String): DriveUser {
        val url = url("drive/v3/about").addQueryParameter("fields", "user(emailAddress,displayName)").build()
        val about = decode(About.serializer(), text(token, Request.Builder().url(url).get()))
        return about.user?.takeIf { it.emailAddress.isNotBlank() } ?: throw DriveException(200, null, "about.get returned no account")
    }

    /**
     * The id of the folder [name] that the app made, wherever I moved it in my Drive (or only inside [parent]); the
     * oldest if there are several; null if there is none (or only one in the trash).
     */
    suspend fun findFolder(token: String, name: String, parent: String? = null): String? {
        val inParent = parent?.let { " and '${quoted(it)}' in parents" }.orEmpty()
        val url = url("drive/v3/files")
            .addQueryParameter("q", "name = '${quoted(name)}' and mimeType = '$FolderType' and trashed = false$inParent")
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("orderBy", "createdTime")
            .addQueryParameter("pageSize", "10")
            .addQueryParameter("fields", "files(id)")
            .build()
        return decode(FileList.serializer(), text(token, Request.Builder().url(url).get())).files.firstOrNull()?.id
    }

    /** Makes the folder [name] in [parent] (the top of my Drive by default) and returns its id. */
    suspend fun createFolder(token: String, name: String, parent: String = "root"): String {
        val url = url("drive/v3/files").addQueryParameter("fields", "id").build()
        val body = json.encodeToString(NewFile.serializer(), NewFile(name = name, mimeType = FolderType, parents = listOf(parent)))
        val created = decode(DriveItem.serializer(), text(token, Request.Builder().url(url).post(body.toRequestBody(JsonType))))
        return created.id.takeIf { it.isNotBlank() } ?: throw DriveException(200, null, "files.create returned no id")
    }

    /** The file or folder [id] as Drive describes it now (in the trash or not); null if Drive doesn't know it (any more). */
    suspend fun item(token: String, id: String): DriveItem? {
        val url = url("drive/v3/files").addPathSegment(id).addQueryParameter("fields", ItemFields).build()
        return try {
            decode(DriveItem.serializer(), text(token, Request.Builder().url(url).get()))
        } catch (e: DriveException) {
            if (e.code == 404) null else throw e
        }
    }

    /** Everything in the folder [folderId] that is not in the trash, oldest first, every page of the list. */
    suspend fun children(token: String, folderId: String): List<DriveItem> = list(token, "'${quoted(folderId)}' in parents and trashed = false")

    /**
     * The app's files anywhere in my Drive, not in the trash, whose private property [key] is [value] (with `drive.file`,
     * Drive shows the app only files it made). Finds backups I moved out of the backup folder.
     */
    suspend fun withAppProperty(token: String, key: String, value: String): List<DriveItem> =
        list(token, "appProperties has { key='${quoted(key)}' and value='${quoted(value)}' } and trashed = false")

    /** The files a search [query] finds, oldest first, every page of the list. */
    private suspend fun list(token: String, query: String): List<DriveItem> {
        val all = mutableListOf<DriveItem>()
        var page: String? = null
        do {
            val url = url("drive/v3/files")
                .addQueryParameter("q", query)
                .addQueryParameter("spaces", "drive")
                .addQueryParameter("orderBy", "createdTime")
                .addQueryParameter("pageSize", "1000")
                .addQueryParameter("fields", "nextPageToken,files($ItemFields)")
                .apply { page?.let { addQueryParameter("pageToken", it) } }
                .build()
            val list = decode(FileList.serializer(), text(token, Request.Builder().url(url).get()))
            all += list.files
            page = list.nextPageToken?.takeIf { it.isNotEmpty() }
        } while (page != null)
        return all
    }

    /**
     * Uploads [file] as a new file [name] in the folder [parent], with the app's own [appProperties] (a resumable
     * upload: Drive creates the file only once all of it arrived). Returns the file as Drive describes it, with the
     * checksums Drive computed.
     */
    suspend fun upload(token: String, file: File, name: String, parent: String, mimeType: String, appProperties: Map<String, String>): DriveItem {
        val start = url("upload/drive/v3/files")
            .addQueryParameter("uploadType", "resumable")
            .addQueryParameter("fields", ItemFields)
            .build()
        val metadata = json.encodeToString(NewUpload.serializer(), NewUpload(name, mimeType, listOf(parent), appProperties))
        val begin = Request.Builder().url(start)
            .header("X-Upload-Content-Type", mimeType)
            .header("X-Upload-Content-Length", file.length().toString())
            .post(metadata.toRequestBody(JsonType))
        val session = call(token, begin) { response ->
            response.header("Location")?.toHttpUrlOrNull() ?: throw DriveException(response.code, null, "Drive started no upload")
        }
        val uploaded = decode(DriveItem.serializer(), text(token, Request.Builder().url(session).put(file.asRequestBody(mimeType.toMediaType()))))
        if (uploaded.id.isBlank()) throw DriveException(200, null, "files.create returned no id")
        return uploaded
    }

    /** Downloads the content of the file [id] to [target] (replacing it). */
    suspend fun download(token: String, id: String, target: File) {
        val url = url("drive/v3/files").addPathSegment(id).addQueryParameter("alt", "media").build()
        call(token, Request.Builder().url(url).get()) { response ->
            target.outputStream().use { output -> response.body.byteStream().use { it.copyTo(output) } }
        }
    }

    /** The content of the small file [id]; a file larger than [limit] bytes is refused. */
    suspend fun downloadBytes(token: String, id: String, limit: Int): ByteArray {
        val url = url("drive/v3/files").addPathSegment(id).addQueryParameter("alt", "media").build()
        return call(token, Request.Builder().url(url).get()) { response ->
            val bytes = response.body.byteStream().use { it.readNBytes(limit + 1) }
            if (bytes.size > limit) throw DriveException(200, null, "file $id is larger than $limit bytes")
            bytes
        }
    }

    /** Moves the file [id] to my Drive's trash, where it stays for 30 days before Drive deletes it. */
    suspend fun trash(token: String, id: String) {
        val url = url("drive/v3/files").addPathSegment(id).addQueryParameter("fields", "id,trashed").build()
        val item = decode(DriveItem.serializer(), text(token, Request.Builder().url(url).patch("""{"trashed":true}""".toRequestBody(JsonType))))
        if (!item.trashed) throw DriveException(200, null, "file $id was not moved to the trash")
    }

    private fun url(path: String) = baseUrl.newBuilder().addPathSegments(path)

    private suspend fun text(token: String, request: Request.Builder): String = call(token, request) { it.body.string() }

    /** Runs a request and hands a successful answer to [read]; a refused one throws [DriveException]. */
    private suspend fun <T> call(token: String, request: Request.Builder, read: (Response) -> T): T {
        val call = http.newCall(request.header("Authorization", "Bearer $token").build())
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching { response.use { checked(it); read(it) } })
                }
            })
        }
    }

    private fun checked(response: Response) {
        if (response.isSuccessful) return
        val text = response.body.string()
        val error = try {
            json.decodeFromString(ErrorAnswer.serializer(), text).error
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
        throw DriveException(response.code, error?.errors?.firstOrNull()?.reason, error?.message?.takeIf { it.isNotBlank() } ?: response.message)
    }

    private fun <T> decode(serializer: KSerializer<T>, text: String): T = try {
        json.decodeFromString(serializer, text)
    } catch (e: SerializationException) {
        throw DriveException(200, null, "unexpected answer: ${e.message}")
    } catch (e: IllegalArgumentException) {
        throw DriveException(200, null, "unexpected answer: ${e.message}")
    }

    companion object {
        val GoogleApis: HttpUrl = "https://www.googleapis.com/".toHttpUrl()
        const val FolderType = "application/vnd.google-apps.folder"

        /** What the app asks Drive about each file. */
        const val ItemFields = "id,name,mimeType,size,sha256Checksum,md5Checksum,createdTime,trashed,appProperties,parents"
        private val JsonType = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }

        /** [text] inside '…' in a Drive search: a backslash and a quote get a backslash before them. */
        internal fun quoted(text: String) = text.replace("\\", "\\\\").replace("'", "\\'")
    }
}

/** Drive refused a request: the HTTP [code], Google's [reason] ("authError", "accessNotConfigured", …) and message. */
class DriveException(val code: Int, val reason: String?, message: String) : IOException("$code${reason?.let { " $it" }.orEmpty()}: $message") {
    /** The Drive API is turned off in the app's Google Cloud project (README, step 2). */
    val apiOff: Boolean get() = code == 403 && reason in setOf("accessNotConfigured", "SERVICE_DISABLED")

    /** My Drive has no room left (Google's storage is shared by Drive, Gmail and Photos). */
    val driveFull: Boolean get() = reason == "storageQuotaExceeded"

    /** Worth trying again later by itself: Drive is busy, or asks the app to slow down. */
    val temporary: Boolean get() = code == 429 || code >= 500 || reason in setOf("rateLimitExceeded", "userRateLimitExceeded")
}

@Serializable
data class DriveUser(val emailAddress: String = "", val displayName: String = "")

/** A file or folder in Drive, as the app asks for it ([DriveApi.ItemFields]). */
@Serializable
data class DriveItem(
    val id: String = "",
    val name: String = "",
    val mimeType: String = "",
    /** Drive writes the size as a string ("1234"); none for a folder. */
    val size: String? = null,
    val sha256Checksum: String? = null,
    val md5Checksum: String? = null,
    val createdTime: String? = null,
    val trashed: Boolean = false,
    val appProperties: Map<String, String> = emptyMap(),
    val parents: List<String> = emptyList(),
) {
    val bytes: Long? get() = size?.toLongOrNull()

    /** Whether Drive reported a checksum of the content (SHA-256 or MD5); it computes them for uploaded files. */
    val hasChecksum: Boolean get() = !sha256Checksum.isNullOrEmpty() || !md5Checksum.isNullOrEmpty()

    val created: Instant? get() = createdTime?.let {
        try {
            Instant.parse(it)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    /**
     * Whether Drive's own checksum of this file says it is the file with this SHA-256 (or, where Drive reports no
     * SHA-256, this MD5) and size. A checksum Drive doesn't report never counts as a match.
     */
    fun matches(size: Long, sha256: String, md5: String?): Boolean {
        if (bytes != size) return false
        val driveSha256 = sha256Checksum?.lowercase()
        if (!driveSha256.isNullOrEmpty()) return driveSha256 == sha256
        val driveMd5 = md5Checksum?.lowercase()
        return !driveMd5.isNullOrEmpty() && md5 != null && driveMd5 == md5
    }
}

@Serializable
private data class About(val user: DriveUser? = null)

@Serializable
private data class FileList(val files: List<DriveItem> = emptyList(), val nextPageToken: String? = null)

@Serializable
private data class NewFile(val name: String, val mimeType: String, val parents: List<String>)

@Serializable
private data class NewUpload(val name: String, val mimeType: String, val parents: List<String>, val appProperties: Map<String, String>)

@Serializable
private data class ErrorAnswer(val error: ErrorBody? = null)

@Serializable
private data class ErrorBody(val code: Int = 0, val message: String = "", val errors: List<ErrorItem> = emptyList(), val status: String = "")

@Serializable
private data class ErrorItem(val reason: String = "")
