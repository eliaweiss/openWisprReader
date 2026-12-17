package app.openwisprreader

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import kotlin.concurrent.thread

/**
 * Setup: the AI Gateway API key, and how to reach Summarize and Read aloud. The app needs no
 * special permission or setting; everything else happens in [SummarizeActivity].
 */
class MainActivity : Activity() {

    private lateinit var apiKey: EditText
    private lateinit var apiKeyStatus: TextView
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        apiKey = findViewById(R.id.api_key)
        apiKeyStatus = findViewById(R.id.api_key_status)
        findViewById<Button>(R.id.api_key_save).setOnClickListener {
            val key = apiKey.text.toString().trim()
            if (key.isNotEmpty()) ApiKeyStore.set(this, key)
            apiKey.text.clear()
            refresh()
        }
        findViewById<Button>(R.id.api_key_remove).setOnClickListener {
            ApiKeyStore.clear(this)
            refresh()
        }
        findViewById<Button>(R.id.api_key_test).setOnClickListener { testKey() }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    /** Summarizes one short sentence: proves the key works and the summary model is available to it. */
    private fun testKey() {
        val key = ApiKeyStore.get(this)
        if (key == null) {
            apiKeyStatus.setText(R.string.api_key_none)
            return
        }
        apiKeyStatus.setText(R.string.api_key_testing)
        thread(name = "openAiReader-key-test") {
            val result = runCatching { SummaryCall(key, TEST_TEXT).execute() }
            main.post {
                if (isDestroyed) return@post
                apiKeyStatus.text = result.fold(
                    onSuccess = { getString(R.string.api_key_test_ok, SummaryCall.MODEL) },
                    onFailure = { getString(R.string.api_key_test_failed, it.message ?: it.javaClass.simpleName) },
                )
            }
        }
    }

    private fun refresh() {
        apiKeyStatus.setText(if (ApiKeyStore.has(this)) R.string.api_key_saved else R.string.api_key_none)
    }

    private companion object {
        const val TEST_TEXT = "The team met on Monday and agreed to ship the new version on Friday."
    }
}
