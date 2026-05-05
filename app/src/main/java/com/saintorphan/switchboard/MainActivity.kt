package com.saintorphan.switchboard

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var termText: TextView
    private lateinit var termScroll: ScrollView
    private lateinit var servicesContainer: LinearLayout
    private lateinit var emptyHint: TextView
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private lateinit var btnOpenTailscale: Button
    private lateinit var btnRecheck: Button
    private lateinit var logHeader: View
    private lateinit var logChevron: TextView
    private lateinit var logScroll: ScrollView

    private var services: MutableList<Service> = mutableListOf()
    private var templates: List<Template> = emptyList()
    private var settings: Settings = Settings("", "", 22, AuthMode.TAILSCALE, "", "")
    @Volatile private var running = false
    @Volatile private var tailscaleReady = false
    private var logExpanded = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        termText = findViewById(R.id.term_text)
        termScroll = findViewById(R.id.term_scroll)
        servicesContainer = findViewById(R.id.services_container)
        emptyHint = findViewById(R.id.empty_hint)
        banner = findViewById(R.id.banner_tailscale)
        bannerText = findViewById(R.id.banner_text)
        btnOpenTailscale = findViewById(R.id.btn_open_tailscale)
        btnRecheck = findViewById(R.id.btn_recheck)
        logHeader = findViewById(R.id.log_header)
        logChevron = findViewById(R.id.log_chevron)
        logScroll = termScroll

        findViewById<Button>(R.id.btn_settings).setOnClickListener { showSettings() }
        findViewById<Button>(R.id.btn_add).setOnClickListener { showServiceEditor(null) }
        findViewById<Button>(R.id.btn_clear_log).setOnClickListener { termText.text = "" }
        logHeader.setOnClickListener { toggleLog() }

        btnOpenTailscale.setOnClickListener { TailscaleCheck.openTailscale(this) }
        btnRecheck.setOnClickListener { recheckTailscale() }

        templates = Templates.load(this)
        settings = Prefs.loadSettings(this)
        services = Prefs.loadServices(this)
        renderServices()
    }

    override fun onResume() {
        super.onResume()
        recheckTailscale()
    }

    private fun toggleLog() {
        logExpanded = !logExpanded
        logScroll.visibility = if (logExpanded) View.VISIBLE else View.GONE
        logChevron.text = if (logExpanded) "▼" else "▶"
    }

    // ---------- Tailscale gate ----------

    private fun recheckTailscale() {
        if (settings.authMode != AuthMode.TAILSCALE) {
            tailscaleReady = true
            ui.post { banner.visibility = View.GONE }
            return
        }
        Thread {
            val ready = TailscaleCheck.isReady()
            tailscaleReady = ready
            ui.post {
                if (ready) {
                    banner.visibility = View.GONE
                } else {
                    banner.visibility = View.VISIBLE
                    bannerText.text = if (TailscaleCheck.isInstalled(this)) {
                        "Tailscale not connected or signed out."
                    } else {
                        "Tailscale app not installed."
                    }
                }
            }
        }.start()
    }

    private fun gateOk(): Boolean {
        if (settings.authMode == AuthMode.TAILSCALE && !tailscaleReady) {
            Toast.makeText(this, "Tailscale not ready — see banner", Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    // ---------- Services rendering ----------

    private fun renderServices() {
        servicesContainer.removeAllViews()
        if (services.isEmpty()) {
            emptyHint.visibility = View.VISIBLE
        } else {
            emptyHint.visibility = View.GONE
            services.forEach { servicesContainer.addView(buildServiceRow(it)) }
        }
    }

    private fun buildServiceRow(s: Service): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF1F2937.toInt())
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val cardLp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        cardLp.bottomMargin = dp(8)
        card.layoutParams = cardLp

        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val name = TextView(this).apply {
            text = s.displayName
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        name.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(name)
        val menu = Button(this).apply {
            text = "⋮"
            minWidth = dp(40)
            minimumWidth = dp(40)
        }
        menu.setOnClickListener { showServiceMenu(menu, s) }
        titleRow.addView(menu)
        card.addView(titleRow)

        val hostInfoText = when (s.kind) {
            ServiceKind.TRIPLET -> "${s.sshUser}@${s.host}  ·  ${s.os.name.lowercase()}  ·  internal :${s.internalPort}"
            ServiceKind.ONE_SHOT -> "${s.sshUser}@${s.host}  ·  ${s.os.name.lowercase()}  ·  one-shot"
        }
        val hostInfo = TextView(this).apply {
            text = hostInfoText
            setTextColor(0xFF94A3B8.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        }
        card.addView(hostInfo)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(8)
            layoutParams = lp
        }
        when (s.kind) {
            ServiceKind.TRIPLET -> {
                btnRow.addView(makeRowButton("Start") { runServiceCommand(s, "start", s.startCmd) })
                btnRow.addView(makeRowButton("Stop") { runServiceCommand(s, "stop", s.stopCmd) })
                btnRow.addView(makeRowButton("Status") { checkStatus(s) })
            }
            ServiceKind.ONE_SHOT -> {
                btnRow.addView(makeRowButton("Run") { confirmAndRunOneShot(s) })
            }
        }
        card.addView(btnRow)

        return card
    }

    private fun makeRowButton(label: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp.marginStart = dp(2); lp.marginEnd = dp(2)
        b.layoutParams = lp
        b.setOnClickListener { onClick() }
        return b
    }

    private fun confirmAndRunOneShot(s: Service) {
        AlertDialog.Builder(this)
            .setTitle("Run \"${s.displayName}\"?")
            .setMessage(s.startCmd)
            .setPositiveButton("Run") { _, _ -> runServiceCommand(s, "run", s.startCmd) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showServiceMenu(anchor: View, s: Service) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "Edit")
        if (s.kind == ServiceKind.TRIPLET) {
            pm.menu.add(0, 2, 0, "Open URL in browser")
            pm.menu.add(0, 3, 0, "Set up Tailscale Serve")
            pm.menu.add(0, 4, 0, "Tear down Tailscale Serve")
        }
        if (s.logTailCommand.isNotBlank()) {
            pm.menu.add(0, 6, 0,
                if (LogStreamManager.isActive(s.id)) "View live logs (active)" else "Start live log stream")
        }
        pm.menu.add(0, 5, 0, "Delete")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> { showServiceEditor(s); true }
                2 -> { openUrl(s.resolvedStatusUrl()); true }
                3 -> { runServiceCommand(s, "tailscale serve setup", s.tailscaleServeSetupCmd()); true }
                4 -> { runServiceCommand(s, "tailscale serve teardown", s.tailscaleServeTeardownCmd()); true }
                5 -> { confirmDelete(s); true }
                6 -> { openLogStream(s); true }
                else -> false
            }
        }
        pm.show()
    }

    private fun openLogStream(s: Service) {
        if (!gateOk()) return
        if (s.logTailCommand.isBlank()) return
        if (!LogStreamManager.isActive(s.id)) {
            val cfg = LogStreamManager.StreamConfig(
                serviceId = s.id, displayName = s.displayName, command = s.logTailCommand,
                host = s.host, sshUser = s.sshUser, sshPort = s.sshPort, os = s.os,
                authMode = settings.authMode,
                privateKey = settings.privateKey, passphrase = settings.passphrase
            )
            LogStreamManager.start(cfg)
            appendLine("$ [${s.displayName}] live log stream started", COL_CMD)
        }
        val intent = Intent(this, LogsActivity::class.java).apply {
            putExtra(LogsActivity.EXTRA_FOCUS_SERVICE_ID, s.id)
        }
        startActivity(intent)
    }

    private fun confirmDelete(s: Service) {
        AlertDialog.Builder(this)
            .setTitle("Delete \"${s.displayName}\"?")
            .setMessage("Removes this card from the app. Does not stop a running process or undo Tailscale Serve.")
            .setPositiveButton("Delete") { _, _ ->
                services.removeAll { it.id == s.id }
                Prefs.saveServices(this, services)
                LogStreamManager.stop(s.id)
                renderServices()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- Command execution ----------

    private fun runServiceCommand(s: Service, label: String, command: String) {
        if (!gateOk()) return
        if (running) {
            Toast.makeText(this, "Another command is running…", Toast.LENGTH_SHORT).show()
            return
        }
        if (command.isBlank()) {
            Toast.makeText(this, "$label command is empty", Toast.LENGTH_SHORT).show()
            return
        }
        running = true
        appendLine("$ [${s.displayName}] $label", COL_CMD)
        appendLine("connecting to ${s.sshUser}@${s.host}:${s.sshPort} (${s.os.name.lowercase()})…", COL_INFO)

        SshRunner.run(
            host = s.host, port = s.sshPort, user = s.sshUser, os = s.os,
            authMode = settings.authMode,
            privateKey = settings.privateKey, passphrase = settings.passphrase,
            command = command,
            listener = object : SshRunner.Listener {
                override fun onLine(text: String, isErr: Boolean) {
                    appendLine(text, if (isErr) COL_ERR else COL_OUT)
                }
                override fun onDone(exitCode: Int) {
                    if (exitCode == 0) appendLine("✓ exit 0", COL_OK)
                    else appendLine("✗ exit $exitCode", COL_FAIL)
                    running = false
                }
                override fun onFatal(message: String) {
                    appendLine("ERROR: $message", COL_FAIL)
                    running = false
                }
                override fun onAuthUrl(url: String) {
                    appendLine("Tailscale re-auth required. Opening browser…", COL_INFO)
                    openUrl(url)
                }
            }
        )
    }

    private fun checkStatus(s: Service) {
        val url = s.resolvedStatusUrl()
        if (url.isBlank()) {
            Toast.makeText(this, "Status URL is empty", Toast.LENGTH_SHORT).show()
            return
        }
        appendLine("$ [${s.displayName}] status (probe $url)", COL_CMD)
        Thread {
            val ok = probeUrl(url)
            ui.post {
                if (ok) appendLine("✓ ${s.displayName} is responding at $url", COL_OK)
                else appendLine("✗ ${s.displayName} did not respond at $url", COL_FAIL)
            }
        }.start()
    }

    private fun probeUrl(url: String): Boolean = try {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 4000
            readTimeout = 4000
            instanceFollowRedirects = true
            setRequestProperty("Range", "bytes=0-0")
        }
        val code = conn.responseCode
        conn.disconnect()
        code in 200..399
    } catch (_: Exception) { false }

    // ---------- Logging ----------

    private fun appendLine(text: String, color: Int) {
        ui.post {
            val line = SpannableString(text + "\n")
            line.setSpan(ForegroundColorSpan(color), 0, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            termText.append(line)
            termScroll.post { termScroll.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    // ---------- URL handling ----------

    private fun openUrl(url: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage("com.android.chrome")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                val fallback = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(fallback)
            } catch (e2: Exception) {
                appendLine("Could not open browser: ${e2.message}", COL_FAIL)
            }
        }
    }

    // ---------- Settings dialog ----------

    private fun showSettings() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_settings, null)
        val authGroup = view.findViewById<RadioGroup>(R.id.auth_group)
        val authTs = view.findViewById<RadioButton>(R.id.auth_tailscale)
        val authKey = view.findViewById<RadioButton>(R.id.auth_key)
        val keySection = view.findViewById<View>(R.id.key_section)
        val user = view.findViewById<EditText>(R.id.edit_user).apply { setText(settings.defaultUser) }
        val host = view.findViewById<EditText>(R.id.edit_host).apply { setText(settings.defaultHost) }
        val port = view.findViewById<EditText>(R.id.edit_port).apply { setText(settings.defaultPort.toString()) }
        val pkey = view.findViewById<EditText>(R.id.edit_pkey).apply { setText(settings.privateKey) }
        val pass = view.findViewById<EditText>(R.id.edit_pass).apply { setText(settings.passphrase) }

        if (settings.authMode == AuthMode.KEY) {
            authKey.isChecked = true
            keySection.visibility = View.VISIBLE
        } else {
            authTs.isChecked = true
            keySection.visibility = View.GONE
        }
        authGroup.setOnCheckedChangeListener { _, id ->
            keySection.visibility = if (id == R.id.auth_key) View.VISIBLE else View.GONE
        }

        AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(view)
            .setPositiveButton("Save") { d, _ ->
                val mode = if (authKey.isChecked) AuthMode.KEY else AuthMode.TAILSCALE
                settings = Settings(
                    defaultUser = user.text.toString().trim(),
                    defaultHost = host.text.toString().trim(),
                    defaultPort = port.text.toString().toIntOrNull() ?: 22,
                    authMode = mode,
                    privateKey = pkey.text.toString(),
                    passphrase = pass.text.toString()
                )
                Prefs.saveSettings(this, settings)
                d.dismiss()
                recheckTailscale()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- Service editor (add/edit) ----------

    private fun showServiceEditor(existing: Service?) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_service, null)
        val spinner = view.findViewById<Spinner>(R.id.spinner_template)
        val kindGroup = view.findViewById<RadioGroup>(R.id.kind_group)
        val kindTriplet = view.findViewById<RadioButton>(R.id.kind_triplet)
        val kindOneshot = view.findViewById<RadioButton>(R.id.kind_oneshot)
        val tripletSection = view.findViewById<View>(R.id.triplet_section)
        val stopSection = view.findViewById<View>(R.id.stop_section)
        val name = view.findViewById<EditText>(R.id.edit_name)
        val host = view.findViewById<EditText>(R.id.edit_host)
        val user = view.findViewById<EditText>(R.id.edit_user)
        val sshPort = view.findViewById<EditText>(R.id.edit_ssh_port)
        val osLinux = view.findViewById<RadioButton>(R.id.os_linux)
        val osWin = view.findViewById<RadioButton>(R.id.os_windows)
        val osMac = view.findViewById<RadioButton>(R.id.os_macos)
        val internalPort = view.findViewById<EditText>(R.id.edit_internal_port)
        val exposurePort = view.findViewById<EditText>(R.id.edit_exposure_port)
        val statusUrl = view.findViewById<EditText>(R.id.edit_status_url)
        val startCmd = view.findViewById<EditText>(R.id.edit_start)
        val stopCmd = view.findViewById<EditText>(R.id.edit_stop)
        val logTail = view.findViewById<EditText>(R.id.edit_log_tail)

        val templateLabels = mutableListOf("(Custom — fill in below)")
        templateLabels.addAll(templates.map { it.displayName })
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, templateLabels)

        val seed: Service = existing ?: Service(
            id = Prefs.newId(),
            displayName = "",
            host = settings.defaultHost,
            sshUser = settings.defaultUser,
            sshPort = settings.defaultPort,
            os = HostOS.LINUX,
            kind = ServiceKind.TRIPLET,
            startCmd = "", stopCmd = "",
            statusUrl = "", internalPort = 0, exposurePort = 0,
            logTailCommand = ""
        )
        fillEditor(seed, name, host, user, sshPort, osLinux, osWin, osMac,
            internalPort, exposurePort, statusUrl, startCmd, stopCmd, logTail,
            kindTriplet, kindOneshot, tripletSection, stopSection)

        kindGroup.setOnCheckedChangeListener { _, id ->
            val showTriplet = id == R.id.kind_triplet
            tripletSection.visibility = if (showTriplet) View.VISIBLE else View.GONE
            stopSection.visibility = if (showTriplet) View.VISIBLE else View.GONE
        }

        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (pos == 0) return
                val tpl = templates[pos - 1]
                val osPick = when {
                    osWin.isChecked -> HostOS.WINDOWS
                    osMac.isChecked -> HostOS.MACOS
                    else -> HostOS.LINUX
                }
                val svc = tpl.toService(
                    seed.id,
                    host.text.toString().trim().ifBlank { settings.defaultHost },
                    user.text.toString().trim().ifBlank { settings.defaultUser },
                    sshPort.text.toString().toIntOrNull() ?: settings.defaultPort,
                    osPick
                )
                fillEditor(svc, name, host, user, sshPort, osLinux, osWin, osMac,
                    internalPort, exposurePort, statusUrl, startCmd, stopCmd, logTail,
                    kindTriplet, kindOneshot, tripletSection, stopSection)
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        val title = if (existing != null) "Edit card" else "Add card"
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(view)
            .setPositiveButton("Save") { d, _ ->
                val os = when {
                    osWin.isChecked -> HostOS.WINDOWS
                    osMac.isChecked -> HostOS.MACOS
                    else -> HostOS.LINUX
                }
                val kind = if (kindOneshot.isChecked) ServiceKind.ONE_SHOT else ServiceKind.TRIPLET
                val svc = Service(
                    id = seed.id,
                    displayName = name.text.toString().trim().ifEmpty { "Unnamed" },
                    host = host.text.toString().trim(),
                    sshUser = user.text.toString().trim(),
                    sshPort = sshPort.text.toString().toIntOrNull() ?: 22,
                    os = os,
                    kind = kind,
                    startCmd = startCmd.text.toString(),
                    stopCmd = stopCmd.text.toString(),
                    statusUrl = statusUrl.text.toString().trim(),
                    internalPort = internalPort.text.toString().toIntOrNull() ?: 0,
                    exposurePort = exposurePort.text.toString().toIntOrNull() ?: 0,
                    logTailCommand = logTail.text.toString().trim()
                )
                if (existing != null) {
                    val idx = services.indexOfFirst { it.id == existing.id }
                    if (idx >= 0) services[idx] = svc else services.add(svc)
                } else {
                    services.add(svc)
                }
                Prefs.saveServices(this, services)
                renderServices()
                d.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun fillEditor(
        s: Service,
        name: EditText, host: EditText, user: EditText, sshPort: EditText,
        osLinux: RadioButton, osWin: RadioButton, osMac: RadioButton,
        internalPort: EditText, exposurePort: EditText,
        statusUrl: EditText, startCmd: EditText, stopCmd: EditText, logTail: EditText,
        kindTriplet: RadioButton, kindOneshot: RadioButton,
        tripletSection: View, stopSection: View
    ) {
        name.setText(s.displayName)
        host.setText(s.host)
        user.setText(s.sshUser)
        sshPort.setText(s.sshPort.toString())
        when (s.os) {
            HostOS.LINUX -> osLinux.isChecked = true
            HostOS.WINDOWS -> osWin.isChecked = true
            HostOS.MACOS -> osMac.isChecked = true
        }
        when (s.kind) {
            ServiceKind.TRIPLET -> {
                kindTriplet.isChecked = true
                tripletSection.visibility = View.VISIBLE
                stopSection.visibility = View.VISIBLE
            }
            ServiceKind.ONE_SHOT -> {
                kindOneshot.isChecked = true
                tripletSection.visibility = View.GONE
                stopSection.visibility = View.GONE
            }
        }
        internalPort.setText(if (s.internalPort > 0) s.internalPort.toString() else "")
        exposurePort.setText(if (s.exposurePort > 0) s.exposurePort.toString() else "")
        statusUrl.setText(s.statusUrl)
        startCmd.setText(s.startCmd)
        stopCmd.setText(s.stopCmd)
        logTail.setText(s.logTailCommand)
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    companion object {
        const val COL_CMD  = 0xFF7DD3FC.toInt()
        const val COL_OUT  = 0xFFD4D4D8.toInt()
        const val COL_ERR  = 0xFFF87171.toInt()
        const val COL_INFO = 0xFF94A3B8.toInt()
        const val COL_OK   = 0xFF4ADE80.toInt()
        const val COL_FAIL = 0xFFEF4444.toInt()
    }
}
