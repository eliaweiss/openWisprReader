package app.openwisprreader

import android.app.Activity
import android.app.StatusBarManager
import android.content.ComponentName
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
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
    private lateinit var tilesStatus: TextView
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

        tilesStatus = findViewById(R.id.tiles_status)
        findViewById<Button>(R.id.tile_add_summarize).setOnClickListener {
            requestTile(SummarizeTileService::class.java, R.string.summarize_label, R.drawable.ic_tile_summarize)
        }
        findViewById<Button>(R.id.tile_add_read_aloud).setOnClickListener {
            requestTile(ReadAloudTileService::class.java, R.string.read_aloud_label, R.drawable.ic_tile_read_aloud)
        }
    }

    /**
     * Asks System UI to add a tile; it shows its own "Add tile?" dialog (Android 13+, which is
     * minSdk). Works on launchers such as Samsung One UI that keep their own tile list.
     */
    private fun requestTile(service: Class<*>, label: Int, icon: Int) {
        val name = getString(label)
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, service),
            name,
            Icon.createWithResource(this, icon),
            mainExecutor,
        ) { result ->
            if (isDestroyed) return@requestAddTileService
            tilesStatus.visibility = View.VISIBLE
            tilesStatus.text = when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> getString(R.string.tile_added, name)
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> getString(R.string.tile_already_added, name)
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> getString(R.string.tile_not_added, name)
                else -> getString(R.string.tile_add_failed, name, result)
            }
        }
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
