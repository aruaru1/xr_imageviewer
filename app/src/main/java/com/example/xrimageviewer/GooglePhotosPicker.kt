package com.example.xrimageviewer

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.lifecycle.lifecycleScope
import com.example.stereoviewer.StereoImages
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject

internal class GooglePhotosPicker(
    private val activity: ComponentActivity,
    /** Context for this picker's dialogs, so they follow the SBS editor's theme. */
    private val dialogContext: () -> Context = { activity },
) {
    private val client = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).followSslRedirects(false).build()
    private val api = "https://photospicker.googleapis.com/v1/".toHttpUrl()
    private val sessions = api.newBuilder().addPathSegment("sessions").build()
    private var deliver: ((() -> Bitmap) -> Unit)? = null
    private var waiting: AlertDialog? = null
    private var job: Job? = null

    private fun readPhoto(url: HttpUrl, token: String): Bitmap {
        val request = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
        client.newCall(request).execute().use { response ->
            val body = response.body
            if (!response.isSuccessful || body == null) throw IOException("Google Photos media unavailable")
            val source = body.source()
            val limit = 32L * 1024 * 1024
            if (source.request(limit + 1)) throw IOException("Google Photos image is too large")
            return StereoImages.decode(ImageDecoder.createSource(ByteBuffer.wrap(source.readByteArray())), 2048)
        }
    }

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

    fun start(onPhoto: (() -> Bitmap) -> Unit) {
        if (deliver != null) return
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(activity) != ConnectionResult.SUCCESS) {
            showError("이 기기에서 Google Play 서비스를 사용할 수 없습니다. 클라우드 미디어 설정을 확인하세요.")
            return
        }
        deliver = onPhoto
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/photospicker.mediaitems.readonly")))
            .setOptOutIncludingGrantedScopes(true)
            .setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
            .build()
        Identity.getAuthorizationClient(activity).authorize(request)
            .addOnSuccessListener { result ->
                if (!activity.isDestroyed && deliver != null) accept(result)
            }.addOnFailureListener { error ->
                if (!activity.isDestroyed && deliver != null) authorizationFailed(error)
            }.addOnCanceledListener { deliver = null }
    }

    private fun accept(result: AuthorizationResult) {
        val resolution = result.pendingIntent
        val token = result.accessToken
        if (resolution != null) {
            authorization.launch(IntentSenderRequest.Builder(resolution.intentSender).build())
        } else if (!token.isNullOrBlank()) {
            runRequest {
                val body = """{"pickingConfig":{"maxItemCount":"1"}}""".toRequestBody("application/json".toMediaType())
                val details = apiCall(sessions, token) { post(body) }
                val link = GooglePhotosUrls.picker(details.getString("pickerUri")) ?: throw IOException("Unexpected Picker URL")
                val id = details.getString("id")
                showSession(token, id, Uri.parse(link.toString()), details.recommendedInterval())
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

    private fun showSession(token: String, id: String, link: Uri, interval: Long) {
        val session = sessions.newBuilder().addPathSegment(id).build()
        var nextCheck = SystemClock.elapsedRealtime() + interval
        var nextDelay = interval
        var opened = false
        val dialog = AlertDialog.Builder(dialogContext()).setTitle("Google 포토")
            .setMessage("위에서 선택한 Google 계정으로 포토에서 항목을 고른 뒤, 이 앱으로 돌아와 선택 완료를 확인하세요.")
            .setNeutralButton("포토 선택 화면 열기", null)
            .setNegativeButton("취소", null)
            .setPositiveButton("선택 완료 확인", null)
            .create()
        waiting = dialog
        dialog.setOnDismissListener {
            if (waiting === dialog) {
                waiting = null
                deliver = null
                job?.cancel()
            }
        }
        dialog.show()
        fun openLink() {
            try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, link))
                opened = true
            } catch (_: ActivityNotFoundException) {
                dialog.setMessage("Google 포토 선택 화면을 열 앱이 없습니다. 웹 브라우저를 설치한 뒤 다시 여세요.")
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { openLink() }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!opened) {
                openLink()
                return@setOnClickListener
            }
            if (job?.isActive == true) return@setOnClickListener
            if (SystemClock.elapsedRealtime() < nextCheck) {
                Toast.makeText(activity, "잠시 후 다시 확인하세요.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            runRequest {
                val state = apiCall(session, token)
                nextDelay = state.recommendedInterval(nextDelay)
                nextCheck = SystemClock.elapsedRealtime() + nextDelay
                if (!state.optBoolean("mediaItemsSet")) {
                    dialog.setMessage("아직 선택이 완료되지 않았습니다. 포토에서 완료를 누른 뒤 이 앱으로 돌아오세요.")
                    return@runRequest
                }
                val list = api.newBuilder().addPathSegment("mediaItems").addQueryParameter("sessionId", id).build()
                val item = apiCall(list, token).optJSONArray("mediaItems")?.optJSONObject(0)
                    ?: throw IOException("No picker item")
                val file = item.getJSONObject("mediaFile")
                if (!file.getString("mimeType").startsWith("image/")) {
                    failRequest("SBS 원본으로 사용할 사진을 선택하세요.")
                    return@runRequest
                }
                val url = GooglePhotosUrls.photo(file.getString("baseUrl"))
                    ?: throw IOException("Unsupported Google Photos media URL")
                val callback = deliver
                deliver = null
                waiting = null
                dialog.dismiss()
                callback?.invoke { readPhoto(url, token) }
            }
        }
        openLink()
    }

    private fun runRequest(block: suspend () -> Unit) {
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
            AlertDialog.Builder(dialogContext()).setTitle("Google 포토")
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

    private class PickerHttpError(val status: Int) : IOException()
}
