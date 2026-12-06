package io.github.hamidbahreini.remember.data.drive

import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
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
        val about = decode(About.serializer(), call(token, Request.Builder().url(url).get()))
        return about.user?.takeIf { it.emailAddress.isNotBlank() } ?: throw DriveException(200, null, "about.get returned no account")
    }

    /**
     * The id of the folder [name] that the app made, wherever I moved it in my Drive; the oldest if there are
     * several; null if there is none (or only one in the trash).
     */
    suspend fun findFolder(token: String, name: String): String? {
        val url = url("drive/v3/files")
            .addQueryParameter("q", "name = '${quoted(name)}' and mimeType = '$FolderType' and trashed = false")
            .addQueryParameter("spaces", "drive")
            .addQueryParameter("orderBy", "createdTime")
            .addQueryParameter("pageSize", "10")
            .addQueryParameter("fields", "files(id)")
            .build()
        return decode(FileList.serializer(), call(token, Request.Builder().url(url).get())).files.firstOrNull()?.id
    }

    /** Makes the folder [name] at the top of my Drive and returns its id. */
    suspend fun createFolder(token: String, name: String): String {
        val url = url("drive/v3/files").addQueryParameter("fields", "id").build()
        val body = json.encodeToString(NewFile.serializer(), NewFile(name = name, mimeType = FolderType, parents = listOf("root")))
        val created = decode(DriveFile.serializer(), call(token, Request.Builder().url(url).post(body.toRequestBody(JsonType))))
        return created.id.takeIf { it.isNotBlank() } ?: throw DriveException(200, null, "files.create returned no id")
    }

    private fun url(path: String) = baseUrl.newBuilder().addPathSegments(path)

    /** Runs a request and returns the body of a successful answer; a refused one throws [DriveException]. */
    private suspend fun call(token: String, request: Request.Builder): String {
        val call = http.newCall(request.header("Authorization", "Bearer $token").build())
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    continuation.resumeWith(runCatching { response.use(::bodyOf) })
                }
            })
        }
    }

    private fun bodyOf(response: Response): String {
        val text = response.body.string()
        if (response.isSuccessful) return text
        val error = try {
            json.decodeFromString(ErrorAnswer.serializer(), text).error
        } catch (e: SerializationException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
        throw DriveException(response.code, error?.errors?.firstOrNull()?.reason, error?.message ?: response.message)
    }

    private fun <T> decode(serializer: kotlinx.serialization.KSerializer<T>, text: String): T = try {
        json.decodeFromString(serializer, text)
    } catch (e: SerializationException) {
        throw DriveException(200, null, "unexpected answer: ${e.message}")
    } catch (e: IllegalArgumentException) {
        throw DriveException(200, null, "unexpected answer: ${e.message}")
    }

    companion object {
        val GoogleApis: HttpUrl = "https://www.googleapis.com/".toHttpUrl()
        const val FolderType = "application/vnd.google-apps.folder"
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
}

@Serializable
data class DriveUser(val emailAddress: String = "", val displayName: String = "")

@Serializable
private data class About(val user: DriveUser? = null)

@Serializable
private data class DriveFile(val id: String = "")

@Serializable
private data class FileList(val files: List<DriveFile> = emptyList())

@Serializable
private data class NewFile(val name: String, val mimeType: String, val parents: List<String>)

@Serializable
private data class ErrorAnswer(val error: ErrorBody? = null)

@Serializable
private data class ErrorBody(val code: Int = 0, val message: String = "", val errors: List<ErrorItem> = emptyList(), val status: String = "")

@Serializable
private data class ErrorItem(val reason: String = "")
