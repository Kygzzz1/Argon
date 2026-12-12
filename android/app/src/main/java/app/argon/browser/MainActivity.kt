package app.argon.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap

class MainActivity : Activity() {
    private val navy = Color.rgb(10, 20, 64)
    private val field = Color.rgb(29, 39, 66)
    private val accent = Color.rgb(76, 195, 255)
    private val home = "https://duckduckgo.com"

    private val engines = linkedMapOf(
        "DuckDuckGo" to "https://duckduckgo.com/?q=", "Brave" to "https://search.brave.com/search?q=",
        "Google" to "https://www.google.com/search?q=", "Bing" to "https://www.bing.com/search?q=",
        "Startpage" to "https://www.startpage.com/do/search?q=", "Ecosia" to "https://www.ecosia.org/search?q="
    )
    private val bangs = mapOf(
        "g" to "https://www.google.com/search?q=", "yt" to "https://www.youtube.com/results?search_query=",
        "tt" to "https://www.tiktok.com/search?q=", "w" to "https://de.wikipedia.org/w/index.php?search=",
        "gh" to "https://github.com/search?q=", "a" to "https://www.amazon.de/s?k="
    )

    private val blocked: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val tabs = mutableListOf<WebView>()
    private var current: WebView? = null
    private var adblock = true
    private lateinit var holder: FrameLayout
    private lateinit var address: EditText
    private lateinit var progress: ProgressBar
    private lateinit var tabButton: TextView
    private val prefs by lazy { getSharedPreferences("argon", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = navy
        window.navigationBarColor = navy
        adblock = prefs.getBoolean("adblock", true)
        Thread { loadBlocklist() }.start()

        address = EditText(this).apply {
            setSingleLine()
            hint = "Suchen oder Adresse eingeben"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(40, 20, 40, 20)
            background = GradientDrawable().apply { setColor(field); cornerRadius = 80f }
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { v, _, _ -> go(v.text.toString()); true }
        }
        val top = LinearLayout(this).apply {
            setPadding(24, 24, 24, 12)
            addView(address, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            progressTintList = ColorStateList.valueOf(accent)
        }
        holder = FrameLayout(this)
        val bottom = LinearLayout(this).apply {
            setPadding(0, 8, 0, 8)
            setBackgroundColor(Color.rgb(5, 11, 29))
        }
        fun button(label: String, action: () -> Unit): TextView {
            val view = TextView(this)
            view.text = label
            view.textSize = 22f
            view.gravity = Gravity.CENTER
            view.setTextColor(Color.WHITE)
            view.setPadding(0, 18, 0, 18)
            view.setOnClickListener { action() }
            bottom.addView(view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            return view
        }
        button("‹") { current?.goBack() }
        button("›") { current?.goForward() }
        button("⟳") { current?.reload() }
        button("☆") { addBookmark() }
        tabButton = button("1") { showTabs() }
        button("⋮") { showMenu() }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(navy)
        root.addView(top)
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 6))
        root.addView(holder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(bottom)
        setContentView(root)
        newTab(intent?.data?.toString())
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newTab(url: String?) {
        val web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (!adblock || request.isForMainFrame) return null
                var host = request.url.host ?: return null
                while (host.contains('.')) {
                    if (blocked.contains(host)) return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    host = host.substringAfter('.')
                }
                return null
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (view === current) address.setText(url)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (view !== current) return
                progress.progress = newProgress
                progress.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
            }
        }
        web.setDownloadListener { link, _, _, _, _ -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
        tabs.add(web)
        holder.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        show(web)
        web.loadUrl(url ?: home)
    }

    private fun show(web: WebView) {
        current = web
        for (tab in tabs) tab.visibility = if (tab === web) View.VISIBLE else View.GONE
        address.setText(web.url ?: "")
        tabButton.text = tabs.size.toString()
    }

    private fun closeTab(web: WebView) {
        tabs.remove(web)
        holder.removeView(web)
        web.destroy()
        if (tabs.isEmpty()) newTab(null) else show(tabs.last())
    }

    private fun toUrl(input: String): String {
        val text = input.trim()
        if (text.contains("://")) return text
        val words = text.split(' ').filter { it.isNotEmpty() }
        val bang = words.firstOrNull { it.length > 1 && it[0] == '!' && bangs.containsKey(it.substring(1)) }
        if (bang != null) return bangs.getValue(bang.substring(1)) + Uri.encode(words.filter { it != bang }.joinToString(" "))
        if (!text.contains(' ') && text.contains('.')) return "https://$text"
        val engine = engines[prefs.getString("engine", "DuckDuckGo")] ?: engines.getValue("DuckDuckGo")
        return engine + Uri.encode(text)
    }

    private fun go(text: String) {
        if (text.isBlank()) return
        current?.loadUrl(toUrl(text))
        address.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(address.windowToken, 0)
    }

    private fun showTabs() {
        val names = tabs.map { (it.title ?: "").ifBlank { "Neuer Tab" } }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Tabs")
            .setItems(names) { _, i -> show(tabs[i]) }
            .setPositiveButton("Neuer Tab") { _, _ -> newTab(null) }
            .setNegativeButton("Tab schließen") { _, _ -> current?.let { closeTab(it) } }
            .show()
    }

    private fun showMenu() {
        val items = arrayOf(
            "Neuer Tab", "Lesezeichen", "Lesezeichen löschen",
            "Suchmaschine: ${prefs.getString("engine", "DuckDuckGo")}",
            if (adblock) "Adblocker ausschalten" else "Adblocker einschalten", "Desktop-Seite"
        )
        AlertDialog.Builder(this).setItems(items) { _, i ->
            when (i) {
                0 -> newTab(null)
                1 -> showBookmarks(false)
                2 -> showBookmarks(true)
                3 -> chooseEngine()
                4 -> { adblock = !adblock; prefs.edit().putBoolean("adblock", adblock).apply(); current?.reload() }
                5 -> desktopMode()
            }
        }.show()
    }

    private fun chooseEngine() {
        val names = engines.keys.toTypedArray()
        AlertDialog.Builder(this).setTitle("Suchmaschine")
            .setItems(names) { _, i -> prefs.edit().putString("engine", names[i]).apply() }
            .show()
    }

    private fun desktopMode() {
        val settings = current?.settings ?: return
        val mobile = settings.userAgentString.contains("Mobile")
        settings.userAgentString = if (mobile) "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36" else null
        settings.useWideViewPort = mobile
        settings.loadWithOverviewMode = mobile
        current?.reload()
    }

    private fun bookmarks(): MutableList<Pair<String, String>> =
        (prefs.getString("bookmarks", "") ?: "").lines().filter { it.contains('\t') }
            .map { it.substringBefore('\t') to it.substringAfter('\t') }.toMutableList()

    private fun saveBookmarks(list: List<Pair<String, String>>) {
        prefs.edit().putString("bookmarks", list.joinToString("\n") { "${it.first}\t${it.second}" }).apply()
    }

    private fun addBookmark() {
        val web = current ?: return
        val url = web.url ?: return
        val list = bookmarks()
        if (list.none { it.second == url }) {
            list.add((web.title ?: url).replace('\t', ' ').replace('\n', ' ') to url)
            saveBookmarks(list)
        }
        Toast.makeText(this, "Lesezeichen gespeichert", Toast.LENGTH_SHORT).show()
    }

    private fun showBookmarks(delete: Boolean) {
        val list = bookmarks()
        if (list.isEmpty()) { Toast.makeText(this, "Keine Lesezeichen", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle(if (delete) "Lesezeichen löschen" else "Lesezeichen")
            .setItems(list.map { it.first }.toTypedArray()) { _, i ->
                if (delete) { list.removeAt(i); saveBookmarks(list) } else current?.loadUrl(list[i].second)
            }.show()
    }

    private fun loadBlocklist() {
        try {
            assets.open("hosts.txt").bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (!line.startsWith("0.0.0.0 ")) continue
                    val domain = line.split(' ', '\t').getOrNull(1)
                    if (!domain.isNullOrEmpty() && domain != "0.0.0.0") blocked.add(domain)
                }
            }
        } catch (_: Exception) {
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.data?.let { newTab(it.toString()) }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val web = current
        if (web != null && web.canGoBack()) web.goBack()
        else if (web != null && tabs.size > 1) closeTab(web)
        else super.onBackPressed()
    }
}
