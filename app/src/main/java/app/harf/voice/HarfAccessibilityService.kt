package app.harf.voice

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Watches which text field has focus in any app, shows the floating orb next to it, and types the
 * recognized Persian text straight into that field.
 */
class HarfAccessibilityService : AccessibilityService(), Dictation.Listener, BubbleOverlay.Callbacks {

    companion object {
        @Volatile var running = false
            private set
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var bubble: BubbleOverlay
    private lateinit var dictation: Dictation

    private var target: AccessibilityNodeInfo? = null
    private var targetPkg: CharSequence? = null
    private var dismissedFor: Int = 0 // hash of the field the user dismissed the orb on
    private var busy = false          // listening or processing

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        bubble = BubbleOverlay(this, this)
        dictation = Dictation(this, this)
        AsrEngine.ensureLoaded(this)
        scope.launch {
            Prefs.version.collect {
                if (::bubble.isInitialized) { bubble.refreshSize(); updateVisibility() }
            }
        }
        updateVisibility()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || busy) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                main.removeCallbacks(refresh)
                main.postDelayed(refresh, 120)
            }
        }
    }

    private val refresh = Runnable { refreshTarget() }

    private fun findEditable(): AccessibilityNodeInfo? {
        val node = try { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } catch (_: Throwable) { null }
        if (node != null && node.isEditable && !node.isPassword) return node
        return null
    }

    private fun refreshTarget() {
        if (busy) return
        val node = findEditable()
        if (node != null) {
            target = node
            targetPkg = node.packageName
        } else {
            target = null
        }
        updateVisibility()
    }

    private fun updateVisibility() {
        if (!::bubble.isInitialized) return
        if (busy) { bubble.show(); return }
        val t = target
        val key = t?.let { (it.packageName?.toString() + it.viewIdResourceName + it.windowId).hashCode() } ?: 0
        if (dismissedFor != 0 && key != dismissedFor) dismissedFor = 0
        val want = Prefs.bubbleEnabled && (if (Prefs.onlyWhenTyping) t != null else true) &&
                !(dismissedFor != 0 && key == dismissedFor)
        if (want) bubble.show() else bubble.hide()
    }

    // ---- orb gestures ----
    override fun onTap() {
        if (dictation.isActive) stopListening() else if (!busy) startListening()
    }

    override fun onHoldStart() { if (!busy) startListening() }
    override fun onHoldEnd() { if (dictation.isActive) stopListening() }

    override fun onDismissed() {
        val t = target
        dismissedFor = t?.let { (it.packageName?.toString() + it.viewIdResourceName + it.windowId).hashCode() } ?: 1
        bubble.hide()
    }

    private fun startListening() {
        if (target == null) target = findEditable()
        busy = true
        bubble.setListening(true)
        val title = try { rootInActiveWindow?.let { r -> windowTitle(r) } } catch (_: Throwable) { null }
        MicService.begin(this) {
            main.post {
                if (!dictation.start(title)) {
                    busy = false
                    bubble.setDone(false)
                    MicService.end(this)
                }
            }
        }
    }

    private fun windowTitle(root: AccessibilityNodeInfo): String? {
        // a light hint for the recognizer: the toolbar/chat title often contains names
        val w = windows.firstOrNull { it.isActive } ?: return null
        return w.title?.toString()?.takeIf { it.isNotBlank() && it.length < 80 }
    }

    private fun stopListening() {
        dictation.stop()
    }

    // ---- dictation callbacks ----
    override fun onLevel(level: Float) = bubble.orb.setLevel(level)

    override fun onPartial(text: String) { if (dictation.isActive) bubble.showPreview(text) }

    override fun onProcessing() {
        bubble.setProcessing()
        MicService.end(this)
    }

    override fun onFinal(text: String) {
        busy = false
        val ok = text.isNotBlank() && insertText(text)
        bubble.setDone(ok)
        main.postDelayed({ refreshTarget() }, 300)
    }

    override fun onError(message: String) {
        busy = false
        bubble.setDone(false)
        MicService.end(this)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // ---- typing into the focused field ----
    private fun insertText(raw: String): Boolean {
        val node = findEditable() ?: target?.takeIf { it.refresh() && it.isEditable } ?: run {
            copyToClipboard(raw)
            Toast.makeText(this, "کادر متنی پیدا نشد؛ متن در کلیپ‌بورد کپی شد", Toast.LENGTH_SHORT).show()
            return true
        }

        val showingHint = Build.VERSION.SDK_INT >= 26 && node.isShowingHintText
        val existing = if (showingHint) "" else node.text?.toString() ?: ""
        var s = node.textSelectionStart
        var e = node.textSelectionEnd
        if (s < 0 || s > existing.length) { s = existing.length; e = s }
        if (e < s || e > existing.length) e = s
        val before = existing.substring(0, s)
        val after = existing.substring(e)

        var ins = raw
        if (Prefs.autoSpace) {
            if (before.isNotEmpty() && !before.last().isWhitespace()) ins = " $ins"
            if (after.isNotEmpty() && !after.first().isWhitespace()) ins = "$ins "
        }

        // Web/Compose fields often hold partial text; pasting is safer there.
        val cls = node.className?.toString() ?: ""
        val native = cls.contains("EditText") || cls.contains("AutoCompleteTextView")
        if (native) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, before + ins + after)
            }
            if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                val cur = before.length + ins.length
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cur)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cur)
                })
                return true
            }
        }
        return paste(node, ins)
    }

    private fun paste(node: AccessibilityNodeInfo, text: String): Boolean {
        val cm = getSystemService(ClipboardManager::class.java)
        val old = try { cm.primaryClip } catch (_: Throwable) { null }
        cm.setPrimaryClip(ClipData.newPlainText("Harf", text))
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        if (ok && old != null) main.postDelayed({ try { cm.setPrimaryClip(old) } catch (_: Throwable) {} }, 600)
        if (!ok) Toast.makeText(this, "متن در کلیپ‌بورد کپی شد؛ نگه دارید و «جای‌گذاری» را بزنید", Toast.LENGTH_SHORT).show()
        return true
    }

    private fun copyToClipboard(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Harf", text))
    }

    override fun onInterrupt() {
        if (::dictation.isInitialized) dictation.cancel()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        running = false
        if (::dictation.isInitialized) dictation.cancel()
        if (::bubble.isInitialized) bubble.destroy()
        scope.cancel()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }
}
