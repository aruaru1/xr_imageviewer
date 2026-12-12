package com.example.xrimageviewer

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.sink
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject

/** Temporary copies of Google Photos picks, one folder per import; cleared on the next app start. */
internal val Context.googlePhotosRoot: File get() = File(cacheDir, "google-photos")

internal fun File.isInside(folder: File): Boolean = path.startsWith(folder.path + File.separator)

internal fun Uri.localFile(): File? = if (scheme == "file") path?.let(::File) else null

/** An HTTP answer from Google Photos other than success. */
internal class PickerHttpError(val status: Int) : IOException("HTTP $status") {
    /** Busy or failing servers may answer on the next try; a rejected or expired request will not. */
    val temporary get() = status == 429 || status >= 500
}

/** Runs [block] again after connection errors, up to [attempts] times in all. */
internal suspend fun <T> retryConnection(attempts: Int, waitMs: Long, block: suspend () -> T): T {
    repeat(attempts - 1) {
        try {
            return block()
        } catch (failure: IOException) {
            if (failure is PickerHttpError && !failure.temporary) throw failure
        }
        delay(waitMs)
    }
    return block()
}

/** A photo copied from Google Photos into the app's temporary storage. */
internal data class PickedPhoto(val file: File, val name: String)

/**
 * Google Photos Picker API flow: choose an account, pick one or more photos in Google's picker, and receive
 * copies in [PickedPhoto.file]. The picker page closes itself after "완료" (`/autoclose`) and the app polls
 * the session, so the user does not have to come back and confirm.
 */
internal class GooglePhotosPicker(
    private val activity: ComponentActivity,
    /** Context for this picker's dialogs, so they follow the SBS editor's theme. */
    private val dialogContext: () -> Context = { activity },
    /** Short notices in the app's own themed status line instead of a system toast. */
    private val notify: (String) -> Unit = { Toast.makeText(activity, it, Toast.LENGTH_SHORT).show() },
) {
    private val client = OkHttpClient.Builder().callTimeout(60, TimeUnit.SECONDS).followSslRedirects(false).build()
    private val api = "https://photospicker.googleapis.com/v1/".toHttpUrl()
    private val sessions = api.newBuilder().addPathSegment("sessions").build()
    private var deliver: ((List<PickedPhoto>) -> Unit)? = null
    private var request: PickRequest? = null
    private var waiting: AlertDialog? = null
    private var job: Job? = null

    private class PickRequest(val maxItems: Int, val folder: File)

    private val authorization = activity.registerForActivityResult(StartIntentSenderForResult()) { result ->
        if (deliver != null) {
            if (result.resultCode == Activity.RESULT_OK) {
                try {
                    accept(Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(result.data))
                } catch (error: ApiException) {
                    authorizationFailed(error)
                }
            } else deliver = null
        }
    }

    /**
     * Starts a pick of up to [maxItems] photos (videos are skipped), copied into the new [folder]. After
     * [onPhotos] the caller owns the folder; when the pick is cancelled or fails it is removed here.
     */
    fun start(maxItems: Int, folder: File, onPhotos: (List<PickedPhoto>) -> Unit) {
        if (deliver != null) return
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(activity) != ConnectionResult.SUCCESS) {
            showError("이 기기에서 Google Play 서비스를 사용할 수 없습니다. 클라우드 미디어 설정을 확인하세요.")
            return
        }
        deliver = onPhotos
        request = PickRequest(maxItems.coerceIn(1, MAX_ITEMS), folder)
        val authorizationRequest = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/photospicker.mediaitems.readonly")))
            .setOptOutIncludingGrantedScopes(true)
            .setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
            .build()
        Identity.getAuthorizationClient(activity).authorize(authorizationRequest)
            .addOnSuccessListener { result ->
                if (!activity.isDestroyed && deliver != null) accept(result)
            }.addOnFailureListener { error ->
                if (!activity.isDestroyed && deliver != null) authorizationFailed(error)
            }.addOnCanceledListener { deliver = null }
    }

    private fun accept(result: AuthorizationResult) {
        val resolution = result.pendingIntent
        val token = result.accessToken
        val pick = request
        if (resolution != null) {
            authorization.launch(IntentSenderRequest.Builder(resolution.intentSender).build())
        } else if (!token.isNullOrBlank() && pick != null) {
            runRequest {
                val body = """{"pickingConfig":{"maxItemCount":"${pick.maxItems}"}}""".toRequestBody("application/json".toMediaType())
                val details = apiCall(sessions, token) { post(body) }
                val link = GooglePhotosUrls.picker(details.getString("pickerUri"))?.let(GooglePhotosUrls::autoclose)
                    ?: throw IOException("Unexpected Picker URL")
                showSession(token, details.getString("id"), Uri.parse(link.toString()), details.recommendedInterval(), pick)
            }
        } else authorizationFailed(null)
    }

    private fun authorizationFailed(error: Exception?) {
        deliver = null
        val message = when ((error as? ApiException)?.statusCode) {
            CommonStatusCodes.DEVELOPER_ERROR ->
                "이 APK의 Google Cloud Android OAuth 등록을 확인하세요. 클라우드 미디어 설정은 별도로 사용할 수 있습니다."
            else -> "Google 계정 연결을 완료하지 못했습니다. 기기의 Google 계정과 Google Play 서비스를 확인하세요."
        }
        showError(message)
    }

    private fun showSession(token: String, id: String, link: Uri, interval: Long, pick: PickRequest) {
        val session = sessions.newBuilder().addPathSegment(id).build()
        val prompt = if (pick.maxItems > 1) "Google 포토에서 사진을 여러 장 고른 뒤 \"완료\"를 누르세요. 자동으로 돌아와 가져옵니다."
            else "Google 포토에서 사진을 고른 뒤 \"완료\"를 누르세요. 자동으로 돌아와 가져옵니다."
        val dialog = activity.themedAlert(dialogContext()).setTitle("Google 포토")
            .setMessage(prompt)
            .setNeutralButton("선택 화면 다시 열기", null)
            .setNegativeButton("취소", null)
            .create()
        waiting = dialog
        dialog.setOnDismissListener {
            if (waiting === dialog) {
                waiting = null
                deliver = null
                job?.cancel()
                client.dispatcher.cancelAll()
                deleteSession(session, token)
            }
        }
        dialog.show()
        fun openLink() {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, link))
            } catch (_: ActivityNotFoundException) {
                dialog.setMessage("Google 포토 선택 화면을 열 앱이 없습니다. 웹 브라우저를 설치한 뒤 다시 여세요.")
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { openLink() }
        openLink()
        runRequest {
            var delayMs = interval
            var delivered = false
            try { while (isActive) {
                delay(delayMs)
                // The connection often drops for a moment while the browser is in front.
                val state = retryConnection(POLL_ATTEMPTS, delayMs) { apiCall(session, token) }
                delayMs = state.recommendedInterval(delayMs)
                if (!state.optBoolean("mediaItemsSet")) continue
                val items = retryConnection(3, 1_000) { listItems(id, token) }
                val photos = items.filter { it.mimeType.startsWith("image/") }.take(pick.maxItems)
                if (photos.isEmpty()) {
                    failRequest("사진을 선택하세요. 영상은 Google 포토 앱에서 공유로 보내 주세요.")
                    return@runRequest
                }
                pick.folder.mkdirs()
                val copied = photos.mapIndexedNotNull { index, item ->
                    dialog.setMessage("가져오는 중… ${index + 1} / ${photos.size}")
                    try {
                        retryConnection(2, 1_000) { download(item, token, pick.folder, index) }
                    } catch (_: IOException) {
                        ensureActive()
                        null
                    }
                }
                if (copied.isEmpty()) throw IOException("No photo could be copied")
                val callback = deliver
                delivered = callback != null
                deliver = null
                waiting = null
                dialog.dismiss()
                deleteSession(session, token)
                val failed = photos.size - copied.size
                if (failed == 0) {
                    if (photos.size < items.size) notify("영상 ${items.size - photos.size}개는 건너뛰었습니다.")
                    callback?.invoke(copied)
                } else {
                    // Said in a dialog first: the list or editor that opens next would cover a short notice.
                    activity.themedAlert(dialogContext()).setTitle("Google 포토")
                        .setMessage("사진 ${photos.size}장 중 ${copied.size}장을 가져왔습니다. " +
                            "나머지 ${failed}장은 가져오지 못했습니다. 필요하면 그 사진만 다시 선택하세요.")
                        .setPositiveButton("확인", null)
                        .setOnDismissListener { callback?.invoke(copied) }
                        .show()
                }
                return@runRequest
            } } finally {
                if (!delivered) withContext(NonCancellable + Dispatchers.IO) { pick.folder.deleteRecursively() }
            }
        }
    }

    private class PickedItem(val baseUrl: String, val mimeType: String, val name: String)

    private suspend fun listItems(id: String, token: String): List<PickedItem> {
        val items = mutableListOf<PickedItem>()
        var page: String? = null
        do {
            val url = api.newBuilder().addPathSegment("mediaItems").addQueryParameter("sessionId", id)
                .addQueryParameter("pageSize", "100").apply { page?.let { addQueryParameter("pageToken", it) } }.build()
            val response = apiCall(url, token)
            val array = response.optJSONArray("mediaItems")
            if (array != null) for (index in 0 until array.length()) {
                val file = array.getJSONObject(index).getJSONObject("mediaFile")
                items += PickedItem(file.getString("baseUrl"), file.getString("mimeType"), file.optString("filename"))
            }
            page = response.optString("nextPageToken").takeIf { it.isNotBlank() }
        } while (page != null && items.size < MAX_ITEMS)
        return items
    }

    private suspend fun download(item: PickedItem, token: String, folder: File, index: Int): PickedPhoto =
        withContext(Dispatchers.IO) {
            val url = GooglePhotosUrls.photo(item.baseUrl) ?: throw IOException("Unsupported Google Photos media URL")
            val name = GooglePhotosUrls.safeFileName(item.name, item.mimeType, index)
            val target = File(folder, name)
            val partial = File(folder, "$name.part")
            val call = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
            try {
                client.newCall(call).execute().use { response ->
                    if (!response.isSuccessful) throw PickerHttpError(response.code)
                    val source = response.body?.source() ?: throw IOException("Google Photos media unavailable")
                    // 413: too large for this app, so trying again does not help.
                    if (source.request(MAX_PHOTO_BYTES + 1)) throw PickerHttpError(413)
                    partial.sink().use { sink -> source.readAll(sink) }
                }
                if (!partial.renameTo(target)) throw IOException("Cannot keep the copied photo")
            } finally {
                partial.delete()
            }
            PickedPhoto(target, name)
        }

    private fun deleteSession(session: HttpUrl, token: String) {
        activity.lifecycleScope.launch(Dispatchers.IO) {
            try {
                client.newCall(Request.Builder().url(session).header("Authorization", "Bearer $token").delete().build())
                    .execute().close()
            } catch (_: IOException) {
                // Sessions also expire on their own.
            }
        }
    }

    private fun runRequest(block: suspend CoroutineScope.() -> Unit) {
        job = activity.lifecycleScope.launch {
            try {
                block()
            } catch (error: PickerHttpError) {
                failRequest(when (error.status) {
                    401, 404 -> "Google 포토 선택이 만료되었습니다. 계정을 선택해 다시 시작하세요."
                    403 -> "Google Photos Picker API와 이 앱의 액세스 허용 설정을 확인하세요."
                    else -> "Google 포토에 연결할 수 없습니다. 잠시 후 다시 시도하세요."
                })
            } catch (_: IOException) {
                ensureActive()
                failRequest("Google 포토에서 파일을 가져오지 못했습니다. 연결 상태를 확인하세요.")
            } catch (_: JSONException) {
                failRequest("Google 포토가 반환한 선택 정보를 읽을 수 없습니다.")
            }
        }
    }

    private fun failRequest(message: String) {
        deliver = null
        val dialog = waiting
        waiting = null
        dialog?.dismiss()
        showError(message)
    }

    private fun showError(message: String) {
        if (!activity.isFinishing && !activity.isDestroyed) {
            activity.themedAlert(dialogContext()).setTitle("Google 포토")
                .setMessage(message).setPositiveButton("확인", null).show()
        }
    }

    private suspend fun apiCall(url: HttpUrl, token: String, method: Request.Builder.() -> Unit = {}): JSONObject =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url).header("Authorization", "Bearer $token").apply(method).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw PickerHttpError(response.code)
                JSONObject(response.body?.string() ?: throw IOException("Empty Picker response"))
            }
        }

    private fun JSONObject.recommendedInterval(fallback: Long = 3_000): Long =
        optJSONObject("pollingConfig")?.optString("pollInterval")?.removeSuffix("s")
            ?.toDoubleOrNull()?.times(1000)?.toLong()?.coerceAtLeast(1_000) ?: fallback

    fun close() {
        deliver = null
        waiting?.dismiss()
        job?.cancel()
    }

    companion object {
        const val MAX_ITEMS = 50
        private const val POLL_ATTEMPTS = 10
        private const val MAX_PHOTO_BYTES = 32L * 1024 * 1024
    }
}
