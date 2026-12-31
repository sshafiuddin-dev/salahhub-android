package app.iqamahub

import android.Manifest
import android.annotation.SuppressLint
import android.view.PixelCopy
import android.graphics.Rect
import android.graphics.Bitmap
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.window.OnBackInvokedDispatcher
import android.webkit.GeolocationPermissions
import android.webkit.RenderProcessGoneDetail
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import app.iqamahub.alarms.Alarms
import app.iqamahub.alarms.Silence
import app.iqamahub.car.CarService
import app.iqamahub.carry.BtConnect

/**
 * Phase 1 shell: the IqamaHub web app in a WebView, locked to https://iqamahub.app.
 * Same activity serves phone, tablet and Android TV (the manifest has both launcher entries).
 */
class MainActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var offline: LinearLayout
    private var customView: View? = null
    private var tts: android.speech.tts.TextToSpeech? = null // Home's Read aloud (speak); started the first time it is used
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var pendingGeoOrigin: String? = null
    private var filePick: ValueCallback<Array<Uri>>? = null // the page's file input waiting for the picker
    private var pendingSave: String? = null // a backup waiting for Android's Save screen
    private var pendingGeoCallback: GeolocationPermissions.Callback? = null
    private var mainFrameFailed = false
    private var insetTop = 0
    private var insetBottom = 0
    private var insetLeft = 0 // the camera cut-out beside a full screen page; 0 otherwise, where the root pads for it
    private var insetRight = 0

    // The heights of the status and navigation bars, in CSS pixels, for the page's padding (--sat, --sab; styles.css)
    private fun sendInsets() {
        val d = resources.displayMetrics.density
        if (::web.isInitialized) web.evaluateJavascript("document.documentElement.style.setProperty('--sat','${insetTop / d}px');document.documentElement.style.setProperty('--sab','${insetBottom / d}px');document.documentElement.style.setProperty('--sal','${insetLeft / d}px');document.documentElement.style.setProperty('--sar','${insetRight / d}px')", null)
    }
    private var topColor = 0
    private var bottomColor = 0
    private val handler = Handler(Looper.getMainLooper())

    // The page draws under the transparent status and navigation bars. Their icons are light or dark to suit what the page shows
    // there: one pixel just inside the page's top edge and one just inside its bottom edge, near the left side (away from text and
    // icons), copied from the screen every 2 seconds. Before Android can copy, or if a copy fails, the page's <meta theme-color> is used.
    private val pollColors = object : Runnable {
        override fun run() {
            if (customView == null && web.visibility == View.VISIBLE && web.width > 8 && web.height > 8) sampleBars()
            handler.postDelayed(this, 2000)
        }
    }

    private fun sampleBars() {
        val at = IntArray(2).also { web.getLocationInWindow(it) }
        val x = at[0] + 4
        val pick = { y: Int, done: (Int) -> Unit ->
            val bmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            try {
                PixelCopy.request(window, Rect(x, y, x + 1, y + 1), bmp, { r -> if (r == PixelCopy.SUCCESS) done(bmp.getPixel(0, 0) or 0xFF000000.toInt()) else themeBars() }, handler)
            } catch (e: Exception) { themeBars() }
        }
        pick(at[1] + 1) { top -> pick(at[1] + web.height - 2) { bottom -> paintBars(top, bottom) } }
    }

    private fun themeBars() {
        web.evaluateJavascript("(function(){var m=document.querySelector('meta[name=\"theme-color\"]');return m?m.content:''})()") { raw ->
            CssColor.parse(raw.trim('"'))?.let { paintBars(it, it) }
        }
    }

    private fun paintBars(top: Int, bottom: Int) {
        topColor = top; bottomColor = bottom
        val light = CssColor.isLight(top)
        if (Build.VERSION.SDK_INT >= 30) {
            // each bar's icons follow the colour behind that bar: the page's top for the status bar, its bottom for the navigation bar
            val s = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            val n = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance((if (light) s else 0) or (if (CssColor.isLight(bottom)) n else 0), s or n)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (light) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AutoPlay.watch(this) // when a Bluetooth speaker or stereo connects (its own Play is asked about, not obeyed)

        root = FrameLayout(this).apply { setBackgroundColor(getColor(R.color.paper)) }
        // Edge-to-edge is forced on Android 15+: keep the page out from under the bars and the camera cut-out.
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val full = customView != null // full screen uses the whole width; the page keeps clear of the cut-out itself
                v.setPadding(if (full) 0 else bars.left, 0, if (full) 0 else bars.right, 0)
                insetLeft = if (full) bars.left else 0; insetRight = if (full) bars.right else 0
                insetTop = bars.top; insetBottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, 0, insets.systemWindowInsetRight, 0)
                @Suppress("DEPRECATION")
                insetTop = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                insetBottom = insets.systemWindowInsetBottom
            }
            sendInsets()
            if (topColor != 0) paintBars(topColor, bottomColor)
            // The page runs under the top and bottom bars and pads itself by --sat and --sab (sendInsets). The insets are consumed so
            // the WebView does not also report them as env(safe-area-inset-*): that would pad the header and the bottom bar twice.
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsets.CONSUMED
            } else {
                @Suppress("DEPRECATION")
                insets.consumeSystemWindowInsets()
            }
        }

        web = WebView(this).apply {
            setBackgroundColor(getColor(R.color.paper))
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
                setSupportMultipleWindows(false)
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                setGeolocationEnabled(true)
            }
            webViewClient = Client()
            webChromeClient = Chrome()
            addJavascriptInterface(Bridge(), "IqamaApp") // the page hands its alerts over: see Bridge
            isFocusable = true
            isFocusableInTouchMode = true
        }
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        offline = buildOfflineView().also { it.visibility = View.GONE }
        root.addView(offline, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        setContentView(root)

        Alarms.schedule(this) // set again after an update, in case the system dropped it
        Page.web = web

        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { handleBack() }
        }

        // restoreState gives null when the saved page can't be brought back (the app was killed in the background): load the home page, or the screen stays blank
        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) web.loadUrl(UrlPolicy.HOME + (tabIn(intent)?.let { "#$it" } ?: ""))
    }

    /** A widget opens the app on one of its tabs (Quran, Adhkar). Only these names, never a link from outside. */
    private fun tabIn(i: Intent?): String? = i?.getStringExtra(TAB)?.takeIf { it in TABS }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tab = tabIn(intent) ?: return
        if (UrlPolicy.isAppOrigin(web.url)) web.evaluateJavascript("location.hash='$tab'", null)
    }

    private fun buildOfflineView(): LinearLayout {
        val pad = (24 * resources.displayMetrics.density).toInt()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(getColor(R.color.paper))
            addView(TextView(context).apply {
                text = getString(R.string.offline_title)
                textSize = 24f
                setTextColor(getColor(R.color.ink))
                gravity = Gravity.CENTER
            })
            addView(TextView(context).apply {
                text = getString(R.string.offline_body)
                textSize = 16f
                setTextColor(getColor(R.color.ink))
                gravity = Gravity.CENTER
                setPadding(0, pad / 2, 0, pad)
            })
            // A real Button, so a TV remote can focus it and press OK.
            addView(Button(context).apply {
                text = getString(R.string.retry)
                isFocusable = true
                tag = "retry"
                setOnClickListener { retry() }
                post { requestFocus() }
            })
        }
    }

    private fun retry() {
        mainFrameFailed = false
        offline.visibility = View.GONE
        web.visibility = View.VISIBLE
        if (web.url.isNullOrEmpty() || web.url == "about:blank") web.loadUrl(UrlPolicy.HOME) else web.reload()
    }

    private fun isOnline(): Boolean {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.activeNetwork != null
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            return when (UrlPolicy.decide(request.url.toString())) {
                UrlPolicy.Decision.INTERNAL -> false
                UrlPolicy.Decision.EXTERNAL -> { openExternally(request.url); true }
                UrlPolicy.Decision.BLOCKED -> true
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                mainFrameFailed = true
                // The web app's service worker serves its own offline copy once it has run once, so this screen
                // only appears when there is nothing cached yet (first launch with no connection).
                web.visibility = View.GONE
                offline.visibility = View.VISIBLE
                offline.findViewWithTag<View>("retry")?.requestFocus()
            }
        }

        // A new load starts clean: one failed load must not keep the offline screen over every later good one
        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) { mainFrameFailed = false }

        // Android reclaimed the web view's renderer (memory): without this the view stays blank or the app closes. Start the screen again.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            startActivity(Intent(this@MainActivity, MainActivity::class.java))
            finish()
            return true
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (!mainFrameFailed) { offline.visibility = View.GONE; web.visibility = View.VISIBLE }
            sendInsets() // a new page starts without them
        }
    }

    private fun openExternally(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: Exception) { /* no app can open it: ignore */ }
    }

    private inner class Chrome : WebChromeClient() {
        // A file input on the page (Restore a backup): Android's own picker; WebView has none by itself
        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            filePick?.onReceiveValue(null) // a picker left open: that input gets nothing
            filePick = callback
            return try {
                startActivityForResult(params.createIntent(), REQ_PICK)
                true
            } catch (e: Exception) {
                filePick = null
                false
            }
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback) {
            if (!UrlPolicy.isAppOrigin(origin)) { callback.invoke(origin, false, false); return }
            val granted = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (granted) { callback.invoke(origin, true, false); return }
            pendingGeoOrigin = origin
            pendingGeoCallback = callback
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION), REQ_LOCATION)
        }

        // Element fullscreen (the web app's "Full screen" button) arrives here.
        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customView != null) { callback.onCustomViewHidden(); return }
            customView = view
            customViewCallback = callback
            root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            web.visibility = View.GONE
            hideSystemBars(true)
            root.requestApplyInsets()
        }

        override fun onHideCustomView() {
            val v = customView ?: return
            root.removeView(v)
            customView = null
            customViewCallback?.onCustomViewHidden()
            customViewCallback = null
            web.visibility = View.VISIBLE
            hideSystemBars(false)
            root.requestApplyInsets()
        }
    }

    private fun hideSystemBars(hide: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                if (hide) it.hide(WindowInsets.Type.systemBars()) else it.show(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (hide)
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            else View.SYSTEM_UI_FLAG_VISIBLE
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_PICK -> { filePick?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data)); filePick = null }
            REQ_SAVE -> {
                val text = pendingSave
                pendingSave = null
                val uri = data?.data
                if (resultCode != RESULT_OK || uri == null || text == null) return // Save was cancelled
                val ok = try { contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null } catch (e: Exception) { false }
                Toast.makeText(this, if (ok) R.string.backup_saved else R.string.backup_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // the page reads Get ready again when it becomes visible; a permission dialog alone does not tell it
        if (requestCode == REQ_NEARBY || requestCode == REQ_NOTIFY || requestCode == REQ_LOCATION) web.evaluateJavascript("document.dispatchEvent(new Event('visibilitychange'))", null)
        if (requestCode != REQ_LOCATION) return
        val ok = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
        pendingGeoCallback?.invoke(pendingGeoOrigin, ok, false)
        pendingGeoCallback = null
        pendingGeoOrigin = null
    }

    /**
     * What the page calls as window.IqamaApp. Every page in this WebView sees it, so each call checks, on the UI thread,
     * that the page showing is iqamahub.app before anything is kept.
     */
    inner class Bridge { // public: WebView calls these methods by reflection from outside the app, which a private class blocks
        @JavascriptInterface
        fun setAlarms(json: String) {
            if (json.length > 500_000) return // 7 days of alerts are a few kilobytes
            runOnUiThread {
                if (!UrlPolicy.isAppOrigin(web.url)) return@runOnUiThread
                Alarms.save(this@MainActivity, json)
                askNotifications()
                if (app.iqamahub.alarms.AlarmPlan.carRide(json)) app.iqamahub.car.RideDua.keep(this@MainActivity) // kept before the first drive
            }
        }

        /** "Try the alarm now": rings the wake-up alarm at once. [json] is one wake event, with its "look". */
        @JavascriptInterface
        fun tryWake(json: String) {
            if (json.length > 10_000) return
            runOnUiThread {
                if (!UrlPolicy.isAppOrigin(web.url)) return@runOnUiThread
                askNotifications(forQuran = true)
                app.iqamahub.alarms.WakeService.ring(this@MainActivity, json)
                // the app is on screen, where Android shows only a banner for a full-screen alarm: open the screen itself
                handler.postDelayed({ if (app.iqamahub.alarms.WakeService.ringing != null) startActivity(Intent(this@MainActivity, app.iqamahub.alarms.WakeActivity::class.java)) }, 300)
            }
        }

        /** Save a backup (Settings, About): Android's own Save screen, as a WebView cannot download a file the page made. */
        @JavascriptInterface
        fun saveFile(name: String, text: String) {
            if (text.length > 5_000_000) return
            runOnUiThread {
                if (!UrlPolicy.isAppOrigin(web.url)) return@runOnUiThread
                pendingSave = text
                startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                    .putExtra(Intent.EXTRA_TITLE, name.filter { it.isLetterOrDigit() || it in "-_. " }.take(80)), REQ_SAVE)
            }
        }

        /** The page's Quran favourites, playlists and riwayah (quran.js toApp), for the Quran in the car (CarService). */
        @JavascriptInterface
        fun quranStore(json: String) {
            if (json.length > 2_000_000) return
            runOnUiThread { if (UrlPolicy.isAppOrigin(web.url)) CarService.saveLibrary(this@MainActivity, json) }
        }

        /** The page's Quran controls for the app's own player (CarService.fromPhone): {cmd, ...}. */
        @JavascriptInterface
        fun player(json: String) {
            if (json.length > 500_000) return
            runOnUiThread {
                if (!UrlPolicy.isAppOrigin(web.url)) return@runOnUiThread
                if (json.contains("\"load\"")) askNotifications(forQuran = true)
                CarService.fromPhone(this@MainActivity, json)
            }
        }

        /** The player's last report (as window.iqamaPlayer gets), for a page that has just opened; "" if it has not played. */
        @JavascriptInterface
        fun playerState(): String = CarService.lastReport

        /** A download asked for in the phone's Quran player, also kept for the car (CarFiles): [{id, url, title, sub, played?}]. Only mp3quran.net files. */
        @JavascriptInterface
        fun carDownload(json: String) {
            if (json.length > 200_000) return
            runOnUiThread {
                if (!UrlPolicy.isAppOrigin(web.url)) return@runOnUiThread
                val a = try { org.json.JSONArray(json) } catch (e: Exception) { return@runOnUiThread }
                val (ahead, asked) = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { app.iqamahub.car.CarQuran.TRACK.matches(it.optString("id")) }
                    .partition { it.optBoolean("played") } // the player fetching ahead, not a download that was asked for
                for ((list, quiet) in listOf(ahead to true, asked to false)) app.iqamahub.car.CarFiles.download(this@MainActivity,
                    list.map { app.iqamahub.car.Track(it.optString("id"), it.optString("url"), it.optString("title").take(120), it.optString("sub").take(120)) }, quiet)
            }
        }

        /** What is kept for the car, for Quran › Downloads: {count, bytes}. */
        @JavascriptInterface
        fun carFiles(): String = app.iqamahub.car.CarFiles.usage(this@MainActivity).let { (n, b) -> org.json.JSONObject().put("count", n).put("bytes", b).toString() }

        /** Each surah kept or downloading, for the Quran tab, whose downloads these are (CarFiles.list). */
        @JavascriptInterface
        fun carList(): String = app.iqamahub.car.CarFiles.list(this@MainActivity).toString()

        /** Removes these surahs (a JSON list of track ids) from the phone. */
        @JavascriptInterface
        fun carRemove(json: String) {
            if (json.length > 200_000) return
            runOnUiThread {
                if (!UrlPolicy.isAppOrigin(web.url)) return@runOnUiThread
                val a = try { org.json.JSONArray(json) } catch (e: Exception) { return@runOnUiThread }
                app.iqamahub.car.CarFiles.remove(this@MainActivity, (0 until a.length()).map { a.optString(it) }.filter { app.iqamahub.car.CarQuran.TRACK.matches(it) })
            }
        }

        /** Quran › Downloads › Remove all (for the car). */
        @JavascriptInterface
        fun carClear() { runOnUiThread { if (UrlPolicy.isAppOrigin(web.url)) app.iqamahub.car.CarFiles.clear(this@MainActivity) } }

        /** The app's version, whether this is the test build (app.js appUpdate), and what it can do: carOff = "Nothing in the car". */
        @JavascriptInterface
        fun appInfo(): String = org.json.JSONObject().put("version", packageManager.getPackageInfo(packageName, 0).versionName ?: "")
            .put("test", packageName.endsWith(".debug")).put("carOff", true).put("wake", true).put("player", true).put("files", true).toString()

        /** Settings: the look that Next prayer, Quran player and Adhkar counter share (they have no setup screen of their own). */
        @JavascriptInterface
        fun openWidgetLook() {
            runOnUiThread {
                if (!UrlPolicy.isAppOrigin(web.url)) return@runOnUiThread
                startActivity(Intent(this@MainActivity, app.iqamahub.widget.WidgetSetup::class.java).putExtra(app.iqamahub.widget.WidgetSetup.SHARED, true))
            }
        }

        /** The Adhkar tab's counts, {"day","c"}, sent whenever they change: the Adhkar widget shows them (and replaces its own). */
        @JavascriptInterface
        fun setCounts(json: String) {
            if (json.length > 100_000) return
            runOnUiThread {
                if (!UrlPolicy.isAppOrigin(web.url)) return@runOnUiThread
                app.iqamahub.widget.Counts.set(this@MainActivity, json)
                app.iqamahub.widget.Widgets.adhkar(this@MainActivity)
            }
        }

        /** The taps made on the Adhkar widget since last asked, {"day","c"}, for the page to merge (counter.js mergeCounts); "" if none. */
        @JavascriptInterface
        fun takeCounts(): String = app.iqamahub.widget.Counts.take(this@MainActivity)

        /** Where the car last stopped (track ids, place, position and time), for the Quran tab's Carry on card; "" if never. */
        @JavascriptInterface
        fun carLast(): String = CarService.ownLast(this@MainActivity)?.toString() ?: ""

        /** Favourites changed with the car's heart since last asked (quran.js fromCar): track ids only, so no check of the page is needed. */
        @JavascriptInterface
        fun carFavs(): String = CarService.takeFavChanges(this@MainActivity)

        /** Whether the phone may be put on Silent or Do Not Disturb for salah (Settings, Adhan and alerts). A yes or no only. */
        @JavascriptInterface
        fun silenceAccess(): Boolean = Silence.allowed(this@MainActivity)

        /** Opens Android's Do Not Disturb access list, where the user allows IqamaHub. */
        @JavascriptInterface
        fun askSilenceAccess() {
            runOnUiThread {
                if (!UrlPolicy.isAppOrigin(web.url)) return@runOnUiThread
                try { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } catch (e: Exception) {}
            }
        }

        /**
         * Settings › App permissions: what the phone allows that alerts and the car need. Yes or no each, and whether Android Auto
         * is installed; nothing else about the phone.
         */
        @JavascriptInterface
        fun ready(): String = org.json.JSONObject()
            .put("location", checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED)
            .put("notify", (getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager).areNotificationsEnabled())
            .put("exact", Build.VERSION.SDK_INT < 31 || (getSystemService(ALARM_SERVICE) as android.app.AlarmManager).canScheduleExactAlarms())
            .put("battery", (getSystemService(POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(packageName))
            .put("silence", Silence.allowed(this@MainActivity))
            .put("popup", android.provider.Settings.canDrawOverlays(this@MainActivity))
            .put("nearby", BtConnect.allowed(this@MainActivity))
            .put("sdk", Build.VERSION.SDK_INT)
            .put("fullscreen", Build.VERSION.SDK_INT < 34 || (getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager).canUseFullScreenIntent())
            .put("auto", try { packageManager.getPackageInfo(AUTO, 0); true } catch (e: Exception) { false }).toString()

        /** Allow and Manage there: Android's permission dialog, or the one screen where it is changed (the page checks again after). */
        @SuppressLint("BatteryLife")
        @JavascriptInterface
        fun fixReady(what: String) {
            runOnUiThread {
                if (!UrlPolicy.isAppOrigin(web.url)) return@runOnUiThread
                val pkg = Uri.parse("package:$packageName")
                // not yet allowed and Android will still ask: its own dialog, else the screen where it is changed
                val (wanted, code) = when (what) {
                    "location" -> arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION) to REQ_LOCATION
                    "notify" -> (if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray<String>()) to REQ_NOTIFY
                    "nearby" -> (if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyArray<String>()) to REQ_NEARBY
                    else -> emptyArray<String>() to 0
                }
                if (wanted.isNotEmpty() && wanted.none { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) {
                    val prefs = getSharedPreferences("app", MODE_PRIVATE)
                    if (!prefs.getBoolean("asked_$what", false) || shouldShowRequestPermissionRationale(wanted[0])) {
                        prefs.edit().putBoolean("asked_$what", true).apply()
                        requestPermissions(wanted, code)
                        return@runOnUiThread
                    }
                }
                val go = when (what) {
                    "popup" -> Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
                    "location", "nearby" -> Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
                    "notify" -> Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                    "exact" -> if (Build.VERSION.SDK_INT >= 31) Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg) else null
                    // sideloaded alarm app: asking directly is allowed. Already allowed, that asks nothing: App info has the switch
                    "battery" -> Intent(if ((getSystemService(POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(packageName))
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS else android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
                    "silence" -> Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    "fullscreen" -> if (Build.VERSION.SDK_INT >= 34) Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg) else null
                    "auto" -> packageManager.getLaunchIntentForPackage(AUTO)
                    else -> null
                } ?: return@runOnUiThread
                try { startActivity(go) } catch (e: Exception) {
                    // a phone without that screen: the app's own settings page instead
                    try { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) } catch (e2: Exception) {}
                }
            }
        }

        /** Home's Read aloud: says [text] (the next prayer) with the phone's voice; the WebView has no voice of its own. */
        @JavascriptInterface
        fun speak(text: String) {
            if (text.length > 500) return
            runOnUiThread {
                if (!UrlPolicy.isAppOrigin(web.url)) return@runOnUiThread
                val say = { t: android.speech.tts.TextToSpeech -> t.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "next") }
                tts?.let { say(it); return@runOnUiThread }
                tts = android.speech.tts.TextToSpeech(this@MainActivity) { status -> if (status == android.speech.tts.TextToSpeech.SUCCESS) tts?.let(say) }
            }
        }

    }

    // Android 13+: alerts and the Carry on question need the notification permission, asked once, the first time either is wanted
    private fun askNotifications(forQuran: Boolean = false) {
        if (Build.VERSION.SDK_INT < 33 || !(forQuran || Alarms.any(this))) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val p = getSharedPreferences("app", MODE_PRIVATE)
        if (p.getBoolean("askedNotify", false)) return
        p.edit().putBoolean("askedNotify", true).apply()
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFY)
    }

    // Android 13+ delivers Back (gesture or button) to this callback only; older versions still call onBackPressed.
    // Both do the same: close fullscreen, then go back in the web app's history, then leave the app.
    private fun handleBack() {
        when {
            customView != null -> web.webChromeClient?.onHideCustomView()
            web.visibility == View.VISIBLE && web.canGoBack() -> web.goBack()
            else -> finish()
        }
    }

    @SuppressLint("GestureBackNavigation") // the callback registered in onCreate covers Android 13+
    @Deprecated("Used below Android 13 only")
    override fun onBackPressed() = handleBack()

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onResume() { super.onResume(); AutoPlay.screenOpen = true; web.onResume(); handler.post(pollColors) }
    override fun onPause() { AutoPlay.screenOpen = false; handler.removeCallbacks(pollColors); web.onPause(); super.onPause() }

    override fun onDestroy() {
        if (Page.web === web) Page.web = null
        root.removeAllViews()
        web.destroy()
        tts?.shutdown()
        super.onDestroy()
    }

    companion object { const val TAB = "tab"; private val TABS = setOf("quran", "adhkar"); private const val AUTO = "com.google.android.projection.gearhead"; const val REQ_LOCATION = 1; const val REQ_NOTIFY = 2; const val REQ_PICK = 3; const val REQ_SAVE = 4; const val REQ_NEARBY = 5 }
}
