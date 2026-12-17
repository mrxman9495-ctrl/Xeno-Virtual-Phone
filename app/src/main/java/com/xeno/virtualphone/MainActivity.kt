package com.xeno.virtualphone

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/**
 * XENO Virtual Phone — a light virtual space.
 *
 * Honest design: a true in-app container engine (VirtualApp-style hooking) is
 * heavy and breaks signature-checked apps like Muse. Instead this app uses
 * Android's own second space, which keeps the original signature:
 *  - Root mode: create/start a real secondary Android user, install apps into
 *    it with `pm install-existing`, launch them there. Fresh data/account.
 *  - No root: Samsung Secure Folder / Dual Messenger / Work Profile guides.
 * The in-app launcher lists apps, pins them to the Virtual Space, and makes
 * home-screen "<App> 2" shortcuts (shortcut = same data, clearly labelled).
 */
class MainActivity : Activity() {

    private val navy = Color.parseColor("#071126")
    private val card = Color.parseColor("#0E1E3D")
    private val cyan = Color.parseColor("#00E5FF")
    private val gold = Color.parseColor("#FFC107")
    private val muted = Color.parseColor("#9FB3C8")
    private val green = Color.parseColor("#3DDB84")

    data class AppItem(val label: String, val pkg: String, val info: ApplicationInfo)

    private var allApps: List<AppItem> = emptyList()
    private var shownApps: List<AppItem> = emptyList()
    private var virtualOnly = true
    private var lastQuery = ""
    private lateinit var adapter: AppAdapter
    private lateinit var statusText: TextView
    private lateinit var tabVirtual: Button
    private lateinit var rootBtnField: Button
    private lateinit var tabAll: Button
    private val iconCache = mutableMapOf<String, Drawable>()

    private val prefs get() = getSharedPreferences("xeno_vp", MODE_PRIVATE)
    private var rootMode: Boolean
        get() = prefs.getBoolean("root_mode", false)
        set(v) { prefs.edit().putBoolean("root_mode", v).apply() }
    private var virtualUserId: Int
        get() = prefs.getInt("virtual_user_id", -1)
        set(v) { prefs.edit().putInt("virtual_user_id", v).apply() }
    private fun pinned(): MutableSet<String> =
        (prefs.getStringSet("pinned", emptySet()) ?: emptySet()).toMutableSet()
    private fun setPinned(s: Set<String>) { prefs.edit().putStringSet("pinned", s).apply() }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int = 18, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color); cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }
    private fun tv(text: String, size: Float, color: Int = Color.WHITE, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }
    private fun btn(text: String, bg: Int, fg: Int = Color.WHITE): Button =
        Button(this).apply {
            this.text = text; isAllCaps = false; textSize = 14f; setTextColor(fg)
            background = rounded(bg, 14)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    private fun busy(msg: String) { statusText.text = msg }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(navy)
            setPadding(dp(16), dp(18), dp(16), dp(12))
        }

        // Header
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val logo = ImageView(this).apply {
            try { setImageResource(R.mipmap.ic_launcher) } catch (e: Exception) {}
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
        }
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            addView(tv("XENO Virtual Phone", 21f, Color.WHITE, true))
            addView(tv("এক phone-এ দ্বিতীয় space • হালকা", 13f, cyan))
        }
        header.addView(logo); header.addView(titles)
        root.addView(header)

        // Status card
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(card, 18, Color.parseColor("#1D3A66"))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        statusText = tv("…", 13.5f, muted)
        statusCard.addView(statusText)
        val btnRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val spaceBtn = btn("Virtual Space বানাও / চালু করো", Color.parseColor("#123B7A"), cyan).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { setupSpace() }
        }
        val guideBtn = btn("Guide", Color.parseColor("#2A2410"), gold).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(8) }
            setOnClickListener { showGuide() }
        }
        btnRow1.addView(spaceBtn); btnRow1.addView(guideBtn)
        statusCard.addView(btnRow1)
        val btnRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val rootBtn = btn("", Color.parseColor("#10281C"), green).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { toggleRoot() }
        }
        rootBtnField = rootBtn
        val honestBtn = btn("Muse চলবে তো?", Color.parseColor("#33162B"), Color.parseColor("#FF9AD5")).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(8) }
            setOnClickListener { showHonest() }
        }
        btnRow2.addView(rootBtn); btnRow2.addView(honestBtn)
        statusCard.addView(btnRow2)
        root.addView(statusCard)
        updateRootBtn(rootBtn)

        // Tabs
        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        tabVirtual = btn("Virtual Space", Color.parseColor("#123B7A"), cyan).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { virtualOnly = true; refreshTabs(); applyFilter() }
        }
        tabAll = btn("সব App", card, muted).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { leftMargin = dp(8) }
            setOnClickListener { virtualOnly = false; refreshTabs(); applyFilter() }
        }
        tabs.addView(tabVirtual); tabs.addView(tabAll)
        root.addView(tabs)

        // Search
        val search = EditText(this).apply {
            hint = "App খোঁজো…"
            setHintTextColor(muted); setTextColor(Color.WHITE); textSize = 15f
            background = rounded(card, 14, Color.parseColor("#1D3A66"))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { lastQuery = s?.toString() ?: ""; applyFilter() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        root.addView(search)

        // App list (virtual launcher)
        val list = ListView(this).apply {
            divider = null; dividerHeight = dp(8)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = dp(10) }
        }
        adapter = AppAdapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ -> appOptions(shownApps[pos]) }
        root.addView(list)

        root.addView(tv("XENO Technology • Virtual Space-এ app-এর data/account সম্পূর্ণ আলাদা থাকে", 11.5f, muted).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0)
        })

        setContentView(root)
        refreshTabs()
        loadApps()
        refreshStatus()
    }

    private fun refreshTabs() {
        tabVirtual.background = rounded(if (virtualOnly) Color.parseColor("#123B7A") else card, 14)
        tabVirtual.setTextColor(if (virtualOnly) cyan else muted)
        tabAll.background = rounded(if (!virtualOnly) Color.parseColor("#123B7A") else card, 14)
        tabAll.setTextColor(if (!virtualOnly) cyan else muted)
    }

    private fun updateRootBtn(b: Button) {
        b.text = if (rootMode) "Root Mode: ON" else "Root Mode: OFF"
    }

    private fun profileCount(): Int = try {
        (getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps).profiles.size
    } catch (e: Exception) { 1 }

    private fun refreshStatus() {
        val rootInfo = Root.detect()
        val profiles = profileCount()
        val uid = virtualUserId
        val lines = mutableListOf<String>()
        lines.add("${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE}")
        lines.add("Root: ${if (rootInfo.available) rootInfo.manager + " পাওয়া গেছে" else "নাই"} • Root Mode ${if (rootMode) "ON" else "OFF"}")
        lines.add("Phone-এ profile/space: $profiles টা" +
            if (profiles > 1) " (দ্বিতীয় space আছে — Secure Folder/Work Profile)" else "")
        lines.add(when {
            uid >= 0 -> "Virtual Space user: #$uid (root second user)"
            rootMode -> "Virtual Space এখনো বানানো হয়নি — উপরের button চাপো"
            else -> "Root ছাড়া: Secure Folder-ই দ্বিতীয় space (Guide দেখো)"
        })
        statusText.text = lines.joinToString("\n")
    }

    private fun loadApps() {
        thread {
            val pm = packageManager
            val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = try { pm.queryIntentActivities(main, 0) } catch (e: Exception) { emptyList() }
            val seen = mutableSetOf<String>()
            val apps = mutableListOf<AppItem>()
            for (ri in resolved) {
                val pkg = ri.activityInfo.packageName
                if (pkg == packageName || !seen.add(pkg)) continue
                try {
                    val info = pm.getApplicationInfo(pkg, 0)
                    apps.add(AppItem(ri.loadLabel(pm).toString(), pkg, info))
                } catch (e: Exception) {}
            }
            apps.sortBy { it.label.lowercase() }
            runOnUiThread { allApps = apps; applyFilter() }
        }
    }

    private fun applyFilter() {
        val pin = pinned()
        val q = lastQuery.trim().lowercase()
        shownApps = allApps.filter { app ->
            (!virtualOnly || pin.contains(app.pkg)) &&
            (q.isEmpty() || app.label.lowercase().contains(q) || app.pkg.lowercase().contains(q))
        }
        adapter.notifyDataSetChanged()
        if (virtualOnly && shownApps.isEmpty() && q.isEmpty()) {
            busy("Virtual Space খালি। \"সব App\" থেকে app বেছে Virtual Space-এ যোগ করো।")
        }
    }

    // ---------- Virtual Space setup ----------
    private fun setupSpace() {
        if (!rootMode) {
            AlertDialog.Builder(this)
                .setTitle("দ্বিতীয় space বানানো")
                .setMessage(
                    "Root ছাড়া সবচেয়ে নিরাপদ দ্বিতীয় space হলো Samsung Secure Folder — " +
                    "ওখানে Muse-এর দ্বিতীয় copy আসল signature সহ চলে, আলাদা account login হয়।\n\n" +
                    "Root থাকলে এই app Android-এর আসল second user বানাতে পারে: " +
                    "সব app-এর দ্বিতীয় copy, আলাদা data, আসল signature।")
                .setPositiveButton("Secure Folder guide") { _, _ -> showGuide() }
                .setNeutralButton("Root Mode ON করো") { _, _ -> toggleRoot() }
                .setNegativeButton("বন্ধ", null)
                .show()
            return
        }
        busy("Virtual Space খোঁজা হচ্ছে… (KernelSU-তে Allow দিও)")
        thread {
            val (ok, idOut) = Root.checkRoot()
            if (!ok) {
                runOnUiThread { busy("Root পাওয়া যায়নি: $idOut"); toast("Root Allow দাও, তারপর আবার চেষ্টা করো") }
                return@thread
            }
            val (users, raw) = Root.listUsers()
            val secondary = users.filter { it.id != 0 }
            runOnUiThread {
                when {
                    secondary.isEmpty() -> confirmCreateUser(raw)
                    secondary.size == 1 -> {
                        virtualUserId = secondary[0].id
                        startExistingUser(secondary[0])
                    }
                    else -> {
                        val names = secondary.map { "#${it.id} ${it.name}" }.toTypedArray()
                        AlertDialog.Builder(this)
                            .setTitle("কোন space ব্যবহার করবো?")
                            .setItems(names) { _, which ->
                                virtualUserId = secondary[which].id
                                startExistingUser(secondary[which])
                            }
                            .setNegativeButton("বন্ধ", null)
                            .show()
                    }
                }
            }
        }
    }

    private fun confirmCreateUser(raw: String) {
        AlertDialog.Builder(this)
            .setTitle("Virtual Space বানাবো?")
            .setMessage(
                "Android-এর second user \"XENO2\" বানানো হবে। এটা আসল দ্বিতীয় phone-এর মতো: " +
                "app গুলোর দ্বিতীয় copy, আলাদা data/account, আসল signature — তাই Muse-ও চলার কথা।\n\n" +
                "সতর্কতা: Samsung One UI মাঝে মাঝে second user আটকে দেয়। না হলে Secure Folder ব্যবহার করতে হবে। " +
                "Space-এর data পরে মুছতে চাইলে এই app থেকেই remove করা যাবে।")
            .setPositiveButton("বানাও") { _, _ ->
                busy("Virtual Space বানানো হচ্ছে… একটু সময় লাগতে পারে")
                thread {
                    val (id, out) = Root.createUser("XENO2")
                    runOnUiThread {
                        if (id >= 0) {
                            virtualUserId = id
                            busy("Virtual Space তৈরি! user #$id\nএখন \"সব App\" থেকে Muse বেছে \"Virtual Space-এ install + খোলো\" চাপো।")
                            toast("Virtual Space তৈরি হয়েছে")
                            refreshStatus()
                        } else {
                            busy("Second user বানানো যায়নি (Samsung আটকেছে হতে পারে)।\n$out")
                            AlertDialog.Builder(this)
                                .setTitle("হয়নি")
                                .setMessage("এই phone-এ second user বানানো গেল না। Secure Folder-ই নিশ্চিত উপায় — Guide দেখো।")
                                .setPositiveButton("Guide") { _, _ -> showGuide() }
                                .setNegativeButton("বন্ধ", null)
                                .show()
                        }
                    }
                }
            }
            .setNegativeButton("না", null)
            .show()
    }

    private fun startExistingUser(user: Root.PhoneUser) {
        busy("Virtual Space #${user.id} ${user.name} চালু করা হচ্ছে…")
        thread {
            val (ok, out) = Root.startUser(user.id)
            runOnUiThread {
                busy(if (ok) "Virtual Space চালু: #${user.id} ${user.name}\nApp বেছে \"Virtual Space-এ install + খোলো\" চাপো।"
                     else "Space চালু হয়নি: $out")
                refreshStatus()
            }
        }
    }

    private fun toggleRoot() {
        if (rootMode) {
            rootMode = false
            updateRootBtn(rootBtnField)
            refreshStatus(); toast("Root Mode OFF")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Root Mode চালু করবো?")
            .setMessage(
                "Root দিয়ে এই app Android-এর second user বানাবে/চালাবে আর app সেই space-এ install করে খুলবে। " +
                "অন্য app-এর private/login data copy করা হয় না।\n\n" +
                "KernelSU temporary root restart করলেই চলে যাবে, কিন্তু বানানো Virtual Space phone-এ থেকে যাবে।")
            .setPositiveButton("চালু করো") { _, _ ->
                busy("Root যাচাই হচ্ছে… KernelSU-তে Allow দিও")
                thread {
                    val (ok, out) = Root.checkRoot()
                    runOnUiThread {
                        if (ok) {
                            rootMode = true
                            updateRootBtn(rootBtnField)
                            busy("Root Mode ON ✓")
                            refreshStatus()
                        } else {
                            busy("Root পাওয়া যায়নি: $out")
                            toast("KernelSU-তে Allow দিয়ে আবার চেষ্টা করো")
                        }
                    }
                }
            }
            .setNegativeButton("না", null)
            .show()
    }

    // ---------- Per-app actions ----------
    private fun appOptions(app: AppItem) {
        val pin = pinned()
        val inVirtual = pin.contains(app.pkg)
        val items = mutableListOf<String>()
        items.add("Virtual Space-এ install + খোলো (আলাদা account)")
        items.add(if (inVirtual) "Virtual Space list থেকে সরাও" else "Virtual Space list-এ যোগ করো")
        items.add("Home screen-এ \"${app.label} 2\" shortcut")
        items.add("সাধারণভাবে খোলো")
        if (rootMode && virtualUserId >= 0) items.add("Virtual Space থেকে app সরাও")
        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setMessage(app.pkg)
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    0 -> installAndLaunchInSpace(app)
                    1 -> {
                        val p = pinned()
                        if (inVirtual) p.remove(app.pkg) else p.add(app.pkg)
                        setPinned(p); applyFilter()
                        toast(if (inVirtual) "সরানো হয়েছে" else "Virtual Space-এ যোগ হয়েছে")
                    }
                    2 -> makeShortcut(app)
                    3 -> launchNormal(app)
                    4 -> removeFromSpace(app)
                }
            }
            .show()
    }

    private fun launchNormal(app: AppItem) {
        val intent = packageManager.getLaunchIntentForPackage(app.pkg)
        if (intent != null) startActivity(intent) else toast("App খোলা গেল না")
    }

    private fun installAndLaunchInSpace(app: AppItem) {
        if (!rootMode || virtualUserId < 0) {
            AlertDialog.Builder(this)
                .setTitle("আগে Virtual Space বানাও")
                .setMessage(
                    "আলাদা account-এ চালাতে আসল দ্বিতীয় space লাগবে।\n\n" +
                    "• Root থাকলে: Root Mode ON করে \"Virtual Space বানাও\" চাপো, তারপর এখান থেকে install + খোলো।\n" +
                    "• Root ছাড়া: Secure Folder-এ app যোগ করো (Guide)।")
                .setPositiveButton("Virtual Space বানাও") { _, _ -> setupSpace() }
                .setNeutralButton("Guide") { _, _ -> showGuide() }
                .setNegativeButton("বন্ধ", null)
                .show()
            return
        }
        val uid = virtualUserId
        val component = packageManager.getLaunchIntentForPackage(app.pkg)?.component
        if (component == null) { toast("App-এর launcher পাওয়া গেল না"); return }
        val compStr = component.flattenToString()
        busy("${app.label} Virtual Space #$uid-এ install হচ্ছে…")
        thread {
            val already = Root.isInstalledForUser(uid, app.pkg)
            var note = "আগেই install ছিল"
            if (!already) {
                val (ok, out) = Root.installExisting(uid, app.pkg)
                if (!ok) {
                    runOnUiThread {
                        busy("${app.label} space-এ install হয়নি।\n$out")
                        toast("Install হয়নি — Secure Folder চেষ্টা করো")
                    }
                    return@thread
                }
                note = "install হয়েছে"
            }
            val p = pinned(); p.add(app.pkg); setPinned(p)
            val (launched, out) = Root.launchAsUser(uid, compStr)
            runOnUiThread {
                applyFilter()
                if (launched) {
                    busy("${app.label} Virtual Space-এ খুলছে ($note)। প্রথমবার setup/login আসতে পারে — আলাদা account দিয়ে login করো।")
                } else {
                    busy("${app.label} space-এ $note, কিন্তু খোলা যায়নি।\n$out\n" +
                        "কিছু app অন্য user-এ খুলতে চায় না — তখন space-এ switch করে বা Secure Folder-এ চালাও।")
                }
            }
        }
    }

    private fun removeFromSpace(app: AppItem) {
        val uid = virtualUserId
        AlertDialog.Builder(this)
            .setTitle("Virtual Space থেকে সরাবো?")
            .setMessage("${app.label}-এর দ্বিতীয় copy আর তার data মুছে যাবে। আসল app ঠিক থাকবে।")
            .setPositiveButton("সরাও") { _, _ ->
                thread {
                    val (ok, out) = Root.uninstallForUser(uid, app.pkg)
                    runOnUiThread {
                        if (ok) {
                            val p = pinned(); p.remove(app.pkg); setPinned(p); applyFilter()
                            toast("Virtual Space থেকে সরানো হয়েছে")
                        } else busy("সরানো যায়নি: $out")
                    }
                }
            }
            .setNegativeButton("না", null)
            .show()
    }

    private fun makeShortcut(app: AppItem) {
        try {
            val sm = getSystemService(ShortcutManager::class.java)
            if (sm == null || !sm.isRequestPinShortcutSupported) {
                toast("এই launcher-এ shortcut বানানো যায় না"); return
            }
            val launch = packageManager.getLaunchIntentForPackage(app.pkg)
                ?: run { toast("App খোলা গেল না"); return }
            launch.action = Intent.ACTION_MAIN
            launch.addCategory(Intent.CATEGORY_LAUNCHER)
            val icon = try {
                val d = packageManager.getApplicationIcon(app.pkg)
                val bmp = Bitmap.createBitmap(dp(72), dp(72), Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                d.setBounds(0, 0, canvas.width, canvas.height); d.draw(canvas)
                Icon.createWithBitmap(bmp)
            } catch (e: Exception) { Icon.createWithResource(this, R.mipmap.ic_launcher) }
            val shortcut = ShortcutInfo.Builder(this, "xeno2_" + app.pkg)
                .setShortLabel(app.label + " 2")
                .setLongLabel(app.label + " 2 (XENO Virtual)")
                .setIcon(icon)
                .setIntent(launch)
                .build()
            val ok = sm.requestPinShortcut(shortcut, null)
            toast(if (ok) "Shortcut বানানো হয়েছে। মনে রেখো: shortcut-এ data একই থাকে, আলাদা account না।"
                  else "Shortcut বানানো যায়নি")
        } catch (e: Exception) {
            toast("Shortcut হয়নি: ${e.message}")
        }
    }

    // ---------- Guides / honest note ----------
    private fun showGuide() {
        val items = arrayOf(
            "Secure Folder (সবচেয়ে নিশ্চিত, root ছাড়া)",
            "Dual Messenger (Messenger/WhatsApp জাতীয়)",
            "Work Profile",
            "Root second user (এই app দিয়ে)",
            "Virtual Space মুছে ফেলা (root)"
        )
        AlertDialog.Builder(this)
            .setTitle("Guide")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> guideDialog("Secure Folder",
                        "1) Settings → Biometrics and security → Secure Folder\n" +
                        "2) Samsung account দিয়ে setup করো, PIN/pattern দাও\n" +
                        "3) Secure Folder খুলে + (Add apps) → Muse বেছে Add করো\n" +
                        "4) ওই Muse-এ দ্বিতীয় account দিয়ে login করো\n\n" +
                        "এটা আসল দ্বিতীয় copy, আসল signature — Muse বের করে দেবে না। " +
                        "Secure Folder-এর icon home screen-এ রাখা যায়।",
                        true)
                    1 -> guideDialog("Dual Messenger",
                        "Settings → Advanced features → Dual Messenger\n" +
                        "ওখানে Messenger, WhatsApp, Telegram জাতীয় app-এর দ্বিতীয় copy চালু হয়।\n" +
                        "Muse-এর মতো সব app এখানে আসে না — Muse-এর জন্য Secure Folder।", true)
                    2 -> guideDialog("Work Profile",
                        "Work Profile হলো Android-এর আলাদা profile, Secure Folder-এর মতোই আলাদা data। " +
                        "সাধারণত company/setup app দিয়ে বানাতে হয়, তাই এই হালকা app-এ সেটা রাখা হয়নি। " +
                        "Samsung-এ Secure Folder-ই সহজ পথ।", false)
                    3 -> guideDialog("Root second user",
                        "1) Root Mode ON করো (KernelSU-তে Allow)\n" +
                        "2) \"Virtual Space বানাও / চালু করো\" চাপো — XENO2 user তৈরি হবে\n" +
                        "3) সব App থেকে Muse বেছে \"Virtual Space-এ install + খোলো\"\n" +
                        "4) আলাদা account দিয়ে login করো\n\n" +
                        "Samsung One UI মাঝে মাঝে second user আটকে দেয়। আটকালে Secure Folder ব্যবহার করো। " +
                        "Temporary root restart-এ গেলেও বানানো space থেকে যায়।", false)
                    4 -> confirmRemoveSpace()
                }
            }
            .show()
    }

    private fun guideDialog(title: String, body: String, openSettings: Boolean) {
        val b = AlertDialog.Builder(this).setTitle(title).setMessage(body)
            .setNegativeButton("বন্ধ", null)
        if (openSettings) b.setPositiveButton("Settings খোলো") { _, _ -> openSettingsSafe() }
        b.show()
    }

    private fun openSettingsSafe() {
        val tries = listOf(
            Intent(Settings.ACTION_SECURITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (i in tries) {
            try { startActivity(i); return } catch (e: Exception) {}
        }
        toast("Settings খোলা গেল না, হাতে খোলো")
    }

    private fun confirmRemoveSpace() {
        if (!rootMode || virtualUserId < 0) { toast("Root Virtual Space বানানো নেই"); return }
        val uid = virtualUserId
        AlertDialog.Builder(this)
            .setTitle("Virtual Space মুছবো?")
            .setMessage("user #$uid আর ওই space-এর সব app/data মুছে যাবে। আসল phone ঠিক থাকবে।")
            .setPositiveButton("মুছো") { _, _ ->
                thread {
                    Root.stopUser(uid)
                    val (ok, out) = Root.removeUser(uid)
                    runOnUiThread {
                        if (ok) {
                            virtualUserId = -1
                            busy("Virtual Space মুছে ফেলা হয়েছে।")
                            refreshStatus()
                        } else busy("মোছা যায়নি: $out")
                    }
                }
            }
            .setNegativeButton("না", null)
            .show()
    }

    private fun showHonest() {
        AlertDialog.Builder(this)
            .setTitle("Muse চলবে তো?")
            .setMessage(
                "সৎ কথা: clone করা Muse বের করে দেয়, কারণ Muse নিজের signature/Google login যাচাই করে। " +
                "App-এর ভিতরে পুরো virtual container engine (VirtualApp-জাতীয়) বসালে app ভারী হয় আর তবু Muse আটকাতে পারে — তাই এই হালকা app-এ সেটা নাই।\n\n" +
                "যেটা চলবে: Android-এর আসল দ্বিতীয় space — Secure Folder, বা root থাকলে second user। " +
                "ওখানে Muse আসল signature সহ চলে, দ্বিতীয় account login হয়, data সম্পূর্ণ আলাদা।\n\n" +
                "Shortcut (\"Muse 2\") শুধু একই app আবার খোলে — data/account একই থাকে।")
            .setPositiveButton("বুঝছি", null)
            .show()
    }

    // ---------- Adapter ----------
    inner class AppAdapter : BaseAdapter() {
        override fun getCount() = shownApps.size
        override fun getItem(pos: Int) = shownApps[pos]
        override fun getItemId(pos: Int) = pos.toLong()
        override fun getView(pos: Int, convertView: View?, parent: ViewGroup?): View {
            val app = shownApps[pos]
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(card, 16, Color.parseColor("#1D3A66"))
                setPadding(dp(12), dp(10), dp(12), dp(10))
            }
            val icon = ImageView(this@MainActivity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
                val d = iconCache.getOrPut(app.pkg) {
                    try { packageManager.getApplicationIcon(app.pkg) }
                    catch (e: Exception) { BitmapDrawable(resources, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)) }
                }
                setImageDrawable(d)
            }
            val texts = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(tv(app.label, 16f, Color.WHITE, true))
                addView(tv(app.pkg, 11.5f, muted))
            }
            val badge = tv(if (pinned().contains(app.pkg)) "SPACE" else "›", 12f,
                if (pinned().contains(app.pkg)) gold else muted, true)
            row.addView(icon); row.addView(texts); row.addView(badge)
            return row
        }
    }
}
