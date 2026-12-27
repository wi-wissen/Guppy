package io.github.wi_wissen.goldfish.webapp

import android.util.Base64
import android.webkit.WebView
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import kotlin.coroutines.resume

/**
 * Files a website makes itself ("Save" in GeoGebra, a certificate of ANTON). They exist only inside the page, under an
 * address that starts with "blob:". A web view reports the wish to save one, but hands out neither the file nor its
 * name. So the page is asked for both, piece by piece. It gets nothing it could call.
 */
class PageFiles(private val view: WebView, private val name: String, val type: String, val size: Long) {
    /** What the page has named the file, or null. */
    val named: String? get() = name.ifEmpty { null }

    /** The piece that begins [at]. Throws [IOException], also if the page was left meanwhile. */
    suspend fun read(at: Long): ByteArray {
        val answer = view.ask("read($at)")?.optString("data") ?: throw IOException("the page does not answer")
        return try {
            Base64.decode(answer, Base64.DEFAULT)
        } catch (_: IllegalArgumentException) {
            throw IOException("damaged data")
        }
    }

    companion object {
        private const val PATIENCE_MS = 10_000L
        private const val LOOK_MS = 20L
        private const val KEY = 200

        /** For every new page: keeps what it makes for a minute, because many (GeoGebra too) withdraw the address right after the click. */
        fun prepare(view: WebView) = view.evaluateJavascript(SCRIPT, null)

        /** The file behind [address] in one of the [views]: a page can save in a window that it has opened. */
        suspend fun find(views: List<WebView>, address: String): PageFiles? = views.asReversed().firstNotNullOfOrNull { view ->
            view.ask("find(${JSONObject.quote(address)})")?.takeIf { it.has("size") }
                ?.let { PageFiles(view, it.optString("name"), it.optString("type"), it.getLong("size")) }
        }

        /** The name a page gives to a file whose content is its address ("data:"). */
        suspend fun nameOf(views: List<WebView>, address: String): String? = views.asReversed().firstNotNullOfOrNull { view ->
            view.ask("name(${JSONObject.quote(address.take(KEY))})")?.optString("name")?.ifEmpty { null }
        }

        /** The page works on the answer by itself; it is fetched when it is there. */
        private suspend fun WebView.ask(question: String): JSONObject? = withTimeoutOrNull(PATIENCE_MS) {
            if (evaluate("window.__guppyFiles ? (__guppyFiles.$question, 'asked') : ''") != "asked") return@withTimeoutOrNull null
            var answer = evaluate("__guppyFiles.answer()")
            while (answer.isNullOrEmpty()) {
                delay(LOOK_MS)
                answer = evaluate("window.__guppyFiles ? __guppyFiles.answer() : '{}'")
            }
            runCatching { JSONObject(answer) }.getOrNull()
        }

        private suspend fun WebView.evaluate(script: String): String? = suspendCancellableCoroutine { waiting ->
            evaluateJavascript(script) { answer ->
                if (waiting.isActive) waiting.resume(runCatching { JSONTokener(answer).nextValue() as? String }.getOrNull())
            }
        }

        internal const val SCRIPT = """(function () {
  if (window.__guppyFiles) return;
  var made = new Map(), names = new Map(), held = null, answer = '';
  var create = URL.createObjectURL, revoke = URL.revokeObjectURL;
  var key = function (address) { return String(address).slice(0, 200); };
  URL.createObjectURL = function (it) {
    var address = create.apply(URL, arguments);
    if (it instanceof Blob) made.set(address, it);
    return address;
  };
  URL.revokeObjectURL = function (address) {
    // The web view reports a file only if its address still leads somewhere a moment after the click.
    var saving = names.has(key(address));
    if (!saving) revoke.call(URL, address);
    setTimeout(function () {
      made.delete(address);
      names.delete(key(address));
      if (saving) revoke.call(URL, address);
    }, 60000);
  };
  var remember = function (link) { if (link.download && /^(blob|data):/.test(link.href)) names.set(key(link.href), link.download); };
  addEventListener('click', function (event) {
    var link = event.composedPath().find(function (it) { return it instanceof HTMLAnchorElement; });
    if (link) remember(link);
  }, true);
  // A link that is not part of the page tells nobody of its click.
  var click = HTMLElement.prototype.click, dispatch = EventTarget.prototype.dispatchEvent;
  HTMLAnchorElement.prototype.click = function () { remember(this); return click.apply(this, arguments); };
  HTMLAnchorElement.prototype.dispatchEvent = function (event) {
    if (event && event.type === 'click') remember(this);
    return dispatch.apply(this, arguments);
  };
  // The web view names a dialog for saving that it does not have. Without it a page (GeoGebra) saves in the ordinary way.
  delete window.showSaveFilePicker;
  var tell = function (it) { answer = JSON.stringify(it); };
  Object.defineProperty(window, '__guppyFiles', { value: {
    answer: function () { var it = answer; answer = ''; return it; },
    name: function (address) { tell({ name: names.get(address) || '' }); },
    find: function (address) {
      answer = '';
      var take = function (blob) {
        held = blob;
        tell({ name: names.get(key(address)) || '', type: blob.type, size: blob.size });
      };
      if (made.has(address)) return take(made.get(address));
      // Made before this script came, or by a part of the page that works in the background.
      fetch(address).then(function (it) { return it.blob(); }).then(take).catch(function () { tell({}); });
    },
    read: function (at) {
      answer = '';
      var reader = new FileReader();
      reader.onload = function () { tell({ data: reader.result.split(',')[1] || '' }); };
      reader.onerror = function () { tell({}); };
      reader.readAsDataURL(held.slice(at, at + 524288));
    },
  } });
})();"""
    }
}
