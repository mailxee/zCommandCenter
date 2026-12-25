// The few browser calls the web app makes (§2.94).
@file:OptIn(ExperimentalWasmJsInterop::class)

package web

import kotlinx.browser.window
import kotlinx.coroutines.await
import org.w3c.fetch.Response

/** [path] from the Pi, as text; null when it isn't there (no copy yet) or the Pi can't be reached. */
suspend fun fetchText(path: String): String? = runCatching {
    val r = window.fetch(path).await<Response>()
    if (!r.ok) null else r.text().await<JsString>().toString()
}.getOrNull()

@JsFun("(ms) => new Date(ms).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })")
external fun dateTimeText(ms: Double): String

@JsFun("() => new Date().toLocaleDateString('en-GB', { day: 'numeric', month: 'long', year: 'numeric' })")
external fun todayText(): String

@JsFun("(k) => { try { return localStorage.getItem(k); } catch (e) { return null; } }")
external fun storageGet(key: String): String?

@JsFun("(k, v) => { try { if (v == null) localStorage.removeItem(k); else localStorage.setItem(k, v); } catch (e) {} }")
external fun storageSet(key: String, value: String?)

@JsFun("() => { if (document.fullscreenElement) document.exitFullscreen(); else document.documentElement.requestFullscreen(); }")
external fun toggleFullScreen()

@JsFun("""() => {
    let d = document.getElementById('print');
    if (d) d.remove();
    d = document.createElement('div');
    d.id = 'print';
    document.body.appendChild(d);
}""")
external fun printStart()

@JsFun("(png) => { const i = document.createElement('img'); i.src = 'data:image/png;base64,' + png; document.getElementById('print').appendChild(i); }")
external fun printAddPage(png: String)

/** Prints the pages added, each on its own sheet of [w] × [h] points, through the browser's print dialog. */
@JsFun("""(w, h) => {
    let s = document.getElementById('print-style');
    if (!s) { s = document.createElement('style'); s.id = 'print-style'; document.head.appendChild(s); }
    s.textContent = '@page { size: ' + w + 'pt ' + h + 'pt; margin: 0; } ' +
        '@media screen { #print { display: none; } } ' +
        '@media print { html, body { height: auto !important; overflow: visible !important; } ' +
        'body > *:not(#print) { display: none !important; } ' +
        '#print img { display: block; width: ' + w + 'pt; height: ' + h + 'pt; break-after: page; } ' +
        '#print img:last-child { break-after: auto; } }';
    const imgs = Array.from(document.querySelectorAll('#print img'));
    Promise.all(imgs.map(i => i.decode().catch(() => {}))).then(() => {
        window.addEventListener('afterprint', () => { const d = document.getElementById('print'); if (d) d.remove(); }, { once: true });
        window.print();
    });
}""")
external fun printPages(w: Double, h: Double)

/** Where the copy comes from: "site" on zwaheed.com (a meta tag in its page), else the Pi. */
@JsFun("() => { const m = document.querySelector('meta[name=me-source]'); return m ? m.content : 'pi'; }")
external fun pageSource(): String

/** Who the website's copy is for, from its page: "me" or "public" (§2.101). */
@JsFun("() => { const m = document.querySelector('meta[name=me-level]'); return m ? m.content : ''; }")
external fun pageLevel(): String

/** [url]'s bytes as base64, or null when it isn't there; read in chunks so a big picture fits. */
@JsFun("""(url) => fetch(url).then(r => r.ok ? r.arrayBuffer() : null).then(b => {
    if (!b) return null;
    const a = new Uint8Array(b); let s = '';
    for (let i = 0; i < a.length; i += 8192) s += String.fromCharCode.apply(null, a.subarray(i, i + 8192));
    return btoa(s);
}).catch(() => null)""")
external fun fetchBase64(url: String): kotlin.js.Promise<JsString?>

/** [fetchBase64] as bytes. */
@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
suspend fun fetchBytes(url: String): ByteArray? = runCatching {
    fetchBase64(url).await<JsString?>()?.toString()?.let { kotlin.io.encoding.Base64.decode(it) }
}.getOrNull()

@JsFun("(s) => encodeURIComponent(s)")
external fun encodeName(s: String): String
