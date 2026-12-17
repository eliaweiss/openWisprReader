package app.openwisprreader

import org.json.JSONObject
import java.io.IOException

/** A non-2xx reply from AI Gateway. The message never contains the API key. */
class GatewayException(val status: Int, message: String, val retryAfterMs: Long? = null) : IOException(message)

/** A Retry-After header in seconds; the date form is ignored and the normal backoff applies. */
fun parseRetryAfterMs(header: String?): Long? = header?.trim()?.toLongOrNull()?.times(1_000)

/** "HTTP 401: <the gateway's own message>", for the user. */
fun gatewayErrorMessage(status: Int, body: String?): String {
    val detail = body?.let {
        try {
            val json = JSONObject(it)
            json.optJSONObject("error")?.optString("message")?.takeIf { m -> m.isNotEmpty() }
                ?: json.optString("message").takeIf { m -> m.isNotEmpty() }
        } catch (e: Exception) {
            null
        }
    } ?: body?.take(200)?.takeIf { it.isNotBlank() }
    return if (detail != null) "HTTP $status: $detail" else "HTTP $status"
}
