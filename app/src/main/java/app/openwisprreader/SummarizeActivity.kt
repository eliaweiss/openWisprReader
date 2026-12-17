package app.openwisprreader

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * The reader pop-up: text is split into sentences ([Sentences]) and read one at a time by
 * [SentencePlayer], with the current sentence highlighted and kept in view, and previous,
 * play/pause and next controls, as in pocket-speak.
 *
 * What it does depends on the component that started it:
 * - SummarizeActivity ("Summarize"): summarizes the text, then reads the summary;
 * - the ReadAloud alias ("Read aloud"): reads the text itself.
 *
 * Where the text comes from depends on the intent, and every source goes through [begin]:
 * - ACTION_PROCESS_TEXT, the text-selection menu: EXTRA_PROCESS_TEXT (never written back);
 * - ACTION_SEND, the share sheet: EXTRA_TEXT;
 * - [EXTRA_SOURCE] = [SOURCE_CLIPBOARD], the Quick Settings tiles: the clipboard. Since
 *   Android 10 only the focused app may read it, so it is read in [onWindowFocusChanged], never
 *   in onCreate.
 *
 * A summary comes from Mercury 3 ([SummaryCall]) and is then read the same way. Closing the
 * pop-up ends the reading; a newer pop-up taking over the reading closes this one.
 */
class SummarizeActivity : Activity(), SentencePlayer.Listener {

    private lateinit var title: TextView
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var scroll: ScrollView
    private lateinit var body: TextView
    private lateinit var controls: View
    private lateinit var play: ImageButton
    private lateinit var copy: ImageButton

    private val entry get() = componentName.className.substringAfterLast('.')
    private val summarize get() = entry != READ_ALOUD
    private val fromClipboard get() = intent.getStringExtra(EXTRA_SOURCE) == SOURCE_CLIPBOARD

    private var started = false
    private var summaryCall: SummaryCall? = null
    private var split: Sentences.Split? = null
    private var session = -1L
    private var highlight: BackgroundColorSpan? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_summarize)
        title = findViewById(R.id.reader_title)
        status = findViewById(R.id.reader_status)
        progress = findViewById(R.id.reader_progress)
        scroll = findViewById(R.id.reader_scroll)
        body = findViewById(R.id.reader_text)
        controls = findViewById(R.id.reader_controls)
        play = findViewById(R.id.reader_play)
        copy = findViewById(R.id.reader_copy)

        title.setText(if (summarize) R.string.summary_title else R.string.reader_title)
        showStatus(getString(R.string.reader_preparing))

        // The pop-up is 95% of the screen wide and grows with the text up to 95% of its height;
        // beyond that the text scrolls inside it.
        // The usable area is the screen between the status and navigation bars.
        val metrics = windowManager.currentWindowMetrics
        val bars = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        val usableWidth = metrics.bounds.width() - bars.left - bars.right
        val usableHeight = metrics.bounds.height() - bars.top - bars.bottom
        window.setLayout((usableWidth * SIZE).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
        val root = findViewById<View>(R.id.reader_root)
        root.viewTreeObserver.addOnGlobalLayoutListener {
            val maxText = (usableHeight * SIZE).toInt() - (root.height - scroll.height)
            if (scroll.height > maxText && maxText > 0) {
                scroll.layoutParams = scroll.layoutParams.apply { height = maxText }
            }
        }

        findViewById<ImageButton>(R.id.reader_close).setOnClickListener { finish() }
        findViewById<ImageButton>(R.id.reader_previous).setOnClickListener { if (owns()) SentencePlayer.previous() }
        findViewById<ImageButton>(R.id.reader_next).setOnClickListener { if (owns()) SentencePlayer.next() }
        play.setOnClickListener { if (owns()) SentencePlayer.togglePause() else split?.let(::read) }
        copy.setOnClickListener {
            split?.let {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText(title.text, it.text))
                Toast.makeText(this, R.string.preview_copied, Toast.LENGTH_SHORT).show()
            }
        }

        if (!fromClipboard) begin(textFromIntent(intent))
    }

    /** The text handed over by the selection menu or the share sheet. */
    private fun textFromIntent(intent: Intent): String? = when (intent.action) {
        Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
        Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
        else -> null
    }?.toString()

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && fromClipboard && !started) {
            // Only now, with window focus, does Android hand this app the clipboard.
            val clip = runCatching { getSystemService(ClipboardManager::class.java).primaryClip }.getOrNull()
            when {
                clip == null || clip.itemCount == 0 -> begin(null, getString(R.string.clipboard_empty))
                !clip.description.hasMimeType("text/*") -> begin(null, getString(R.string.clipboard_not_text))
                else -> begin(clip.getItemAt(0).coerceToText(this)?.toString(), getString(R.string.clipboard_empty))
            }
        }
    }

    private fun owns() = SentencePlayer.isCurrent(session)

    /** The one entry for every source. [emptyMessage] is shown when there is no text. */
    private fun begin(raw: String?, emptyMessage: String = getString(R.string.nothing_to_read)) {
        started = true
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return fail(emptyMessage)
        val key = ApiKeyStore.get(this) ?: return fail(getString(R.string.api_key_needed))
        AppLog.d(TAG, "reader: $entry, ${intent.action ?: "clipboard"}, ${text.length} chars")
        if (!summarize) {
            read(Sentences.split(text))
            return
        }
        showStatus(getString(R.string.summary_working, "%,d".format(text.length)))
        val c = SummaryCall(key, text, onRetry = RetryListener { next, max, reason ->
            runOnUiThread { if (summaryCall != null) showStatus(getString(R.string.retrying_notice, reason, next, max)) }
        })
        summaryCall = c
        thread(name = "openWisprReader-summary") {
            val begun = System.currentTimeMillis()
            val result = runCatching { c.execute() }
            val elapsed = System.currentTimeMillis() - begun
            runOnUiThread {
                if (isDestroyed || summaryCall !== c) return@runOnUiThread
                summaryCall = null
                result.fold(
                    onSuccess = {
                        AppLog.d(TAG, "summary: ${text.length} -> ${it.length} chars in $elapsed ms")
                        read(Sentences.split(it))
                    },
                    onFailure = { e ->
                        AppLog.w(TAG, "summary failed: ${e.brief()}")
                        showStatus(getString(R.string.summary_failed, e.message ?: e.javaClass.simpleName)) { begin(raw) }
                    },
                )
            }
        }
    }

    private fun read(s: Sentences.Split) {
        if (s.sentences.isEmpty()) return fail(getString(R.string.nothing_to_read))
        val key = ApiKeyStore.get(this) ?: return fail(getString(R.string.api_key_needed))
        split = s
        body.setText(s.text, TextView.BufferType.SPANNABLE)
        showStatus(null)
        scroll.visibility = View.VISIBLE
        controls.visibility = View.VISIBLE
        copy.isEnabled = true
        session = SentencePlayer.start(key, s.sentences, this)
    }

    override fun onSentence(index: Int, status: SentencePlayer.Status) {
        val s = split ?: return
        // No status line while reading; a loading sentence shows as a spinner on the play button.
        showStatus(null)
        val loading = status == SentencePlayer.Status.LOADING
        progress.visibility = if (loading) View.VISIBLE else View.GONE
        val playing = status == SentencePlayer.Status.PLAYING || loading
        play.setImageResource(if (loading) 0 else if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = getString(if (playing) R.string.reader_pause else R.string.reader_play)
        highlight(if (status == SentencePlayer.Status.DONE) null else s.ranges[index])
    }

    /** Marks the sentence being read and scrolls it into view. */
    private fun highlight(range: IntRange?) {
        val text = body.text as? Spannable ?: return
        highlight?.let(text::removeSpan)
        highlight = null
        if (range == null || range.isEmpty()) return
        val span = BackgroundColorSpan(getColor(R.color.accent_container))
        text.setSpan(span, range.first, range.last + 1, SpannableString.SPAN_EXCLUSIVE_EXCLUSIVE)
        highlight = span
        body.post {
            val layout = body.layout ?: return@post
            val top = layout.getLineTop(layout.getLineForOffset(range.first))
            val bottom = layout.getLineBottom(layout.getLineForOffset(range.last))
            val visibleTop = scroll.scrollY
            val visibleBottom = visibleTop + scroll.height
            if (top < visibleTop || bottom > visibleBottom) scroll.smoothScrollTo(0, (top - scroll.height / 4).coerceAtLeast(0))
        }
    }

    override fun onError(message: String) {
        progress.visibility = View.GONE
        showStatus(getString(R.string.speech_failed, message)) { if (owns()) SentencePlayer.togglePause() }
        play.setImageResource(R.drawable.ic_play)
    }

    override fun onRetrying(reason: String, nextAttempt: Int, maxAttempts: Int) {
        showStatus(getString(R.string.retrying_notice, reason, nextAttempt, maxAttempts))
    }

    /** A newer pop-up took over the reading: this one is done. */
    override fun onEnded() {
        if (!isFinishing) finish()
    }

    private fun fail(message: String) = showStatus(message)

    /**
     * The status line holds messages only (summarizing, nothing to read, errors); null hides it.
     * With [retry], tapping the line tries again.
     */
    private fun showStatus(message: String?, retry: (() -> Unit)? = null) {
        status.text = if (message != null && retry != null) getString(R.string.tap_to_retry, message) else message
        status.visibility = if (message == null) View.GONE else View.VISIBLE
        if (retry != null) status.setOnClickListener { retry() } else status.setOnClickListener(null)
        status.isClickable = retry != null
    }

    override fun onDestroy() {
        summaryCall?.cancel()
        summaryCall = null
        if (owns()) SentencePlayer.stop()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "openWisprReader"
        /** Share of the screen the pop-up may take, across and down. */
        const val SIZE = 0.95f
        /** The "Read aloud" activity-alias in the manifest. */
        const val READ_ALOUD = "ReadAloud"
    }
}

/** Set by the Quick Settings tiles: read the text from the clipboard once the pop-up has focus. */
const val EXTRA_SOURCE = "source"
const val SOURCE_CLIPBOARD = "clipboard"
