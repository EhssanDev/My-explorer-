package dev.ehssan.myexplorer

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.text.Editable
import android.text.TextWatcher
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.card.MaterialCardView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

private const val MATCH = MATCH_PARENT
private const val WRAP = WRAP_CONTENT
private const val AUTH = "dev.ehssan.myexplorer.fileprovider"
private const val RENDER_CAP = 400

class MainActivity : Activity() {

    private lateinit var rootView: FrameLayout
    private var tab = 0 // 0 home, 1 browse, 2 settings
    private var showingGate = false

    private var browseDir: File = Fs.root()
    private var browseFilter: Cat? = null
    private var browseFilterTitle: String = ""
    private var searchQuery: String = ""
    private var sortMode = 0 // 0 name, 1 date, 2 size

    // Raw (unfiltered, unsorted) listing for the current browseDir/browseFilter, loaded off the
    // UI thread. Search/sort/selection only re-filter this in memory — they never touch disk —
    // which is what makes switching tabs and filtering feel instant instead of re-scanning every
    // time. null means "not loaded yet"; loadToken guards against a stale background scan
    // overwriting a newer navigation.
    private var rawEntries: List<Entry>? = null
    private var loadToken = 0
    private var browseLoading = false

    private val selection = mutableSetOf<File>()
    private var clipboard: MutableList<File>? = null
    private var clipboardCut = false

    private var refresh: (() -> Unit)? = null

    // ---------- colors ----------
    private val cPrimary by lazy { color(R.color.primary) }
    private val cOnPrimary by lazy { color(R.color.on_primary) }
    private val cSurface by lazy { color(R.color.surface) }
    private val cSurfaceVariant by lazy { color(R.color.surface_variant) }
    private val cOutline by lazy { color(R.color.outline) }
    private val cOnSurface by lazy { color(R.color.on_surface) }
    private val cOnSurfaceVariant by lazy { color(R.color.on_surface_variant) }
    private val cOnSurfaceMuted by lazy { color(R.color.on_surface_muted) }
    private val cDanger by lazy { color(R.color.danger) }
    private val cDangerBg by lazy { color(R.color.danger_bg) }
    private val cChipBg by lazy { color(R.color.chip_bg) }
    private val cChipText by lazy { color(R.color.chip_text) }
    private val cWindowBg by lazy { color(R.color.window_bg) }

    private fun color(res: Int) = androidx.core.content.ContextCompat.getColor(this, res)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        L.load(this)
        rootView = FrameLayout(this)
        rootView.setBackgroundColor(cWindowBg)
        rootView.layoutDirection = L.dir()
        setContentView(rootView)

        requestNotifPermission()
        handleOpenPathExtra(intent)

        if (!Perm.hasAllFiles()) {
            showPermissionGate()
        } else {
            WatchService.start(this)
            if (rawEntries == null && !browseLoading) loadBrowse()
            showMain()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpenPathExtra(intent)
        if (Perm.hasAllFiles()) showMain()
    }

    private fun handleOpenPathExtra(intent: Intent?) {
        val path = intent?.getStringExtra(WatchService.EXTRA_OPEN_PATH) ?: return
        val dir = File(path)
        if (dir.isDirectory) {
            tab = 1
            browseDir = dir
            browseFilter = null
            selection.clear()
            loadBrowse()
        }
    }

    override fun onResume() {
        super.onResume()
        if (showingGate && Perm.hasAllFiles()) {
            WatchService.start(this)
            if (rawEntries == null && !browseLoading) loadBrowse()
            showMain()
        }
    }

    private fun requestNotifPermission() {
        if (!Perm.hasNotif(this)) Perm.requestNotif(this)
    }

    private fun toast(s: String) = Toast.makeText(this, L.t(s), Toast.LENGTH_SHORT).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun lin(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun rounded(c: Int, r: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(c)
        g.cornerRadius = dp(r).toFloat()
        return g
    }

    private fun rippleBg(view: View) {
        val out = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)
        if (out.resourceId != 0) view.foreground = getDrawable(out.resourceId)
        view.isClickable = true
        view.isFocusable = true
    }

    private fun label(text: String, size: Float, c: Int, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = L.t(text)
        t.textSize = size
        t.setTextColor(c)
        if (bold) t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
        return t
    }

    private fun raw(text: String, size: Float, c: Int, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = size
        t.setTextColor(c)
        if (bold) t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
        return t
    }

    private fun icon(res: Int, size: Int = 20, tint: Int = cOnSurfaceVariant): ImageView {
        val iv = ImageView(this)
        iv.setImageResource(res)
        iv.imageTintList = ColorStateList.valueOf(tint)
        iv.layoutParams = lin(dp(size), dp(size))
        return iv
    }

    private fun divider(): View {
        val v = View(this)
        v.setBackgroundColor(cOutline)
        return v
    }

    private fun sectionHeader(text: String): TextView {
        val t = label(text, 12.5f, cOnSurfaceMuted, true)
        t.setPadding(dp(4), dp(18), dp(4), dp(8))
        return t
    }

    private fun badge(text: String, bg: Int, fg: Int): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = 12f
        t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
        t.setTextColor(fg)
        t.background = rounded(bg, 10)
        t.setPadding(dp(10), dp(4), dp(10), dp(4))
        return t
    }

    private fun card(): MaterialCardView {
        val c = MaterialCardView(this)
        c.radius = dp(16).toFloat()
        c.cardElevation = 0f
        c.strokeWidth = dp(1)
        c.strokeColor = cOutline
        c.setCardBackgroundColor(cSurface)
        return c
    }

    private fun primary(text: String, onClick: () -> Unit): TextView {
        val b = label(text, 16f, cOnPrimary, true)
        b.gravity = Gravity.CENTER
        b.background = rounded(cPrimary, 24)
        b.setPadding(dp(16), dp(14), dp(16), dp(14))
        b.setOnClickListener { onClick() }
        return b
    }

    private fun secondary(text: String, onClick: () -> Unit): TextView {
        val b = label(text, 15f, cChipText, true)
        b.gravity = Gravity.CENTER
        b.background = rounded(cChipBg, 24)
        b.setPadding(dp(16), dp(13), dp(16), dp(13))
        b.setOnClickListener { onClick() }
        return b
    }

    private fun iconBtn(res: Int, size: Int = 20, tint: Int = cOnSurfaceVariant, onClick: () -> Unit): View {
        val wrap = FrameLayout(this)
        wrap.addView(icon(res, size, tint), FrameLayout.LayoutParams(dp(size), dp(size)).also { it.gravity = Gravity.CENTER })
        wrap.setPadding(dp(8), dp(8), dp(8), dp(8))
        rippleBg(wrap)
        wrap.setOnClickListener { onClick() }
        return wrap
    }

    private fun iconRow(
        iconRes: Int, title: String, value: String? = null, showChevron: Boolean = false,
        danger: Boolean = false, onClick: (() -> Unit)? = null
    ): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(16), dp(14), dp(16), dp(14))
        row.addView(icon(iconRes, 20, if (danger) cDanger else cOnSurfaceVariant), lin(WRAP, WRAP).also { it.marginEnd = dp(14) })
        val t = label(title, 15f, if (danger) cDanger else cOnSurface)
        row.addView(t, lin(0, WRAP, 1f))
        if (value != null) {
            row.addView(raw(value, 13.5f, cOnSurfaceVariant), lin(WRAP, WRAP).also { it.marginEnd = dp(8) })
        }
        if (showChevron) row.addView(icon(if (L.isAr()) R.drawable.ic_chevron_left else R.drawable.ic_chevron_right, 16, cOnSurfaceMuted))
        if (onClick != null) {
            rippleBg(row)
            row.setOnClickListener { onClick() }
        }
        return row
    }

    private fun groupCard(rows: List<View>): View {
        val c = card()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        for ((i, r) in rows.withIndex()) {
            col.addView(r, lin(MATCH, WRAP))
            if (i < rows.size - 1) col.addView(divider(), lin(MATCH, dp(1)).also { it.marginStart = dp(50) })
        }
        c.addView(col)
        return c
    }

    private fun setRoot(v: View) {
        rootView.removeAllViews()
        rootView.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    // ---------- permission gate ----------

    private fun showPermissionGate() {
        showingGate = true
        val sv = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(24), dp(56), dp(24), dp(24))
        sv.addView(col)

        val heroWrap = FrameLayout(this)
        val heroBg = View(this)
        heroBg.background = rounded(cChipBg, 20)
        heroWrap.addView(heroBg, FrameLayout.LayoutParams(dp(72), dp(72)))
        heroWrap.addView(icon(R.drawable.ic_shield, 36, cChipText), FrameLayout.LayoutParams(dp(36), dp(36)).also { it.gravity = Gravity.CENTER })
        col.addView(heroWrap, lin(WRAP, WRAP))

        col.addView(label(getString(R.string.app_name), 26f, cOnSurface, true).also { it.setPadding(0, dp(18), 0, dp(6)) })
        col.addView(label("يراقب مجلدات جهازك ويفك ضغط أي ملف ZIP جديد تلقائياً، بالإضافة لإدارة ملفات كاملة.", 14.5f, cOnSurfaceVariant).also {
            it.setPadding(0, 0, 0, dp(26))
        })

        col.addView(iconRow(R.drawable.ic_shield, "إذن الوصول لكل الملفات", null, false) {})
        col.addView(label("مطلوب للتصفح والفك التلقائي للضغط", 13f, cOnSurfaceVariant).also { it.setPadding(dp(16), 0, dp(16), dp(20)) })

        col.addView(primary("إذن الوصول لكل الملفات") { Perm.requestAllFiles(this) }, lin(MATCH, WRAP))

        setRoot(sv)
    }

    // ---------- shell ----------

    private fun topBar(): View {
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setBackgroundColor(cSurface)
        bar.setPadding(dp(18), dp(14), dp(18), dp(14))
        bar.elevation = dp(2).toFloat()

        val brandWrap = FrameLayout(this)
        val brandBg = View(this)
        brandBg.background = rounded(cChipBg, 10)
        brandWrap.addView(brandBg, FrameLayout.LayoutParams(dp(30), dp(30)))
        brandWrap.addView(icon(R.drawable.ic_folder, 16, cChipText), FrameLayout.LayoutParams(dp(16), dp(16)).also { it.gravity = Gravity.CENTER })
        bar.addView(brandWrap, lin(WRAP, WRAP).also { it.marginEnd = dp(10) })

        bar.addView(label(getString(R.string.app_name), 18f, cOnSurface, true), lin(0, WRAP, 1f))

        bar.addView(iconBtn(R.drawable.ic_globe, 20, cOnSurfaceVariant) {
            L.set(this, L.next())
            rootView.layoutDirection = L.dir()
            showMain()
        })
        return bar
    }

    private fun showMain() {
        showingGate = false
        val outer = LinearLayout(this)
        outer.orientation = LinearLayout.VERTICAL

        outer.addView(topBar(), lin(MATCH, WRAP))

        val content = FrameLayout(this)
        outer.addView(content, lin(MATCH, 0, 1f))

        val nav = BottomNavigationView(this)
        nav.setBackgroundColor(cSurface)
        nav.elevation = dp(4).toFloat()
        nav.itemIconTintList = androidx.core.content.res.ResourcesCompat.getColorStateList(resources, R.color.nav_item_color, theme)
        nav.itemTextColor = androidx.core.content.res.ResourcesCompat.getColorStateList(resources, R.color.nav_item_color, theme)
        nav.inflateMenu(R.menu.bottom_nav_menu)
        nav.menu.findItem(R.id.nav_home).title = L.t("الرئيسية")
        nav.menu.findItem(R.id.nav_browse).title = L.t("تصفح")
        nav.menu.findItem(R.id.nav_settings).title = L.t("الإعدادات")
        nav.selectedItemId = when (tab) { 0 -> R.id.nav_home; 1 -> R.id.nav_browse; else -> R.id.nav_settings }
        nav.setOnItemSelectedListener {
            tab = when (it.itemId) { R.id.nav_home -> 0; R.id.nav_browse -> 1; else -> 2 }
            selection.clear()
            body(content)
            true
        }
        outer.addView(nav, lin(MATCH, WRAP))
        setRoot(outer)

        refresh = { body(content) }
        body(content)
    }

    private fun body(content: FrameLayout) {
        val t = AutoTransition()
        t.duration = 120
        TransitionManager.beginDelayedTransition(content, t)
        content.removeAllViews()
        when (tab) {
            0 -> content.addView(buildHome(), FrameLayout.LayoutParams(MATCH, MATCH))
            1 -> content.addView(buildBrowse(), FrameLayout.LayoutParams(MATCH, MATCH))
            else -> content.addView(buildSettings(), FrameLayout.LayoutParams(MATCH, MATCH))
        }
    }

    /** Invalidates the cached listing for the folder/category we're about to show and kicks off
     *  a background scan for it. Call this whenever browseDir or browseFilter changes — never on
     *  a plain search/sort/selection change, those just re-filter the cache in memory. */
    private fun loadBrowse() {
        rawEntries = null
        browseLoading = true
        val myToken = ++loadToken
        val dir = browseDir
        val filter = browseFilter
        Thread {
            val result = if (filter != null) {
                val out = mutableListOf<File>()
                Fs.listRecursive(Fs.root(), { Fs.catOf(it.name) == filter }, out)
                out.map { Entry(it, false, it.length(), it.lastModified()) }
            } else {
                Fs.list(dir)
            }
            runOnUiThread {
                if (myToken == loadToken) {
                    rawEntries = result
                    browseLoading = false
                    if (tab == 1) refresh?.invoke()
                }
            }
        }.start()
    }

    // ---------- home ----------

    private fun storageCard(): View {
        val c = card()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(14), dp(16), dp(14))

        val stat = StatFs(Environment.getExternalStorageDirectory().absolutePath)
        val total = stat.totalBytes
        val free = stat.availableBytes
        val used = total - free
        val frac = if (total > 0) used.toFloat() / total.toFloat() else 0f

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.addView(icon(R.drawable.ic_storage, 18, cChipText), lin(WRAP, WRAP).also { it.marginEnd = dp(8) })
        head.addView(label("التخزين الداخلي", 14f, cOnSurface, true), lin(0, WRAP, 1f))
        col.addView(head)

        val track = FrameLayout(this)
        track.background = rounded(cSurfaceVariant, 4)
        val fill = View(this)
        fill.background = rounded(cPrimary, 4)
        track.addView(fill, FrameLayout.LayoutParams(0, dp(7)))
        col.addView(track, lin(MATCH, dp(7)).also { it.topMargin = dp(10) })
        track.post {
            val w = (track.width * frac).toInt().coerceAtLeast(dp(7))
            fill.layoutParams = FrameLayout.LayoutParams(w, dp(7))
        }

        val sub = raw(
            Fs.humanSize(used) + " " + L.t("مستخدم") + "  ·  " + Fs.humanSize(free) + " " + L.t("متاح"),
            12.5f, cOnSurfaceVariant
        )
        sub.setPadding(0, dp(8), 0, 0)
        col.addView(sub)

        c.addView(col)
        rippleBg(c)
        c.setOnClickListener { browseDir = Fs.root(); browseFilter = null; tab = 1; loadBrowse(); showMain() }
        return c
    }

    private fun categoryCard(iconRes: Int, tint: Int, title: String, onClick: () -> Unit): View {
        val c = card()
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(14), dp(14), dp(14), dp(14))

        val badgeWrap = FrameLayout(this)
        val badgeBg = View(this)
        badgeBg.background = rounded(cChipBg, 12)
        badgeWrap.addView(badgeBg, FrameLayout.LayoutParams(dp(38), dp(38)))
        badgeWrap.addView(icon(iconRes, 19, tint), FrameLayout.LayoutParams(dp(19), dp(19)).also { it.gravity = Gravity.CENTER })
        col.addView(badgeWrap)

        col.addView(label(title, 13.5f, cOnSurface, true).also { it.setPadding(0, dp(10), 0, 0) })

        c.addView(col)
        rippleBg(c)
        c.setOnClickListener { onClick() }
        return c
    }

    private fun goCategory(cat: Cat, title: String) {
        browseFilter = cat
        browseFilterTitle = title
        tab = 1
        selection.clear()
        loadBrowse()
        showMain()
    }

    private fun goFolder(dir: File) {
        browseDir = dir
        browseFilter = null
        tab = 1
        selection.clear()
        loadBrowse()
        showMain()
    }

    private fun buildHome(): View {
        val sv = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(16), dp(16), dp(24))
        sv.addView(col)

        col.addView(storageCard(), lin(MATCH, WRAP))

        col.addView(sectionHeader("كل الملفات"))
        val grid1 = LinearLayout(this)
        grid1.orientation = LinearLayout.HORIZONTAL
        grid1.addView(categoryCard(R.drawable.ic_image, color(R.color.cat_image), "الصور") { goCategory(Cat.IMAGE, L.t("الصور")) }, lin(0, WRAP, 1f).also { it.marginEnd = dp(8) })
        grid1.addView(categoryCard(R.drawable.ic_video, color(R.color.cat_video), "الفيديو") { goCategory(Cat.VIDEO, L.t("الفيديو")) }, lin(0, WRAP, 1f).also { it.marginEnd = dp(8) })
        grid1.addView(categoryCard(R.drawable.ic_audio, color(R.color.cat_audio), "الصوتيات") { goCategory(Cat.AUDIO, L.t("الصوتيات")) }, lin(0, WRAP, 1f))
        col.addView(grid1, lin(MATCH, WRAP))

        val grid2 = LinearLayout(this)
        grid2.orientation = LinearLayout.HORIZONTAL
        grid2.addView(categoryCard(R.drawable.ic_doc, color(R.color.cat_doc), "المستندات") { goCategory(Cat.DOC, L.t("المستندات")) }, lin(0, WRAP, 1f).also { it.marginEnd = dp(8) })
        grid2.addView(categoryCard(R.drawable.ic_zip, color(R.color.cat_zip), "الأرشيفات") { goCategory(Cat.ZIP, L.t("الأرشيفات")) }, lin(0, WRAP, 1f).also { it.marginEnd = dp(8) })
        grid2.addView(categoryCard(R.drawable.ic_apk, color(R.color.cat_apk), "التطبيقات") { goCategory(Cat.APK, L.t("التطبيقات")) }, lin(0, WRAP, 1f))
        col.addView(grid2, lin(MATCH, WRAP).also { it.topMargin = dp(10) })

        val grid3 = LinearLayout(this)
        grid3.orientation = LinearLayout.HORIZONTAL
        grid3.addView(categoryCard(R.drawable.ic_download, color(R.color.cat_download), "التنزيلات") { goFolder(Cfg.defaultDownloadDir()) }, lin(0, WRAP, 1f).also { it.marginEnd = dp(8) })
        grid3.addView(categoryCard(R.drawable.ic_storage, color(R.color.cat_all), "كل الملفات") { goFolder(Fs.root()) }, lin(0, WRAP, 1f).also { it.marginEnd = dp(8) })
        grid3.addView(View(this), lin(0, WRAP, 1f))
        col.addView(grid3, lin(MATCH, WRAP).also { it.topMargin = dp(10) })

        return sv
    }

    // ---------- browse ----------

    private fun currentEntries(): List<Entry> {
        val raw = rawEntries ?: return emptyList()
        var list = raw.sortedWith(when (sortMode) {
            1 -> compareByDescending<Entry> { it.isDir }.thenByDescending { it.lastModified }
            2 -> compareByDescending<Entry> { it.isDir }.thenByDescending { it.size }
            else -> compareByDescending<Entry> { it.isDir }.thenBy { it.name.lowercase(Locale.US) }
        })
        if (searchQuery.isNotBlank()) list = list.filter { it.name.contains(searchQuery, ignoreCase = true) }
        return list
    }

    private fun browseTitle(): String {
        if (browseFilter != null) return browseFilterTitle
        return if (browseDir == Fs.root()) L.t("التخزين الداخلي") else browseDir.name
    }

    private fun canGoUp(): Boolean = browseFilter == null && browseDir != Fs.root() && browseDir.parentFile != null

    private fun browseHeader(): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(16), dp(10), dp(16), dp(6))

        if (browseFilter != null) {
            row.addView(iconBtn(R.drawable.ic_close, 18) {
                browseFilter = null
                browseDir = Fs.root()
                loadBrowse()
                showMain()
            })
        } else if (canGoUp()) {
            row.addView(iconBtn(if (L.isAr()) R.drawable.ic_chevron_right else R.drawable.ic_chevron_left, 18) {
                browseDir = browseDir.parentFile ?: Fs.root()
                loadBrowse()
                refresh?.invoke()
            })
        }
        row.addView(label(browseTitle(), 16f, cOnSurface, true).also { it.id = View.NO_ID }, lin(0, WRAP, 1f).also { it.marginStart = dp(6) })
        row.addView(iconBtn(R.drawable.ic_sort, 19) { showSortMenu() })
        if (browseFilter == null) {
            row.addView(iconBtn(R.drawable.ic_new_folder, 19) { showNewFolderDialog() })
        }
        if (clipboard != null) {
            row.addView(iconBtn(R.drawable.ic_check_box, 19, cChipText) { doPaste() })
        }
        return row
    }

    private fun searchRow(): View {
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.HORIZONTAL
        wrap.gravity = Gravity.CENTER_VERTICAL
        wrap.background = rounded(cSurfaceVariant, 12)
        wrap.setPadding(dp(12), dp(8), dp(12), dp(8))
        wrap.addView(icon(R.drawable.ic_search, 16, cOnSurfaceMuted), lin(WRAP, WRAP).also { it.marginEnd = dp(8) })
        val input = EditText(this)
        input.setText(searchQuery)
        input.hint = L.t("البحث")
        input.setHintTextColor(cOnSurfaceMuted)
        input.setTextColor(cOnSurface)
        input.background = null
        input.textSize = 14f
        input.setPadding(0, 0, 0, 0)
        input.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                searchQuery = s?.toString() ?: ""
                refresh?.invoke()
            }
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        })
        wrap.addView(input, lin(0, WRAP, 1f))
        return wrap
    }

    private fun selectionToolbar(): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setBackgroundColor(cChipBg)
        row.setPadding(dp(14), dp(10), dp(10), dp(10))
        row.addView(iconBtn(R.drawable.ic_close, 18, cChipText) { selection.clear(); refresh?.invoke() })
        row.addView(raw("${selection.size} " + L.t("تم التحديد"), 14f, cChipText, true), lin(0, WRAP, 1f).also { it.marginStart = dp(8) })
        if (selection.size == 1) {
            row.addView(iconBtn(R.drawable.ic_rename, 18, cChipText) { doRename(selection.first()); })
            if (Fs.isZip(selection.first())) {
                row.addView(iconBtn(R.drawable.ic_extract, 18, cChipText) { doExtract(selection.first()) })
            }
        }
        row.addView(iconBtn(R.drawable.ic_copy, 18, cChipText) { doCopy() })
        row.addView(iconBtn(R.drawable.ic_cut, 18, cChipText) { doCut() })
        row.addView(iconBtn(R.drawable.ic_share, 18, cChipText) { doShare(selection.toList()) })
        row.addView(iconBtn(R.drawable.ic_trash, 18, cDanger) { doDeleteSelection() })
        return row
    }

    private fun fileRow(e: Entry): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(16), dp(12), dp(16), dp(12))

        val selected = selection.contains(e.file)
        if (selection.isNotEmpty()) {
            row.addView(icon(if (selected) R.drawable.ic_check_box else R.drawable.ic_check_box_blank, 20, if (selected) cPrimary else cOnSurfaceMuted),
                lin(WRAP, WRAP).also { it.marginEnd = dp(12) })
        } else {
            val (iconRes, tint) = iconFor(e)
            val badgeWrap = FrameLayout(this)
            val badgeBg = View(this)
            badgeBg.background = rounded(cChipBg, 10)
            badgeWrap.addView(badgeBg, FrameLayout.LayoutParams(dp(36), dp(36)))
            badgeWrap.addView(icon(iconRes, 18, tint), FrameLayout.LayoutParams(dp(18), dp(18)).also { it.gravity = Gravity.CENTER })
            row.addView(badgeWrap, lin(WRAP, WRAP).also { it.marginEnd = dp(12) })
        }

        val textCol = LinearLayout(this)
        textCol.orientation = LinearLayout.VERTICAL
        textCol.addView(raw(e.name, 14.5f, cOnSurface, false))
        val meta = if (e.isDir) {
            val (dirs, files) = Fs.countEntries(e.file)
            "$dirs " + L.t("مجلدات") + "  ·  $files " + L.t("ملفات")
        } else {
            Fs.humanSize(e.size) + "  ·  " + SimpleDateFormat("dd/MM/yyyy", Locale.US).format(e.lastModified)
        }
        textCol.addView(raw(meta, 12f, cOnSurfaceVariant).also { it.setPadding(0, dp(2), 0, 0) })
        row.addView(textCol, lin(0, WRAP, 1f))

        row.addView(iconBtn(R.drawable.ic_more, 18, cOnSurfaceMuted) { showItemActions(e) })

        rippleBg(row)
        row.setOnClickListener {
            if (selection.isNotEmpty()) {
                toggleSelect(e.file)
            } else if (e.isDir) {
                browseDir = e.file
                loadBrowse()
                refresh?.invoke()
            } else {
                openFile(e.file)
            }
        }
        row.setOnLongClickListener {
            toggleSelect(e.file)
            true
        }
        return row
    }

    private fun iconFor(e: Entry): Pair<Int, Int> {
        if (e.isDir) return R.drawable.ic_folder to cChipText
        return when (e.cat) {
            Cat.IMAGE -> R.drawable.ic_image to color(R.color.cat_image)
            Cat.VIDEO -> R.drawable.ic_video to color(R.color.cat_video)
            Cat.AUDIO -> R.drawable.ic_audio to color(R.color.cat_audio)
            Cat.DOC -> R.drawable.ic_doc to color(R.color.cat_doc)
            Cat.APK -> R.drawable.ic_apk to color(R.color.cat_apk)
            Cat.ZIP -> R.drawable.ic_zip to color(R.color.cat_zip)
            Cat.OTHER -> R.drawable.ic_file to cOnSurfaceVariant
        }
    }

    private fun toggleSelect(f: File) {
        if (!selection.remove(f)) selection.add(f)
        refresh?.invoke()
    }

    private fun buildBrowse(): View {
        val outer = LinearLayout(this)
        outer.orientation = LinearLayout.VERTICAL

        if (selection.isNotEmpty()) {
            outer.addView(selectionToolbar(), lin(MATCH, WRAP))
        } else {
            outer.addView(browseHeader(), lin(MATCH, WRAP))
            val searchWrap = LinearLayout(this)
            searchWrap.setPadding(dp(16), dp(2), dp(16), dp(8))
            searchWrap.addView(searchRow(), lin(MATCH, WRAP))
            outer.addView(searchWrap, lin(MATCH, WRAP))
        }

        val sv = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(4), dp(16), dp(24))
        sv.addView(col)

        if (rawEntries == null) {
            if (!browseLoading) loadBrowse()
            val loadingWrap = FrameLayout(this)
            val pb = ProgressBar(this)
            pb.indeterminateTintList = ColorStateList.valueOf(cPrimary)
            loadingWrap.addView(pb, FrameLayout.LayoutParams(WRAP, WRAP).also { it.gravity = Gravity.CENTER })
            col.addView(loadingWrap, lin(MATCH, dp(160)))
            outer.addView(sv, lin(MATCH, 0, 1f))
            return outer
        }

        val entries = currentEntries()
        if (entries.isEmpty()) {
            val empty = card()
            val t = label(if (browseFilter != null) "لا توجد ملفات هنا" else "مجلد فارغ", 13.5f, cOnSurfaceMuted)
            t.gravity = Gravity.CENTER
            t.setPadding(dp(16), dp(40), dp(16), dp(40))
            empty.addView(t)
            col.addView(empty, lin(MATCH, WRAP))
        } else {
            val shown = entries.take(RENDER_CAP)
            val rows = shown.map { fileRow(it) }
            col.addView(groupCard(rows), lin(MATCH, WRAP))
            if (entries.size > RENDER_CAP) {
                col.addView(raw(
                    L.t("تم عرض") + " $RENDER_CAP " + L.t("من") + " ${entries.size}",
                    12f, cOnSurfaceMuted
                ).also { it.gravity = Gravity.CENTER; it.setPadding(0, dp(10), 0, 0) })
            }
        }

        outer.addView(sv, lin(MATCH, 0, 1f))
        return outer
    }

    private fun showSortMenu() {
        val options = arrayOf(L.t("الاسم"), L.t("التاريخ"), L.t("الحجم"))
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(L.t("فرز"))
            .setSingleChoiceItems(options, sortMode) { dialog, which ->
                sortMode = which
                dialog.dismiss()
                refresh?.invoke()
            }
            .show()
    }

    private fun showNewFolderDialog() {
        val input = EditText(this)
        input.hint = L.t("اسم المجلد")
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(L.t("مجلد جديد"))
            .setView(input)
            .setPositiveButton(L.t("إنشاء")) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                val created = Fs.createFolder(browseDir, name)
                if (created == null) toast("موجود مسبقاً") else { toast("تم الإنشاء"); loadBrowse(); refresh?.invoke() }
            }
            .setNegativeButton(L.t("إلغاء"), null)
            .show()
    }

    private fun doCopy() {
        clipboard = selection.toMutableList()
        clipboardCut = false
        selection.clear()
        refresh?.invoke()
    }

    private fun doCut() {
        clipboard = selection.toMutableList()
        clipboardCut = true
        selection.clear()
        refresh?.invoke()
    }

    private fun doPaste() {
        val items = clipboard ?: return
        for (f in items) {
            if (!f.exists()) continue
            if (clipboardCut) Fs.move(f, browseDir) else Fs.copy(f, browseDir)
        }
        toast(if (clipboardCut) "تم النقل" else "تم اللصق")
        if (clipboardCut) clipboard = null
        loadBrowse()
        refresh?.invoke()
    }

    private fun doDeleteSelection() {
        val items = selection.toList()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setMessage(L.t("حذف العناصر المحددة؟"))
            .setPositiveButton(L.t("حذف")) { _, _ ->
                items.forEach { Fs.deleteRecursive(it) }
                selection.clear()
                toast("تم الحذف")
                loadBrowse()
                refresh?.invoke()
            }
            .setNegativeButton(L.t("إلغاء"), null)
            .show()
    }

    private fun doRename(f: File) {
        val input = EditText(this)
        input.setText(f.name)
        input.setSelection(f.name.length)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(L.t("إعادة تسمية"))
            .setView(input)
            .setPositiveButton(L.t("حفظ")) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                val result = Fs.rename(f, name)
                if (result == null) {
                    toast("الاسم مستخدم بالفعل")
                } else {
                    selection.clear()
                    loadBrowse()
                    refresh?.invoke()
                }
            }
            .setNegativeButton(L.t("إلغاء"), null)
            .show()
    }

    private fun doShare(files: List<File>) {
        if (files.isEmpty()) return
        val uris = ArrayList(files.map { FileProvider.getUriForFile(this, AUTH, it) })
        val i = Intent(if (uris.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND)
        i.type = "*/*"
        if (uris.size > 1) i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris) else i.putExtra(Intent.EXTRA_STREAM, uris[0])
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, L.t("مشاركة")))
    }

    private fun doExtract(f: File) {
        Thread {
            try {
                val dest = Zip.extract(f)
                runOnUiThread {
                    toast("تم فك ضغط")
                    browseDir = dest
                    browseFilter = null
                    selection.clear()
                    loadBrowse()
                    showMain()
                }
            } catch (e: Exception) {
                runOnUiThread { toast("فشل فك الضغط") }
            }
        }.start()
    }

    private fun openFile(f: File) {
        if (Fs.isZip(f)) {
            doExtract(f)
            return
        }
        if (f.extension.lowercase(Locale.US) == "apk") {
            val uri = FileProvider.getUriForFile(this, AUTH, f)
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, "application/vnd.android.package-archive")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(i) } catch (e: Exception) { toast("فتح باستخدام") }
            return
        }
        val uri = FileProvider.getUriForFile(this, AUTH, f)
        val i = Intent(Intent.ACTION_VIEW)
        i.setDataAndType(uri, mimeFor(f))
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(Intent.createChooser(i, L.t("فتح باستخدام")))
        } catch (e: Exception) {
            toast("فتح باستخدام")
        }
    }

    private fun mimeFor(f: File): String = when (Fs.catOf(f.name)) {
        Cat.IMAGE -> "image/*"
        Cat.VIDEO -> "video/*"
        Cat.AUDIO -> "audio/*"
        Cat.DOC -> "application/octet-stream"
        else -> "*/*"
    }

    private fun showItemActions(e: Entry) {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        if (!e.isDir) {
            if (Fs.isZip(e.file)) items.add(L.t("فك الضغط") to { doExtract(e.file) })
            else items.add(L.t("فتح باستخدام") to { openFile(e.file) })
        }
        items.add(L.t("إعادة تسمية") to { doRename(e.file) })
        items.add(L.t("نسخ") to { selection.clear(); selection.add(e.file); doCopy() })
        items.add(L.t("قص") to { selection.clear(); selection.add(e.file); doCut() })
        items.add(L.t("مشاركة") to { doShare(listOf(e.file)) })
        items.add(L.t("تفاصيل") to { showDetails(e) })
        items.add(L.t("حذف") to {
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setMessage(L.t("حذف العناصر المحددة؟"))
                .setPositiveButton(L.t("حذف")) { _, _ -> Fs.deleteRecursive(e.file); toast("تم الحذف"); loadBrowse(); refresh?.invoke() }
                .setNegativeButton(L.t("إلغاء"), null)
                .show()
        })

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(e.name)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .show()
    }

    private fun showDetails(e: Entry) {
        val msg = L.t("المسار") + ": ${e.file.absolutePath}\n" +
            L.t("الحجم") + ": " + (if (e.isDir) "—" else Fs.humanSize(e.size)) + "\n" +
            L.t("آخر تعديل") + ": " + SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(e.lastModified)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(L.t("تفاصيل"))
            .setMessage(msg)
            .setPositiveButton(L.t("حفظ"), null)
            .show()
    }

    // ---------- settings ----------

    private fun buildSettings(): View {
        val sv = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(4), dp(16), dp(28))
        sv.addView(col)

        col.addView(sectionHeader("الإذن"))
        col.addView(groupCard(listOf(
            iconRow(
                R.drawable.ic_shield, L.t("إذن الوصول لكل الملفات"),
                if (Perm.hasAllFiles()) L.t("ممنوح") else L.t("غير ممنوح — اضغط للسماح"), true
            ) { if (!Perm.hasAllFiles()) Perm.requestAllFiles(this) }
        )), lin(MATCH, WRAP))

        col.addView(sectionHeader("المراقبة التلقائية"))
        val watchRows = mutableListOf<View>()
        watchRows.add(iconRow(R.drawable.ic_sync, L.t("المراقبة التلقائية"), if (Cfg.watchEnabled(this)) L.t("ممنوح") else "—", true) {
            val on = !Cfg.watchEnabled(this)
            Cfg.setWatchEnabled(this, on)
            if (on) WatchService.start(this) else WatchService.stop(this)
            refresh?.invoke()
        })
        col.addView(groupCard(watchRows), lin(MATCH, WRAP))
        col.addView(label("فك ضغط ملفات ZIP الجديدة تلقائياً", 12.5f, cOnSurfaceMuted).also { it.setPadding(dp(16), dp(6), dp(16), 0) })

        col.addView(sectionHeader("مجلدات المراقبة"))
        val folders = Cfg.watchFolders(this).toList()
        val folderRows = folders.map { path -> watchFolderRow(path) }
        if (folderRows.isNotEmpty()) col.addView(groupCard(folderRows), lin(MATCH, WRAP))
        col.addView(secondary("+ " + L.t("إضافة مجلد")) {
            showFolderPicker { chosen ->
                Cfg.addWatchFolder(this, chosen.absolutePath)
                if (Cfg.watchEnabled(this)) WatchService.restart(this)
                showMain()
            }
        }, lin(WRAP, WRAP).also { it.topMargin = dp(10) })

        col.addView(sectionHeader("اللغة"))
        col.addView(groupCard(listOf(
            iconRow(R.drawable.ic_globe, L.t("اللغة"), L.name(), true) {
                L.set(this, L.next())
                rootView.layoutDirection = L.dir()
                showMain()
            }
        )), lin(MATCH, WRAP))

        col.addView(sectionHeader("عن التطبيق"))
        col.addView(groupCard(listOf(
            iconRow(R.drawable.ic_folder, getString(R.string.app_name), "v" + packageManager.getPackageInfo(packageName, 0).versionName, false) {}
        )), lin(MATCH, WRAP))
        col.addView(label("يراقب مجلدات جهازك ويفك ضغط أي ملف ZIP جديد تلقائياً، بالإضافة لإدارة ملفات كاملة.", 12.5f, cOnSurfaceMuted).also {
            it.setPadding(dp(16), dp(8), dp(16), 0)
        })

        return sv
    }

    private fun watchFolderRow(path: String): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(16), dp(12), dp(16), dp(12))
        row.addView(icon(R.drawable.ic_folder, 20, cOnSurfaceVariant), lin(WRAP, WRAP).also { it.marginEnd = dp(14) })
        val name = File(path).name.ifEmpty { path }
        row.addView(raw(name, 15f, cOnSurface), lin(0, WRAP, 1f))
        row.addView(iconBtn(R.drawable.ic_trash, 18, cDanger) {
            Cfg.removeWatchFolder(this, path)
            if (Cfg.watchEnabled(this)) WatchService.restart(this)
            refresh?.invoke()
        })
        return row
    }

    // ---------- folder picker (used by "add watch folder") ----------

    private fun showFolderPicker(onChosen: (File) -> Unit) {
        var pickDir = Fs.root()

        fun render() {
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL

            val head = LinearLayout(this)
            head.orientation = LinearLayout.HORIZONTAL
            head.gravity = Gravity.CENTER_VERTICAL
            head.setBackgroundColor(cSurface)
            head.setPadding(dp(16), dp(14), dp(16), dp(14))
            head.addView(iconBtn(R.drawable.ic_close, 18) { showMain() })
            if (pickDir != Fs.root()) {
                head.addView(iconBtn(if (L.isAr()) R.drawable.ic_chevron_right else R.drawable.ic_chevron_left, 18) {
                    pickDir = pickDir.parentFile ?: Fs.root()
                    render()
                })
            }
            head.addView(label(if (pickDir == Fs.root()) L.t("التخزين الداخلي") else pickDir.name, 15f, cOnSurface, true), lin(0, WRAP, 1f).also { it.marginStart = dp(6) })
            col.addView(head, lin(MATCH, WRAP))

            val sv = ScrollView(this)
            val list = LinearLayout(this)
            list.orientation = LinearLayout.VERTICAL
            list.setPadding(dp(16), dp(12), dp(16), dp(12))
            sv.addView(list)

            val dirs = Fs.list(pickDir).filter { it.isDir }
            if (dirs.isEmpty()) {
                list.addView(label("مجلد فارغ", 13f, cOnSurfaceMuted).also { it.setPadding(dp(4), dp(20), dp(4), dp(20)) })
            } else {
                val rows = dirs.map { entry ->
                    iconRow(R.drawable.ic_folder, entry.name, null, true) {
                        pickDir = entry.file
                        render()
                    }
                }
                list.addView(groupCard(rows), lin(MATCH, WRAP))
            }
            col.addView(sv, lin(MATCH, 0, 1f))

            col.addView(primary(L.t("اختر") + " \"" + (if (pickDir == Fs.root()) L.t("التخزين الداخلي") else pickDir.name) + "\"") {
                onChosen(pickDir)
            }, lin(MATCH, WRAP).also { it.setMargins(dp(16), dp(8), dp(16), dp(16)) })

            setRoot(col)
        }
        render()
    }
}
