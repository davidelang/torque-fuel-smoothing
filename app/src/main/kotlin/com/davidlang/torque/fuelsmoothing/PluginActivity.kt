package com.davidlang.torque.fuelsmoothing

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.io.File
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

class PluginActivity : AppCompatActivity() {
    private lateinit var sourceSpinner: Spinner
    private lateinit var customName: TextInputEditText
    private lateinit var tau: TextInputEditText
    private lateinit var skew: TextInputEditText
    private lateinit var lowPct: TextInputEditText
    private lateinit var lowTau: TextInputEditText
    private lateinit var lowNoise: TextInputEditText
    private lateinit var live: TextView
    private lateinit var curveSummary: TextView
    private lateinit var tankEstLine: TextView
    private lateinit var autoTune: SwitchCompat
    private lateinit var fitChart: FitChart
    private lateinit var extrasCol: LinearLayout
    private lateinit var addBtn: MaterialButton
    private lateinit var showNotice: MaterialCheckBox
    private lateinit var pidNameLine: TextView
    private lateinit var pidIdLine: TextView
    private lateinit var pidEqLine: TextView
    private var importTank = 1
    private val exportZip = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null || !editProfileExists()) return@registerForActivityResult
        val stage = File(cacheDir, "curve-export")
        stage.deleteRecursively()
        val profileDir = ProfileStore.profileDir(filesDir, editProfileId)
        ProfileStore.DataLock.lock()
        try {
            Curve.exportVehicle(profileDir, stage, PluginService.exportOpenCaps())
        } finally {
            ProfileStore.DataLock.unlock()
        }
        contentResolver.openOutputStream(uri)?.use { Curve.zip(stage, it) }
        stage.deleteRecursively()
    }
    private val importDoc = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || !editProfileExists()) return@registerForActivityResult
        val text = contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return@registerForActivityResult
        val curve = Curve.parse(text)
        if (curve == null) {
            MaterialAlertDialogBuilder(this).setMessage(S("That file is not a usable curve.")).setPositiveButton(S("OK"), null).show()
            return@registerForActivityResult
        }
        val vehicle = ProfileStore.profileField(filesDir, editProfileId, "name")
        val source = if (importTank <= 1) FuelDetect.load(filesDir, editProfileId).first
            else FixFuelPrefs.load(this, editProfileId, migrateLegacy = false).extra(importTank)?.sourceId
        val warn = Curve.importWarning(curve, vehicle, source)
        val body = StringBuilder()
        body.append(S("Kind %1\$s", curve.kind)).append('\n')
        body.append(S("Usable %1\$s", galText(curve.usableGal))).append('\n')
        body.append(S("Max %1\$.0f%%", Curve.maxPercent(curve))).append('\n')
        body.append(S("Above 100%% %1\$s", galText(curve.aboveMaxReliableGal))).append('\n')
        body.append(S("Reserve %1\$s", galText(curve.reserveGal))).append('\n')
        body.append(S("Low-smooth trigger %1\$s", curve.lowSmoothTriggerIn?.let { S("%1\$.0f%%", it) } ?: S("not set")))
        if (warn != null) body.append('\n').append(S("Different from this vehicle: %1\$s", warn))
        MaterialAlertDialogBuilder(this)
            .setTitle(S("Import"))
            .setMessage(body.toString())
            .setPositiveButton(S("Import")) { _, _ ->
                Curve.load(ProfileStore.tankDir(filesDir, editProfileId, importTank), curve)
                loadIntoForm()
            }
            .setNegativeButton(S("Cancel"), null)
            .show()
    }
    private val overrideCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri == null) return@registerForActivityResult
        val id = pidTorqueId() ?: return@registerForActivityResult
        contentResolver.openOutputStream(uri)?.use { it.write(Curve.overrideCsv(id).toByteArray(Charsets.UTF_8)) }
    }
    private lateinit var activeSpinner: Spinner
    private lateinit var selectPid: TextInputEditText
    private lateinit var profileNameView: TextView
    private lateinit var profileName: TextInputEditText
    private lateinit var settingsProfile: Spinner
    private var editProfileId = ""
    private var profileChoices: List<Pair<String, String>> = emptyList()
    private val editorPrefs by lazy { getSharedPreferences("profile_editor", MODE_PRIVATE) }
    /** Pending vehicle decision: a red banner that stays until answered, plus a popup on every visit. */
    private lateinit var identityBanner: MaterialCardView
    private lateinit var identityBannerCol: LinearLayout
    private var identityBannerKey = ""
    private var identityShownKey = ""
    private var identityDialog: androidx.appcompat.app.AlertDialog? = null
    private val identityHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val identityTick = object : Runnable {
        override fun run() {
            refreshIdentityPending()
            identityHandler.postDelayed(this, 2000L)
        }
    }

    private fun editProfileExists(): Boolean =
        editProfileId in ProfileStore.profileIds(filesDir)

    private fun editingRecordingProfile(): Boolean =
        editProfileExists() && editProfileId == ProfileStore.activeId(filesDir)

    private fun refreshProfileChoices() {
        val profiles = ProfileStore.profileIds(filesDir)
        if (editProfileId !in profiles) {
            editProfileId = profiles.firstOrNull { it == ProfileStore.activeId(filesDir) }
                ?: profiles.firstOrNull().orEmpty()
            editorPrefs.edit().putString("profileId", editProfileId).apply()
            currentFocus?.clearFocus()
            odoMiles.setText("")
        }
        val choices = profiles.map { id -> id to (ProfileStore.profileField(filesDir, id, "name") ?: id) }
        if (choices == profileChoices && settingsProfile.adapter != null) return
        profileChoices = choices
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
            choices.map { "${it.second} (${it.first})" })
        settingsProfile.onItemSelectedListener = null
        settingsProfile.adapter = adapter
        settingsProfile.isEnabled = choices.isNotEmpty()
        settingsProfile.setSelection(choices.indexOfFirst { it.first == editProfileId }.coerceAtLeast(0))
        settingsProfile.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (loading || parent?.adapter !== adapter) return
                val next = choices.getOrNull(position)?.first ?: return
                if (next == editProfileId) return
                if (editProfileExists() && !persist()) {
                    settingsProfile.setSelection(choices.indexOfFirst { it.first == editProfileId })
                    return
                }
                currentFocus?.clearFocus()
                editProfileId = next
                editorPrefs.edit().putString("profileId", next).apply()
                odoMiles.setText("")
                loadIntoForm()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
    }
    private lateinit var vehicleMake: TextInputEditText
    private lateinit var detectBtn: MaterialButton
    private lateinit var confirmBtn: MaterialButton
    private lateinit var odoMiles: TextInputEditText
    private lateinit var gapText: TextView
    private lateinit var tipButton: MaterialButton
    private lateinit var tipChoices: LinearLayout
    private lateinit var thanksView: TextView
    private var billing: BillingClient? = null
    private val extraCards = mutableListOf<ExtraCard>()
    private val watch = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
            if (!loading) persist()
        }
    }
    private val spinListen = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
            if (!loading) persist()
        }
        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }
    private var loading = true
    private var loadedSourceId = FuelDetect.NONE
    private val loadedExtraSource = HashMap<Int, String>()
    private val sourceChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            loading = true
            loadIntoForm()
            loading = false
        }
    }
    private val sourceListen = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
            if (loading || !editProfileExists() || parent?.selectedItemPosition != position) return
            val src = FuelSources.catalog.getOrNull(position)?.id ?: return
            if (src == loadedSourceId) return
            FuelDetect.store(filesDir, editProfileId, src, src != FuelDetect.NONE)
            loadedSourceId = src
            PluginService.notifySourceChanged(this@PluginActivity)
            confirmBtn.visibility = View.GONE
        }
        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)
        AppStrings.install(this)
        editProfileId = savedInstanceState?.getString("editProfileId")
            ?: editorPrefs.getString("profileId", null)
            ?: ProfileStore.activeId(filesDir)
        val pad = PAD
        val scroll = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(pad, pad, pad, pad)

        // Top: title + Help/About, then a compact status; settings follow immediately (explanations behind (i)).
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = android.view.Gravity.CENTER_VERTICAL
        val title = TextView(this)
        title.text = S("Fuel Smoothing for Torque")
        title.textSize = 20f
        title.primary()
        title.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        head.addView(title)
        head.addView(smallButton(S("Help")) { showPage(S("Help"), helpPage) })
        head.addView(smallButton(S("About")) { showPage(S("About"), aboutPage) })
        col.addView(head)

        identityBanner = errorCard()
        identityBanner.setContentPadding(pad / 2, pad / 2, pad / 2, pad / 2)
        identityBannerCol = LinearLayout(this)
        identityBannerCol.orientation = LinearLayout.VERTICAL
        identityBanner.addView(identityBannerCol)
        identityBanner.visibility = View.GONE
        col.addView(identityBanner)

        statusLine = TextView(this)
        statusLine.textSize = 13f
        statusLine.primary()
        statusLine.maxLines = 2
        statusLine.ellipsize = android.text.TextUtils.TruncateAt.END
        col.addView(statusLine)

        if (!torqueInstalled()) {
            val need = TextView(this)
            need.text = S("Requires Torque Pro (paid). Torque Lite does not support plugins.")
            need.textSize = 14f
            need.primary()
            col.addView(need)
            col.addView(smallButton(S("Get Torque Pro")) {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=org.prowl.torque")))
            })
        }

        // Help page (shown in a dialog).
        helpPage = LinearLayout(this)
        helpPage.orientation = LinearLayout.VERTICAL
        val help = TextView(this)
        help.text = S("Quick start\n 1. Install Torque Pro (the paid version; Torque Lite does not support plugins) and pair your OBD-II adapter.\n 2. Enable this plugin in Torque → Settings → Plugins.\n 3. Allow notifications, and set battery use to Unrestricted so Torque can start this plugin in the background.\n 4. In Torque, select the vehicle profile for the car you are driving. Data is kept per Torque profile and checked against the vehicle's VIN/ECU identity.\n 5. On a new profile the fuel source is detected when you connect; if asked, compare it with your dash gauge and tap Confirm. Confirm is on the setup page and in the notification. You can also pick it below.\n 6. One curve drives the gauge. Auto-tune lets a new publishable Kalman fit replace that curve. Load linear curve replaces it and turns Auto-tune off. Tank Est is a display of size, not the gauge.\n 7. In Torque, add gauges for [FuelSmooth] Smoothed Fuel Level, [FuelSmooth] Corrected, and [FuelSmooth] Tank Est. The plugin does not publish remaining fuel or DTE, and it does not write 012F. Use the 012F card to save a custom PID that reads Corrected.\n 8. Fuel is counted only while the engine runs. The plugin runs only while Torque is connected to the ECU.\n 9. Keep driving and filling up. If the plugin cannot tell which vehicle this is, it asks in a notification and on this page; choose what to do with that drive.\n 10. All data stays on this phone. No GPS or location is recorded. Export copies this vehicle's files for you to share.")
        help.textSize = 14f
        help.primary()
        helpPage.addView(help)
        val manual = actionButton(S("Full manual (online)")) {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(S("https://fuel-smoothing.lang.hm/manual/")))) }
        }
        helpPage.addView(manual)

        // About page (shown in a dialog): version, privacy, feedback, tip.
        aboutPage = LinearLayout(this)
        aboutPage.orientation = LinearLayout.VERTICAL
        val about = TextView(this)
        about.text = S("%1\$s\nVersion %2\$s (%3\$s)\nA plugin for Torque Pro. Not affiliated with Torque or Ian Hawkins.\nAll data stays on this phone; no GPS or location is recorded.\n\nLicense\nCopyright David Lang. All rights reserved.", S("Fuel Smoothing for Torque"), versionName(), versionCode()) + "\n\n" + S("Open source libraries\nThis app uses the libraries below. Their licenses are separate from the copyright above.\n\nGoogle Play Billing (com.android.billingclient:billing and billing-ktx 8.0.0)\nAndroid Software Development Kit License\nhttps://developer.android.com/studio/terms.html\n\nAndroidX activity 1.2.3, core 1.2.0, fragment 1.1.0, lifecycle 2.0.0 and 2.3.1, savedstate 1.1.0, versionedparcelable 1.1.0, arch.core 2.1.0, customview 1.0.0, loader 1.0.0, tracing 1.0.0, viewpager 1.0.0\nApache License 2.0\nhttps://www.apache.org/licenses/LICENSE-2.0\n\nkotlinx-coroutines-core 1.6.0\nApache License 2.0\nhttps://www.apache.org/licenses/LICENSE-2.0\n\nKotlin standard library\nApache License 2.0\nhttps://www.apache.org/licenses/LICENSE-2.0\n\nGoogle Play services (com.google.android.gms), required by Play Billing\nAndroid Software Development Kit License\nhttps://developer.android.com/studio/terms.html")
        about.textSize = 14f
        about.primary()
        aboutPage.addView(about)
        val privacy = actionButton(S("Privacy")) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(S("https://fuel-smoothing.lang.hm/privacy/"))))
        }
        aboutPage.addView(privacy)
        val feedback = actionButton(S("Send feedback")) { sendFeedback() }
        aboutPage.addView(feedback)
        tipButton = actionButton(S("Tip")) { onTipClicked() }
        aboutPage.addView(tipButton)
        tipChoices = LinearLayout(this)
        tipChoices.orientation = LinearLayout.VERTICAL
        aboutPage.addView(tipChoices)
        thanksView = TextView(this)
        thanksView.textSize = 14f
        thanksView.primary()
        aboutPage.addView(thanksView)
        // Google Play Billing connects only when the user taps Tip, or to finish a recorded tip (no network use otherwise).
        TipReconciler.run(this, "app start")

        // ---- Settings ----
        col.addView(label(S("Edit profile (recording follows Torque)")))
        settingsProfile = Spinner(this)
        col.addView(settingsProfile)
        profileNameView = TextView(this)   // kept for refreshProfile; the name is in the status line
        col.addView(info(S("Profile name"), S("The name of this vehicle profile. Each Torque vehicle profile gets its own plugin profile, data and learned maps.")))
        profileName = edit(InputType.TYPE_CLASS_TEXT)
        addField(col, profileName)
        col.addView(info(S("Make"), S("Vehicle make (e.g. Ford). Used only to choose which brand-specific fuel PIDs detection may try.")))
        vehicleMake = edit(InputType.TYPE_CLASS_TEXT)
        addField(col, vehicleMake)
        col.addView(smallButton(S("Export")) {
            if (!editProfileExists()) return@smallButton
            exportZip.launch("fuel-smoothing-${editProfileId}.zip")
        })

        col.addView(info(S("Fuel source"), S("Where the raw fuel level comes from. Detect (needs the ECU connected) tries the candidates read-only and asks you to confirm unless two sources agree. Confirm is on the setup page and in the notification. None = detect on the next connect.")))
        val srcRow = LinearLayout(this)
        srcRow.orientation = LinearLayout.HORIZONTAL
        sourceSpinner = Spinner(this)
        sourceSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, FuelSources.labels())
        sourceSpinner.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        srcRow.addView(sourceSpinner)
        detectBtn = smallButton(S("Detect")) {
            if (!editingRecordingProfile()) return@smallButton
            val i = Intent(this, PluginService::class.java).setAction(PluginService.ACTION_DETECT)
                .putExtra(PluginService.EXTRA_TARGET, editProfileId)
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            } catch (t: Throwable) {
                FsLog.w(TAG, "detect start ignored: ${t.javaClass.simpleName} ${t.message}")
            }
        }
        srcRow.addView(detectBtn)
        confirmBtn = smallButton(S("Confirm")) {
            if (!editingRecordingProfile()) return@smallButton
            val i = Intent(this, PluginService::class.java)
                .setAction(PluginService.ACTION_CONFIRM_SOURCE)
                .putExtra(PluginService.EXTRA_TARGET, editProfileId)
                .putExtra(PluginService.EXTRA_SOURCE, loadedSourceId)
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            } catch (t: Throwable) {
                FsLog.w(TAG, "confirm start ignored: ${t.javaClass.simpleName} ${t.message}")
            }
        }
        confirmBtn.visibility = View.GONE
        srcRow.addView(confirmBtn)
        col.addView(srcRow)

        col.addView(info(S("Custom long name"), S("Only for the source \"Torque extra PID by long name\": the exact long name of the Torque PID that reports the level.")))
        customName = edit(InputType.TYPE_CLASS_TEXT)
        addField(col, customName)

        val learned = surfaceCard()
        val learnedCol = LinearLayout(this)
        learnedCol.orientation = LinearLayout.VERTICAL
        learned.addView(learnedCol)
        learnedCol.addView(info(S("Curve"), S("One curve maps the smoothed level to the gauge. Auto-tune replaces it only while the switch is on and only with a newly saved publishable Kalman fit. Load linear curve or Import replaces it and turns Auto-tune off.")))
        curveSummary = TextView(this)
        curveSummary.textSize = 14f
        curveSummary.primary()
        learnedCol.addView(curveSummary)
        autoTune = SwitchCompat(this)
        autoTune.text = S("Auto-tune")
        learnedCol.addView(autoTune)
        tankEstLine = TextView(this)
        tankEstLine.textSize = 14f
        tankEstLine.primary()
        learnedCol.addView(tankEstLine)
        fitChart = FitChart(this)
        learnedCol.addView(fitChart)
        val curveRow = LinearLayout(this)
        curveRow.orientation = LinearLayout.HORIZONTAL
        curveRow.addView(smallButton(S("Load linear curve")) {
            if (!editProfileExists()) return@smallButton
            Curve.loadLinear(ProfileStore.tankDir(filesDir, editProfileId, 1))
            loadIntoForm()
        })
        curveRow.addView(smallButton(S("Import")) {
            if (!editProfileExists()) return@smallButton
            importTank = 1
            importDoc.launch(arrayOf("application/json", "text/plain", "*/*"))
        })
        learnedCol.addView(curveRow)
        col.addView(learned)

        col.addView(info(S("Torque Fuel Level (012F)"), S("This plugin does not write 012F. Save a one-row custom PID whose equation is the Corrected value, then import that file in Torque.")))
        pidNameLine = TextView(this)
        pidNameLine.textSize = 14f
        pidNameLine.primary()
        col.addView(pidNameLine)
        pidIdLine = TextView(this)
        pidIdLine.textSize = 14f
        pidIdLine.primary()
        col.addView(pidIdLine)
        pidEqLine = TextView(this)
        pidEqLine.textSize = 14f
        pidEqLine.primary()
        col.addView(pidEqLine)
        col.addView(smallButton(S("Save 012F override")) {
            if (pidTorqueId() == null) return@smallButton
            overrideCsv.launch("fuelsmooth-corrected.csv")
        })

        showNotice = MaterialCheckBox(this)
        showNotice.text = S("Show fuel level in notification")
        showNotice.primary()
        col.addView(showNotice)

        // Identity is read once per connection; this is the only way to re-check, gather identity data, or change it.
        col.addView(smallButton(S("Check / change / detect vehicle")) {
            val i = Intent(this, PluginService::class.java).setAction(PluginService.ACTION_VEHICLE_CHECK)
            try {
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            } catch (t: Throwable) {
                FsLog.w(TAG, "vehicle check start ignored: ${t.javaClass.simpleName} ${t.message}")
            }
        })

        col.addView(info(S("Smoothing τ seconds"), S("Time constant of the smoothing filter (0 = no smoothing).")))
        tau = edit(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        addField(col, tau)
        col.addView(info(S("Max skew %/s"), S("Largest change per second the smoothed level may follow; slosh beyond this is ignored.")))
        skew = edit(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        addField(col, skew)
        col.addView(info(S("Low-range smoothing below %"), S("Below this level the smoothed level follows only steady-driving readings, more slowly where the gauge is noisy (0 = off).")))
        lowPct = edit(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        addField(col, lowPct)
        col.addView(info(S("Low-range τ seconds"), S("Time constant of the smoothed level in the low range.")))
        lowTau = edit(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        addField(col, lowTau)
        col.addView(info(S("Low-range noise multiplier"), S("Extra smoothing in noisy gauge bands (0 = none, 1 = default, higher = stronger).")))
        lowNoise = edit(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        addField(col, lowNoise)

        col.addView(info(S("Odometer miles"), S("Optional: enter the odometer reading and Save pin to anchor distance for this profile.")))
        val odoRow = LinearLayout(this)
        odoRow.orientation = LinearLayout.HORIZONTAL
        odoMiles = edit(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val odoBox = fieldHost(odoMiles)
        odoBox.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        odoRow.addView(odoBox)
        odoRow.addView(smallButton(S("Save pin")) {
            if (!editProfileExists()) return@smallButton
            val miles = odoMiles.text.toString().toDoubleOrNull() ?: return@smallButton
            val id = editProfileId
            ProfileStore.addPin(filesDir, id, miles, System.currentTimeMillis())
        })
        col.addView(odoRow)

        col.addView(info(S("Additional tanks"), S("Add additional tanks as needed (stock tank 1 always stays). Do not switch senders onto the PCM FLI pin (false fill). Each extra tank needs its own Torque extra PID (MCU Mode 22, unique name — not 012F or Ford 16C1). Select-PID value is the 1-based tank id. Gal/hr is charged only to the active tank.")))
        extrasCol = LinearLayout(this)
        extrasCol.orientation = LinearLayout.VERTICAL
        col.addView(extrasCol)
        addBtn = actionButton(S("Add additional tank")) { addExtra() }
        col.addView(addBtn)
        col.addView(info(S("Active tank"), S("Which tank the fuel burn (gal/hr) is charged to. From PID: a Torque PID chooses it (1-based tank id).")))
        activeSpinner = Spinner(this)
        col.addView(activeSpinner)
        col.addView(info(S("Select-PID long name"), S("Only when Active tank = From PID: the long name of the Torque PID whose value is the tank id.")))
        selectPid = edit(InputType.TYPE_CLASS_TEXT)
        addField(col, selectPid)

        val verbose = MaterialCheckBox(this)
        verbose.text = S("Verbose logging (debug; per-second log lines)")
        verbose.primary()
        verbose.isChecked = FixFuelPrefs.prefs(this).getBoolean(FsLog.KEY_VERBOSE, false)
        verbose.setOnCheckedChangeListener { _, on ->
            FixFuelPrefs.prefs(this).edit().putBoolean(FsLog.KEY_VERBOSE, on).apply()
            FsLog.verbose = on
        }
        col.addView(verbose)

        // Short-term diagnostic only (off by default). Never logs position.
        val sensorLog = MaterialCheckBox(this)
        sensorLog.text = S("Log phone sensors (diagnostic): accelerometer, GPS heading, speed and height change; never position")
        sensorLog.primary()
        sensorLog.isChecked = FixFuelPrefs.prefs(this).getBoolean(SensorLog.KEY, false)
        sensorLog.setOnCheckedChangeListener { _, on ->
            FixFuelPrefs.prefs(this).edit().putBoolean(SensorLog.KEY, on).apply()
        }
        col.addView(sensorLog)

        // Low-range data mode: on by default, logs the next LowRange.TANKS near-empty tanks per vehicle, then stops.
        val lowMode = MaterialCheckBox(this)
        val left = if (editProfileExists()) {
            runCatching { LowRange.load(ProfileStore.profileDir(filesDir, editProfileId)).tanksLeft }.getOrNull() ?: LowRange.TANKS
        } else LowRange.TANKS
        lowMode.text = if (left > 0) {
            S("Low-range data mode (extra logging near empty): %1\$d of %2\$d tanks left", left, LowRange.TANKS)
        } else {
            S("Low-range data mode: finished (%1\$d tanks logged)", LowRange.TANKS)
        }
        lowMode.primary()
        lowMode.isChecked = FixFuelPrefs.prefs(this).getBoolean(LowRange.KEY_MODE, true)
        lowMode.setOnCheckedChangeListener { _, on ->
            FixFuelPrefs.prefs(this).edit().putBoolean(LowRange.KEY_MODE, on).apply()
        }
        col.addView(lowMode)

        // Details (below the settings).
        col.addView(label(S("Details")))
        live = TextView(this)
        live.textSize = 13f
        live.primary()
        col.addView(live)
        gapText = TextView(this)
        gapText.textSize = 12f
        gapText.primary()
        col.addView(gapText)

        customName.addTextChangedListener(watch)
        tau.addTextChangedListener(watch)
        skew.addTextChangedListener(watch)
        lowPct.addTextChangedListener(watch)
        lowTau.addTextChangedListener(watch)
        lowNoise.addTextChangedListener(watch)
        selectPid.addTextChangedListener(watch)
        profileName.addTextChangedListener(watch)
        vehicleMake.addTextChangedListener(watch)
        sourceSpinner.onItemSelectedListener = sourceListen
        activeSpinner.onItemSelectedListener = spinListen
        showNotice.setOnCheckedChangeListener { _, _ -> if (!loading) persist() }
        autoTune.setOnCheckedChangeListener { _, on -> onAutoTune(1, autoTune, on) }

        scroll.addView(col)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            col.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom)
            insets
        }
        setContentView(scroll)
        ViewCompat.requestApplyInsets(scroll)
        loadIntoForm()
        loading = false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("editProfileId", editProfileId)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        identityShownKey = "" // a pending decision pops up again on every return to this page
        identityHandler.removeCallbacks(identityTick)
        identityHandler.post(identityTick)
        if (::detectBtn.isInitialized) {
            loading = true
            loadIntoForm()
            loading = false
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(PluginService.ACTION_SOURCE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(sourceChanged, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(sourceChanged, filter)
        }
        requestGrants()
        loading = true
        loadIntoForm()
        loading = false
        val start = Intent(this, PluginService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(start)
            } else {
                startService(start)
            }
        } catch (t: Throwable) {
            FsLog.w(TAG, "start FGS ignored: ${t.javaClass.simpleName} ${t.message}")
        }
    }

    override fun onPause() {
        identityHandler.removeCallbacks(identityTick)
        identityDialog?.dismiss()
        identityDialog = null
        persist()
        super.onPause()
    }

    override fun onStop() {
        unregisterReceiver(sourceChanged)
        super.onStop()
    }

    private fun loadIntoForm() {
        val prior = loading
        loading = true
        try {
            loadForm()
        } finally {
            loading = prior
        }
    }

    private fun loadForm() {
        refreshProfileChoices()
        val c = FixFuelPrefs.load(this, editProfileId, migrateLegacy = false)
        loadedSourceId = c.sourceId
        sourceSpinner.setSelection(FuelSources.indexOf(c.sourceId))
        confirmBtn.visibility = if (c.sourceId != FuelDetect.NONE && !c.sourceConfirmed) View.VISIBLE else View.GONE
        if (customName.text.toString() != c.customName && !customName.isFocused) customName.setText(c.customName)
        setIfBlankOrInit(tau, c.tauSec.toString())
        setIfBlankOrInit(skew, c.skewPctPerSec.toString())
        setIfBlankOrInit(lowPct, c.lowRangePct.toString())
        setIfBlankOrInit(lowTau, c.lowTauSec.toString())
        setIfBlankOrInit(lowNoise, c.lowNoiseMult.toString())
        showStoredInvalid(c)
        refreshSizes()
        refreshPidCard()
        val st = if (editingRecordingProfile()) c.sourceStatus else ""
        val lv = if (editingRecordingProfile()) FixFuelPrefs.live(this) else ""
        live.text = listOf(st, lv).filter { it.isNotBlank() }.joinToString("\n")
        syncExtraCards(c.extras)
        refreshActiveSpinner(c.activeTank)
        if (selectPid.text.toString() != c.selectPidName && !selectPid.isFocused) selectPid.setText(c.selectPidName)
        showNotice.isChecked = c.showFuelNotification
        refreshAddBtn()
        refreshProfile()
        refreshStatus(c)
    }

    private fun refreshProfile() {
        val id = editProfileId
        val name = ProfileStore.profileField(filesDir, id, "name") ?: S("Vehicle 1")
        profileNameView.text = name
        if (!profileName.isFocused && profileName.text.toString() != name) profileName.setText(name)
        val make = ProfileStore.profileField(filesDir, id, "make") ?: ""
        if (!vehicleMake.isFocused && vehicleMake.text.toString() != make) vehicleMake.setText(make)
        detectBtn.isEnabled = PluginService.ecuConnected && editingRecordingProfile()
        confirmBtn.isEnabled = editingRecordingProfile()
        val notice = File(filesDir, "profile-notice.txt")
        gapText.text = if (editingRecordingProfile() && notice.isFile) notice.readText() else ""
    }

    private fun syncExtraCards(extras: List<ExtraTank>) {
        val want = extras.sortedBy { it.id }.map { it.id }
        val have = extraCards.map { it.id }
        if (want != have) {
            extrasCol.removeAllViews()
            extraCards.clear()
            for (t in extras.sortedBy { it.id }) extraCards.add(buildCard(t))
        } else {
            extras.sortedBy { it.id }.forEachIndexed { i, t -> bindCard(extraCards[i], t) }
        }
    }

    private fun buildCard(t: ExtraTank): ExtraCard {
        val cardView = surfaceCard()
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = android.view.Gravity.CENTER_VERTICAL
        val title = TextView(this)
        title.text = S("Tank %1\$d", t.id)
        title.textSize = 16f
        title.primary()
        title.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        val remove = actionButton(S("Remove")) { }
        head.addView(title)
        head.addView(remove)
        root.addView(head)
        root.addView(label(S("Tank %1\$d fuel source", t.id)))
        val source = Spinner(this)
        source.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, FuelSources.labels())
        root.addView(source)
        root.addView(label(S("Tank %1\$d custom long name (e.g. [FuelSmooth] Tank%1\$d Level)", t.id)))
        val name = edit(InputType.TYPE_CLASS_TEXT)
        addField(root, name)
        val summary = TextView(this)
        summary.textSize = 14f
        summary.primary()
        root.addView(summary)
        val tune = SwitchCompat(this)
        tune.text = S("Auto-tune")
        root.addView(tune)
        val est = TextView(this)
        est.textSize = 14f
        est.primary()
        root.addView(est)
        val chart = FitChart(this)
        root.addView(chart)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(smallButton(S("Load linear curve")) {
            if (!editProfileExists()) return@smallButton
            Curve.loadLinear(ProfileStore.tankDir(filesDir, editProfileId, t.id))
            loadIntoForm()
        })
        row.addView(smallButton(S("Import")) {
            if (!editProfileExists()) return@smallButton
            importTank = t.id
            importDoc.launch(arrayOf("application/json", "text/plain", "*/*"))
        })
        root.addView(row)
        cardView.addView(root)
        val card = ExtraCard(t.id, cardView, source, name, summary, tune, est, chart)
        tune.setOnCheckedChangeListener { _, on -> onAutoTune(card.id, tune, on) }
        bindCard(card, t)
        name.addTextChangedListener(watch)
        source.onItemSelectedListener = extraSourceListen(card)
        remove.setOnClickListener { removeExtra(card) }
        extrasCol.addView(cardView)
        return card
    }

    private fun extraSourceListen(card: ExtraCard) = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
            if (loading) return
            val src = FuelSources.catalog.getOrNull(position)?.id ?: return
            val old = loadedExtraSource[card.id]
            if (src == old) return
            val oldReal = !old.isNullOrBlank() && old != FuelDetect.NONE
            val newReal = src.isNotBlank() && src != FuelDetect.NONE
            if (oldReal && newReal && editProfileExists()) {
                Curve.loadLinear(ProfileStore.tankDir(filesDir, editProfileId, card.id))
            }
            FixFuelPrefs.setExtraSourceId(this@PluginActivity, card.id, src)
            loadedExtraSource[card.id] = src
        }
        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }

    private fun bindCard(card: ExtraCard, t: ExtraTank) {
        loadedExtraSource[card.id] = t.sourceId
        card.source.setSelection(FuelSources.indexOf(t.sourceId))
        if (card.customName.text.toString() != t.customName && !card.customName.isFocused) card.customName.setText(t.customName)
        paintCurve(card.id, card.summary, card.tune, card.est, card.chart)
    }

    private fun addExtra() {
        if (!canAddExtra()) return
        val id = FixFuelPrefs.nextExtraId(extraCards.map { ExtraTank(id = it.id) })
        FixFuelPrefs.setExtraSourceId(this, id, FixFuelPrefs.DEFAULT_SOURCE_T2)
        if (extraCards.none { it.id == id }) {
            loading = true
            try {
                extraCards.add(buildCard(ExtraTank(id = id, sourceId = FixFuelPrefs.DEFAULT_SOURCE_T2)))
            } finally {
                loading = false
            }
        }
        refreshAddBtn()
        refreshActiveSpinner(id.toString())
        persist()
    }

    private fun canAddExtra(): Boolean {
        if (1 + extraCards.size >= FixFuelPrefs.MAX_TANKS) return false
        val id = FixFuelPrefs.nextExtraId(extraCards.map { ExtraTank(id = it.id) })
        return id in 2..FixFuelPrefs.MAX_TANKS
    }

    private fun removeExtra(card: ExtraCard) {
        extrasCol.removeView(card.root)
        extraCards.removeAll { it.id == card.id }
        loadedExtraSource.remove(card.id)
        FixFuelPrefs.removeExtraTank(this, card.id)
        val keep = if (activeTankFromSpinner() == card.id.toString()) FixFuelPrefs.ACTIVE_TANK1 else activeTankFromSpinner()
        refreshAddBtn()
        refreshActiveSpinner(keep)
        persist()
    }

    private fun refreshAddBtn() {
        addBtn.visibility = if (canAddExtra()) View.VISIBLE else View.GONE
    }

    private fun refreshActiveSpinner(selected: String) {
        val labels = activeLabels()
        activeSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
        val idx = when {
            selected == FixFuelPrefs.ACTIVE_FROM_PID -> labels.lastIndex
            selected == FixFuelPrefs.ACTIVE_TANK1 -> 0
            else -> {
                val id = selected.toIntOrNull()
                val extras = extraCards.sortedBy { it.id }
                val i = extras.indexOfFirst { it.id == id }
                if (i >= 0) i + 1 else 0
            }
        }
        activeSpinner.setSelection(idx.coerceIn(0, labels.lastIndex))
        activeSpinner.onItemSelectedListener = spinListen
    }

    private fun activeLabels(): Array<String> {
        val names = mutableListOf(S("Tank %1\$d", 1))
        extraCards.sortedBy { it.id }.forEach { names.add(S("Tank %1\$d", it.id)) }
        names.add(S("From PID"))
        return names.toTypedArray()
    }

    private fun activeTankFromSpinner(): String {
        val labels = activeLabels()
        val pos = activeSpinner.selectedItemPosition
        return when {
            pos < 0 || pos >= labels.size -> FixFuelPrefs.ACTIVE_TANK1
            pos == labels.lastIndex -> FixFuelPrefs.ACTIVE_FROM_PID
            pos == 0 -> FixFuelPrefs.ACTIVE_TANK1
            else -> extraCards.sortedBy { it.id }.getOrNull(pos - 1)?.id?.toString() ?: FixFuelPrefs.ACTIVE_TANK1
        }
    }

    private fun extrasFromCards(): List<ExtraTank> {
        val prev = FixFuelPrefs.load(this, editProfileId, migrateLegacy = false).extras.associateBy { it.id }
        return extraCards.sortedBy { it.id }.map { card ->
            val old = prev[card.id]
            ExtraTank(
                id = card.id,
                sourceId = old?.sourceId ?: FixFuelPrefs.DEFAULT_SOURCE_T2,
                customName = card.customName.text.toString().trim(),
                tankGal = old?.tankGal, // legacy stored value, kept untouched; nothing reads it
                sourceStatus = old?.sourceStatus ?: "",
            )
        }
    }

    private fun setIfBlankOrInit(e: EditText, v: String) {
        if (!e.isFocused && (e.text.isNullOrBlank() || e.tag == null)) {
            e.setText(v)
            e.tag = "inited"
        }
    }

    /** Outlined field error (M3 colorError) when invalid; clears it when valid. Returns ok. */
    private fun markField(e: EditText, ok: Boolean, msg: String): Boolean {
        val box = fieldHost(e)
        if (ok) {
            box.error = null
            box.isErrorEnabled = false
        } else {
            box.isErrorEnabled = true
            box.error = msg
        }
        return ok
    }

    /** Range-checks the numeric settings; invalid fields are shown in red and nothing is saved. */
    private fun formValid(): Boolean {
        var ok = true
        ok = markField(tau, FixFuelPrefs.tauOk(tau.text.toString().trim().toDoubleOrNull()),
            S("0 to %1\$s s", oneDecimal(FixFuelPrefs.MAX_TAU))) && ok
        ok = markField(skew, FixFuelPrefs.skewOk(skew.text.toString().trim().toDoubleOrNull()),
            S("above 0, at most %1\$s %%/s", oneDecimal(FixFuelPrefs.MAX_SKEW))) && ok
        ok = markField(lowPct, FixFuelPrefs.lowPctOk(lowPct.text.toString().trim().toDoubleOrNull()),
            S("0 to %1\$s %%", oneDecimal(FixFuelPrefs.MAX_LOW_PCT))) && ok
        ok = markField(lowTau, FixFuelPrefs.lowTauOk(lowTau.text.toString().trim().toDoubleOrNull()),
            S("0 to %1\$s s", oneDecimal(FixFuelPrefs.MAX_TAU))) && ok
        ok = markField(lowNoise, FixFuelPrefs.lowNoiseOk(lowNoise.text.toString().trim().toDoubleOrNull()),
            S("0 to %1\$s", oneDecimal(FixFuelPrefs.MAX_LOW_NOISE))) && ok
        return ok
    }

    /** Stored values that load() flagged: show the raw text in red so the user can fix it. */
    private fun showStoredInvalid(c: FixFuelConfig) {
        fun show(key: String, e: EditText) {
            val raw = c.invalid[key] ?: return
            if (!e.isFocused && e.text.toString() != raw) e.setText(raw)
            markField(e, false, S("stored value out of range"))
        }
        show(FixFuelPrefs.KEY_TAU, tau)
        show(FixFuelPrefs.KEY_SKEW, skew)
        show(FixFuelPrefs.KEY_LOW_PCT, lowPct)
        show(FixFuelPrefs.KEY_LOW_TAU, lowTau)
        show(FixFuelPrefs.KEY_LOW_NOISE, lowNoise)
    }

    private fun persist(): Boolean {
        if (loading || !editProfileExists()) return false
        if (!formValid()) {
            FsLog.i(TAG, "settings not saved: out-of-range field(s) shown in red")
            return false
        }
        FixFuelPrefs.save(
            this,
            customName = customName.text.toString().trim(),
            tauSec = tau.text.toString().trim().toDouble(),
            skewPctPerSec = skew.text.toString().trim().toDouble(),
            extras = extrasFromCards(),
            activeTank = activeTankFromSpinner(),
            selectPidName = selectPid.text.toString().trim(),
            showFuelNotification = showNotice.isChecked,
            profileId = editProfileId,
            lowRangePct = lowPct.text.toString().trim().toDouble(),
            lowTauSec = lowTau.text.toString().trim().toDouble(),
            lowNoiseMult = lowNoise.text.toString().trim().toDouble(),
        )
        val id = editProfileId
        ProfileStore.setProfileField(filesDir, id, "name", profileName.text.toString().trim().ifBlank { S("Vehicle 1") })
        val make = vehicleMake.text.toString().trim()
        ProfileStore.setProfileField(filesDir, id, "make", if (make.isEmpty()) null else make)
        profileNameView.text = ProfileStore.profileField(filesDir, id, "name") ?: S("Vehicle 1")
        return true
    }

    private lateinit var statusLine: TextView
    private lateinit var helpPage: LinearLayout
    private lateinit var aboutPage: LinearLayout

    private fun refreshIdentityPending() {
        Unassigned.adoptOrphans(filesDir, skip = PluginService.instance?.liveQuarantineDir())
        val live = IdentityPending.read(filesDir)
        val held = Unassigned.list(filesDir)
        if (live == null && held.isEmpty()) {
            identityBanner.visibility = View.GONE
            identityBannerKey = ""
            identityDialog?.dismiss()
            identityDialog = null
            return
        }
        val key = (live?.t?.toString() ?: "") + ":" + held.joinToString(",") { "${it.id}:${it.endedMs}" }
        if (identityBannerKey != key) {
            identityBannerKey = key
            identityBannerCol.removeAllViews()
            if (live != null) identityBannerCol.addView(decisionBlock(live.title, live.text, live.choices.map { it.label to { answerIdentity(it.target) } }))
            for (e in held) {
                val actions = ArrayList<Pair<String, () -> Unit>>()
                val choices = if (e.choices.isNotEmpty()) e.choices else defaultUnassignedChoices()
                for (c in choices) actions.add(c.label to { answerUnassigned(e.id, c.target) })
                actions.add(S("Discard this drive") to { confirmDiscardUnassigned(e.id) })
                identityBannerCol.addView(decisionBlock(e.title.ifBlank { S("Unassigned drive") }, e.text, actions))
            }
        }
        identityBanner.visibility = View.VISIBLE
        if (identityShownKey != key) {
            identityShownKey = key
            if (live != null) showIdentityDialog(live)
            else held.firstOrNull()?.let { showUnassignedDialog(it) }
        }
    }

    private fun defaultUnassignedChoices(): List<Unassigned.Choice> {
        val ids = ProfileStore.profileIds(filesDir)
        val choices = ids.map { Unassigned.Choice(it, S("Use %1\$s", ProfileStore.profileField(filesDir, it, "name") ?: it)) }
        return choices + Unassigned.Choice(PluginService.NEW_PROFILE, S("none, it's new"))
    }

    private fun decisionBlock(title: String, bodyText: String, actions: List<Pair<String, () -> Unit>>): LinearLayout {
        val block = LinearLayout(this)
        block.orientation = LinearLayout.VERTICAL
        val onError = MaterialColors.getColor(block, com.google.android.material.R.attr.colorOnErrorContainer)
        val head = TextView(this)
        head.text = S("Vehicle decision pending: %1\$s", title)
        head.textSize = 18f
        head.setTextColor(onError)
        head.setTypeface(head.typeface, android.graphics.Typeface.BOLD)
        block.addView(head)
        val body = TextView(this)
        body.text = bodyText
        body.setTextColor(onError)
        block.addView(body)
        val row = LinearLayout(this)
        row.orientation = if (actions.size > 2) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        for ((label, click) in actions) row.addView(smallButton(label, click))
        block.addView(row)
        return block
    }

    private fun showIdentityDialog(p: IdentityPending.Pending) {
        identityDialog?.dismiss()
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(PAD, PAD / 2, PAD, 0)
        val text = TextView(this)
        text.text = p.text
        text.textSize = 16f
        text.primary()
        body.addView(text)
        val scroll = android.widget.ScrollView(this)
        scroll.addView(body)
        val dialog = MaterialAlertDialogBuilder(this).setTitle(p.title).setView(scroll).setCancelable(false)
            .setNegativeButton(S("Decide later"), null).create()
        for (c in p.choices) body.addView(smallButton(c.label) { dialog.dismiss(); answerIdentity(c.target) })
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
        identityDialog = dialog
    }

    private fun showUnassignedDialog(e: Unassigned.Entry) {
        identityDialog?.dismiss()
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(PAD, PAD / 2, PAD, 0)
        val text = TextView(this)
        text.text = e.text.ifBlank {
            S("This drive is kept unassigned and is not used for learning until you assign it to a vehicle.")
        }
        text.textSize = 16f
        text.primary()
        body.addView(text)
        val scroll = android.widget.ScrollView(this)
        scroll.addView(body)
        val title = e.title.ifBlank { S("Unassigned drive") }
        val dialog = MaterialAlertDialogBuilder(this).setTitle(title).setView(scroll).setCancelable(false)
            .setNegativeButton(S("Decide later"), null).create()
        val choices = if (e.choices.isNotEmpty()) e.choices else defaultUnassignedChoices()
        for (c in choices) body.addView(smallButton(c.label) { dialog.dismiss(); answerUnassigned(e.id, c.target) })
        body.addView(smallButton(S("Discard this drive")) { dialog.dismiss(); confirmDiscardUnassigned(e.id) })
        dialog.setCanceledOnTouchOutside(false)
        dialog.show()
        identityDialog = dialog
    }

    private fun answerIdentity(target: String) {
        startPluginAction(Intent(this, PluginService::class.java).setAction(PluginService.ACTION_Q_CONFIRM)
            .putExtra(PluginService.EXTRA_TARGET, target), "identity answer")
    }

    private fun answerUnassigned(id: String, target: String) {
        startPluginAction(Intent(this, PluginService::class.java).setAction(PluginService.ACTION_UNASSIGNED_ASSIGN)
            .putExtra(PluginService.EXTRA_UNASSIGNED_ID, id).putExtra(PluginService.EXTRA_TARGET, target), "unassigned assign")
    }

    private fun confirmDiscardUnassigned(id: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(S("Discard this drive"))
            .setMessage(S("Discard this unassigned drive? It will not be used for learning."))
            .setNegativeButton(S("Decide later"), null)
            .setPositiveButton(S("Discard this drive")) { _, _ ->
                startPluginAction(Intent(this, PluginService::class.java).setAction(PluginService.ACTION_UNASSIGNED_DISCARD)
                    .putExtra(PluginService.EXTRA_UNASSIGNED_ID, id), "unassigned discard")
            }
            .show()
    }

    private fun startPluginAction(i: Intent, what: String) {
        try {
            startService(i)
        } catch (t: Throwable) {
            FsLog.w(TAG, "$what ignored: ${t.javaClass.simpleName} ${t.message}")
        }
    }

    private fun smallButton(text: String, onClick: () -> Unit): MaterialButton {
        val b = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        b.text = text
        b.isAllCaps = false
        b.minWidth = 0
        b.minimumWidth = 0
        b.insetTop = 0
        b.insetBottom = 0
        b.setPadding(24, 0, 24, 0)
        b.setOnClickListener { onClick() }
        return b
    }

    private fun actionButton(text: String, onClick: () -> Unit): MaterialButton {
        val b = MaterialButton(this)
        b.text = text
        b.isAllCaps = false
        b.setOnClickListener { onClick() }
        return b
    }

    private fun surfaceCard(): MaterialCardView {
        val d = resources.displayMetrics.density
        val card = MaterialCardView(this)
        card.radius = 12f * d
        card.cardElevation = d
        val inset = (16f * d).toInt()
        card.setContentPadding(inset, inset, inset, inset)
        card.setCardBackgroundColor(
            MaterialColors.getColor(card, com.google.android.material.R.attr.colorSurfaceContainer),
        )
        card.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = (8f * d).toInt()
            bottomMargin = (8f * d).toInt()
        }
        return card
    }

    private fun errorCard(): MaterialCardView {
        val card = surfaceCard()
        card.cardElevation = 0f
        card.setCardBackgroundColor(
            MaterialColors.getColor(card, com.google.android.material.R.attr.colorErrorContainer),
        )
        return card
    }

    /** Label with a small (i) button that explains the option in a dialog. */
    private fun info(text: String, explanation: String): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = android.view.Gravity.CENTER_VERTICAL
        val l = label(text)
        l.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        row.addView(l)
        val i = TextView(this)
        i.text = "ⓘ"
        i.textSize = 18f
        i.primary()
        i.setPadding(24, 16, 8, 0)
        i.contentDescription = S("About %1\$s", text)
        i.setOnClickListener {
            val body = TextView(this)
            body.text = explanation
            body.textSize = 14f
            body.primary()
            body.setPadding(PAD, PAD / 2, PAD, 0)
            MaterialAlertDialogBuilder(this).setTitle(text).setView(body).setPositiveButton(S("OK"), null).show()
        }
        row.addView(i)
        return row
    }

    /** Help/About sub-page in a scrolling dialog (the page view is reused). */
    private fun showPage(title: String, page: LinearLayout) {
        (page.parent as? android.view.ViewGroup)?.removeView(page)
        val sv = ScrollView(this)
        page.setPadding(PAD, PAD / 2, PAD, 0)
        sv.addView(page)
        MaterialAlertDialogBuilder(this).setTitle(title).setView(sv).setPositiveButton(S("Close"), null)
            .setOnDismissListener { sv.removeView(page) }.show()
    }

    /** One or two lines: profile, source. */
    private fun refreshStatus(c: FixFuelConfig) {
        if (!::statusLine.isInitialized) return
        val id = editProfileId
        val name = ProfileStore.profileField(filesDir, id, "name") ?: S("Vehicle 1")
        val src = S(FuelSources.byId(c.sourceId).label) + if (c.sourceConfirmed) "" else S("(unconfirmed)")
        statusLine.text = "$name · $src" + if (PluginService.ecuConnected && editingRecordingProfile()) S("· ECU connected") else ""
    }

    private fun label(s: String): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = 13f
        t.primary()
        t.setPadding(0, 12, 0, 0)
        return t
    }

    private fun textPrimary(): Int =
        MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, android.graphics.Color.BLACK)

    private fun TextView.primary(): TextView {
        setTextColor(textPrimary())
        return this
    }

    private fun activityLocale(): Locale =
        if (Build.VERSION.SDK_INT >= 24) resources.configuration.locales[0]
        else @Suppress("DEPRECATION") resources.configuration.locale

    private fun oneDecimal(v: Double): String = String.format(activityLocale(), "%.1f", v)

    private fun edit(input: Int): TextInputEditText {
        val box = TextInputLayout(this, null, com.google.android.material.R.attr.textInputOutlinedStyle)
        box.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        )
        box.isHintEnabled = false
        val e = TextInputEditText(box.context)
        e.inputType = input
        e.setSingleLine()
        box.addView(
            e,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        return e
    }

    /** Material 1.13 parents the field in an inner FrameLayout, not on the TextInputLayout. */
    private fun fieldHost(e: EditText): TextInputLayout {
        var p = e.parent
        while (p is View && p !is TextInputLayout) p = p.parent
        return p as TextInputLayout
    }

    private fun addField(parent: LinearLayout, field: EditText) {
        parent.addView(fieldHost(field))
    }

    private fun requestGrants() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            }
        }
        if (Build.VERSION.SDK_INT < 31) return
        val pm = getSystemService(PowerManager::class.java)
        val ignoring = pm != null && pm.isIgnoringBatteryOptimizations(packageName)
        if (ignoring) return
        val prefs = getSharedPreferences("fordfuel_grants", MODE_PRIVATE)
        if (prefs.getBoolean("battery_asked", false)) return
        prefs.edit().putBoolean("battery_asked", true).apply()
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (t: Throwable) {
            FsLog.w(TAG, "battery list intent ignored: ${t.javaClass.simpleName} ${t.message}")
        }
    }

    private fun torqueInstalled(): Boolean {
        return runCatching { packageManager.getPackageInfo("org.prowl.torque", 0) }.isSuccess
    }

    @Suppress("DEPRECATION")
    private fun versionName(): String {
        return packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    }

    @Suppress("DEPRECATION")
    private fun versionCode(): String {
        val info = packageManager.getPackageInfo(packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toString() else info.versionCode.toString()
    }

    private fun sendFeedback() {
        val body = "App version: ${versionName()}\nAndroid version: ${Build.VERSION.RELEASE}\nDevice model: ${Build.MANUFACTURER} ${Build.MODEL}\n"
        val uri = Uri.parse(
            "mailto:david+fuelsmoothing@lang.hm?subject=" +
                Uri.encode(S("Fuel Smoothing for Torque")) +
                "&body=" +
                Uri.encode(body),
        )
        try {
            startActivity(Intent(Intent.ACTION_SENDTO, uri))
        } catch (t: Throwable) {
            FsLog.w(TAG, "feedback intent ignored: ${t.javaClass.simpleName} ${t.message}")
        }
    }

    private fun connectBilling() {
        val client = BillingClient.newBuilder(this)
            .setListener { result, purchases ->
                when (result.responseCode) {
                    BillingClient.BillingResponseCode.OK -> purchases?.forEach {
                        // Persist first, then acknowledge/consume while still connected.
                        TipStore.note(this, it)
                        finishTip(it)
                    }
                    BillingClient.BillingResponseCode.USER_CANCELED -> TipStore.clear(this)
                    else -> Unit
                }
            }
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder().enableOneTimeProducts().build(),
            )
            .build()
        billing = client
        try {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        queryTips(client)
                        queryOwned(client)
                    } else {
                        runOnUiThread { tipButton.text = S("Tips are on the Play Store version") }
                    }
                }

                override fun onBillingServiceDisconnected() {}
            })
        } catch (t: Throwable) {
            FsLog.w(TAG, "billing start ignored: ${t.javaClass.simpleName} ${t.message}")
            tipButton.text = S("Tips are on the Play Store version")
        }
    }

    private fun onTipClicked() {
        val client = billing
        if (client == null) {
            connectBilling() // queries tips and owned purchases once connected
            return
        }
        if (!client.isReady) {
            tipButton.text = S("Tips are on the Play Store version")
            return
        }
        queryTips(client)
    }

    private fun queryTips(client: BillingClient) {
        val products = TIP_IDS.map { id ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(id)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder().setProductList(products).build()
        client.queryProductDetailsAsync(params) { result, queryResult ->
            val details = queryResult.productDetailsList
            runOnUiThread {
                if (result.responseCode != BillingClient.BillingResponseCode.OK || details.isEmpty()) {
                    tipButton.text = S("Tips are on the Play Store version")
                } else {
                    showTipProducts(details)
                }
            }
        }
    }

    private fun queryOwned(client: BillingClient) {
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()
        client.queryPurchasesAsync(params) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                purchases.forEach { finishTip(it) }
            }
        }
    }

    private fun showTipProducts(details: List<ProductDetails>) {
        tipChoices.removeAllViews()
        for (detailsItem in details) {
            val b = actionButton(detailsItem.name.ifBlank { detailsItem.productId }) { launchTip(detailsItem) }
            tipChoices.addView(b)
        }
    }

    private fun launchTip(details: ProductDetails) {
        val client = billing ?: return
        val offer = details.oneTimePurchaseOfferDetailsList?.firstOrNull()?.offerToken
            ?: details.oneTimePurchaseOfferDetails?.offerToken
        val productBuilder = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
        if (!offer.isNullOrBlank()) productBuilder.setOfferToken(offer)
        val product = productBuilder.build()
        val flow = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(product))
            .build()
        TipStore.put(this, TipRules.Record(TipRules.State.STARTED, System.currentTimeMillis()))
        client.launchBillingFlow(this, flow)
    }

    private fun finishTip(purchase: Purchase) {
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return
        val client = billing ?: return
        val token = purchase.purchaseToken
        val consume = {
            val params = ConsumeParams.newBuilder().setPurchaseToken(token).build()
            client.consumeAsync(params) { result, _ ->
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    TipStore.clear(this)
                    runOnUiThread { thanksView.text = S("Thanks") }
                }
            }
        }
        if (purchase.isAcknowledged) {
            consume()
            return
        }
        val ack = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build()
        client.acknowledgePurchase(ack) { consume() }
    }

    override fun onDestroy() {
        billing?.endConnection()
        billing = null
        super.onDestroy()
    }

    private fun refreshSizes() {
        if (!::curveSummary.isInitialized || !editProfileExists()) return
        paintCurve(1, curveSummary, autoTune, tankEstLine, fitChart)
    }

    private fun paintCurve(tank: Int, summary: TextView, tune: SwitchCompat, estView: TextView, chart: FitChart) {
        val dir = ProfileStore.tankDir(filesDir, editProfileId, tank)
        val curve = Curve.read(dir)
        summary.text = S("%1\$s · %2\$s", kindLabel(curve.kind), curve.version.ifBlank { S("none") })
        val est = Curve.readEst(dir)
        val gal = galText(est.gal)
        estView.text = S("Tank Est %1\$s (%2\$s)", gal, methodLabel(est.method))
        val extra = buildString {
            curve.aboveMaxReliableGal?.let { append('\n').append(S("Above 100%% %1\$s", galText(it))) }
            curve.reserveGal?.let { append('\n').append(S("Reserve %1\$s", galText(it))) }
            curve.lowSmoothTriggerIn?.let { append('\n').append(S("Low-smooth trigger %1\$.0f%%", it)) }
        }
        if (extra.isNotEmpty()) estView.append(extra)
        val was = loading
        loading = true
        tune.isChecked = Curve.autoTuneOn(dir)
        loading = was
        chart.setLinearity(Curve.readLinearity(dir))
    }

    private fun onAutoTune(tank: Int, tune: SwitchCompat, on: Boolean) {
        if (loading || !editProfileExists()) return
        val dir = ProfileStore.tankDir(filesDir, editProfileId, tank)
        if (!on) {
            Curve.setAutoTune(dir, false)
            return
        }
        val kind = Curve.read(dir).kind
        if (kind != Curve.KIND_EXTERNAL) {
            Curve.setAutoTune(dir, true)
            return
        }
        MaterialAlertDialogBuilder(this)
            .setMessage(S("The next publishable Kalman fit can replace the loaded curve."))
            .setPositiveButton(S("OK")) { _, _ -> Curve.setAutoTune(dir, true) }
            .setNegativeButton(S("Cancel")) { _, _ ->
                loading = true
                tune.isChecked = false
                loading = false
            }
            .setOnCancelListener {
                loading = true
                tune.isChecked = false
                loading = false
            }
            .show()
    }

    private fun kindLabel(kind: String): String = when (kind) {
        Curve.KIND_IDENTITY -> S("Linear")
        Curve.KIND_KALMAN -> S("Kalman")
        Curve.KIND_EXTERNAL -> S("Imported")
        else -> kind
    }

    private fun methodLabel(method: String): String = when (method) {
        "curve" -> S("curve")
        "kalman" -> S("kalman")
        "linear" -> S("linear")
        "entered" -> S("saved tank size")
        else -> S("none")
    }

    private fun galText(gal: Double?): String {
        if (gal == null || !gal.isFinite() || gal <= 0.0) return S("not set")
        return S("%1\$.1f gal", gal)
    }

    private fun pidTorqueId(): String? {
        val f = File(filesDir, Curve.CORRECTED_PID_FILE)
        val id = if (f.isFile) f.readText().trim() else ""
        return id.ifBlank { null }
    }

    private fun refreshPidCard() {
        if (!::pidIdLine.isInitialized || !::pidNameLine.isInitialized) return
        pidNameLine.text = S("[FuelSmooth] Corrected")
        val id = pidTorqueId()
        pidIdLine.text = if (id == null) S("Corrected Torque id unknown") else S("Corrected Torque id %1\$s", id)
        pidEqLine.text = if (id == null) S("Equation unknown until Torque lists the Corrected PID") else S("Equation [%1\$s]", id)
    }

    /**
     * Gauge percent on X. Gallon error is the left scale, at each hard chain's gauge midpoint.
     * Curve and Kalman are mapped percent minus that gauge percent, on the right scale.
     * A missing sample is a gap, not zero. The two scales share the zero line and nothing else.
     */
    private inner class FitChart(context: Context) : View(context) {
        private val curveY = FloatArray(101)
        private val kalmanY = FloatArray(101)
        private val errorPts = ArrayList<Pair<Double, Double>>()
        private var gal = AxisScale(-1.0, 1.0, 1.0)
        private var pct = AxisScale(-1.0, 1.0, 1.0)
        private val d = resources.displayMetrics.density
        private val line = Array(3) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f * d
            }
        }
        private val zero = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * d
        }
        private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f * d
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f * d }
        private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f * d }

        init {
            line[0].color = 0xFF1565C0.toInt()
            line[1].color = 0xFF2E7D32.toInt()
            line[2].color = 0xFFE65100.toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

        fun setLinearity(view: LinearityView?) {
            var pctPeak = 0.0
            for (x in 0..100) {
                val c = Curve.chartSample(view?.curve, x)
                if (c.isFinite()) {
                    val r = c - x
                    curveY[x] = r.toFloat()
                    pctPeak = max(pctPeak, abs(r))
                } else {
                    curveY[x] = Float.NaN
                }
                val k = Curve.chartSample(view?.kalman, x)
                if (k.isFinite()) {
                    val r = k - x
                    kalmanY[x] = r.toFloat()
                    pctPeak = max(pctPeak, abs(r))
                } else {
                    kalmanY[x] = Float.NaN
                }
            }
            errorPts.clear()
            var galPeak = 0.0
            val pts = view?.points
            if (pts != null) {
                for ((level, diff) in pts) {
                    if (!level.isFinite() || !diff.isFinite()) continue
                    errorPts.add(level to diff)
                    galPeak = max(galPeak, abs(diff))
                }
            }
            pct = fitScale(pctPeak)
            gal = fitScale(galPeak)
            requestLayout()
            invalidate()
        }

        /** Symmetric about 0, so a gallon and a percent point share one zero line. */
        private fun fitScale(peak: Double): AxisScale {
            if (peak < 1e-9) return AxisScale(-1.0, 1.0, 1.0)
            val pad = peak * 1.05
            val step = chooseStep(-pad, pad)
            val hi = ceil(pad / step - 1e-9) * step
            if (hi <= 0.0) return AxisScale(-1.0, 1.0, 1.0)
            return AxisScale(-hi, hi, step)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val m = margins()
            val h = m.top + plotHeight() + m.bottom
            setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), ceil(h.toDouble()).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            val m = margins()
            val plotL = m.left
            val plotT = m.top
            val plotR = width - m.right
            val plotB = height - m.bottom
            fun px(x: Double): Float =
                (plotL.toDouble() + (plotR - plotL).toDouble() * (x / 100.0)).toFloat()
            fun py(scale: AxisScale, y: Double): Float {
                val span = (scale.hi - scale.lo).takeIf { it > 0.0 } ?: 1.0
                return (plotT + (plotB - plotT) * ((scale.hi - y) / span)).toFloat()
            }
            fun drawResidual(ys: FloatArray, paint: Paint) {
                for (x in 0 until 100) {
                    val y0 = ys[x]
                    val y1 = ys[x + 1]
                    if (y0.isFinite() && y1.isFinite()) {
                        canvas.drawLine(px(x.toDouble()), py(pct, y0.toDouble()), px(x + 1.0), py(pct, y1.toDouble()), paint)
                    }
                }
                val tick = 3f * d
                for (x in 0..100) {
                    val y = ys[x]
                    if (!y.isFinite()) continue
                    val left = x > 0 && ys[x - 1].isFinite()
                    val right = x < 100 && ys[x + 1].isFinite()
                    if (left || right) continue
                    val cx = px(x.toDouble())
                    val cy = py(pct, y.toDouble())
                    canvas.drawLine(cx - tick, cy, cx + tick, cy, paint)
                }
            }
            labelPaint.color = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant)
            titlePaint.color = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface)
            zero.color = labelPaint.color
            grid.color = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant)
            for (x in X_TICKS) canvas.drawLine(px(x.toDouble()), plotT, px(x.toDouble()), plotB, grid)
            for (y in yTicks(gal)) canvas.drawLine(plotL, py(gal, y), plotR, py(gal, y), grid)
            canvas.drawLine(plotL, py(gal, 0.0), plotR, py(gal, 0.0), zero)
            drawResidual(curveY, line[0])
            drawResidual(kalmanY, line[1])
            val errTick = 3f * d
            for ((x, y) in errorPts) {
                val cx = px(x)
                val cy = py(gal, y)
                canvas.drawLine(cx - errTick, cy, cx + errTick, cy, line[2])
            }
            val half = lineHeight(labelPaint) / 2f
            val gap = 4f * d
            labelPaint.textAlign = Paint.Align.RIGHT
            for (y in yTicks(gal)) {
                val base = py(gal, y) - (labelPaint.ascent() + labelPaint.descent()) / 2f
                canvas.drawText(yLabel(y, gal.step), plotL - gap, base, labelPaint)
            }
            labelPaint.textAlign = Paint.Align.LEFT
            for (y in yTicks(pct)) {
                val base = py(pct, y) - (labelPaint.ascent() + labelPaint.descent()) / 2f
                canvas.drawText(yLabel(y, pct.step), plotR + gap, base, labelPaint)
            }
            labelPaint.textAlign = Paint.Align.CENTER
            for (x in X_TICKS) {
                canvas.drawText(xLabel(x), px(x.toDouble()), plotB + half - labelPaint.ascent(), labelPaint)
            }
            titlePaint.textAlign = Paint.Align.CENTER
            val xTitle = S("Smoothed %")
            canvas.drawText(xTitle, (plotL + plotR) / 2f, plotB + half + lineHeight(labelPaint) - titlePaint.ascent(), titlePaint)
            val yTitle = S("Error gal")
            val tw = titlePaint.measureText(yTitle)
            val cx = lineHeight(titlePaint) / 2f
            val cy = (plotT + plotB) / 2f
            titlePaint.textAlign = Paint.Align.LEFT
            canvas.save()
            canvas.rotate(-90f, cx, cy)
            canvas.drawText(yTitle, cx - tw / 2f, cy - (titlePaint.ascent() + titlePaint.descent()) / 2f, titlePaint)
            canvas.restore()
            val rTitle = S("Percent points")
            val rtw = titlePaint.measureText(rTitle)
            val rcx = width - lineHeight(titlePaint) / 2f
            canvas.save()
            canvas.rotate(90f, rcx, cy)
            canvas.drawText(rTitle, rcx - rtw / 2f, cy - (titlePaint.ascent() + titlePaint.descent()) / 2f, titlePaint)
            canvas.restore()
            val names = arrayOf(
                S("Curve"),
                S("Kalman"),
                S("Error"),
            )
            val sample = 14f * d
            var lx = plotL
            val legendBase = -labelPaint.ascent()
            val legendMid = lineHeight(labelPaint) / 2f
            labelPaint.textAlign = Paint.Align.LEFT
            for (i in names.indices) {
                canvas.drawLine(lx, legendMid, lx + sample, legendMid, line[i])
                canvas.drawText(names[i], lx + sample + gap, legendBase, labelPaint)
                lx += sample + gap + labelPaint.measureText(names[i]) + 12f * d
            }
        }

        private fun plotHeight(): Float {
            val base = 150f * d
            return max(base, max(titlePaint.measureText(S("Error gal")), titlePaint.measureText(S("Percent points"))))
        }

        private fun margins(): Box {
            val gap = 4f * d
            var galW = 0f
            for (y in yTicks(gal)) galW = max(galW, labelPaint.measureText(yLabel(y, gal.step)))
            var pctW = 0f
            for (y in yTicks(pct)) pctW = max(pctW, labelPaint.measureText(yLabel(y, pct.step)))
            val half = lineHeight(labelPaint) / 2f
            val left = galW + gap + lineHeight(titlePaint)
            val xHalf = labelPaint.measureText(xLabel(100)) / 2f
            val right = max(xHalf, gap + pctW) + gap + lineHeight(titlePaint)
            val top = lineHeight(labelPaint) + half
            val bottom = half + lineHeight(labelPaint) + lineHeight(titlePaint)
            return Box(left, top, right, bottom)
        }

        private fun yTicks(scale: AxisScale): List<Double> {
            if (scale.step <= 0.0) return listOf(0.0)
            val start = ceil(scale.lo / scale.step - 1e-9) * scale.step
            val out = ArrayList<Double>()
            var y = start
            var guard = 0
            while (y <= scale.hi + scale.step * 1e-6 && guard++ < 16) {
                out.add(y)
                y += scale.step
            }
            if (out.isEmpty()) return listOf(0.0)
            return out
        }

        private fun yLabel(v: Double, step: Double): String {
            val dec = decimals(step)
            val eps = 0.5 * 10.0.pow(-dec)
            val shown = if (abs(v) < eps) 0.0 else v
            val body = formatNum(abs(shown), dec)
            return when {
                shown > eps -> "+$body"
                shown < -eps -> "${DecimalFormatSymbols.getInstance(activityLocale()).minusSign}$body"
                else -> body
            }
        }

        private fun xLabel(x: Int): String = formatNum(x.toDouble(), 0)

        private fun formatNum(v: Double, dec: Int): String {
            val fmt = java.text.DecimalFormat()
            fmt.decimalFormatSymbols = DecimalFormatSymbols.getInstance(activityLocale())
            fmt.isGroupingUsed = false
            fmt.minimumFractionDigits = dec
            fmt.maximumFractionDigits = dec
            return fmt.format(v)
        }

        private fun decimals(step: Double): Int {
            if (step >= 1.0 - 1e-9) return 0
            return ceil(-log10(step) - 1e-9).toInt().coerceIn(0, 6)
        }

        private fun chooseStep(lo: Double, hi: Double): Double {
            var step = niceStep((hi - lo).coerceAtLeast(1e-9))
            repeat(8) {
                val a = floor(lo / step + 1e-9) * step
                val b = ceil(hi / step - 1e-9) * step
                val n = ((b - a) / step).roundToInt() + 1
                step = when {
                    n > 6 -> bump(step, true)
                    n < 4 -> bump(step, false)
                    else -> return step
                }
            }
            return step
        }

        private fun niceStep(span: Double): Double {
            val raw = (span / 5.0).coerceAtLeast(1e-9)
            val pow = 10.0.pow(floor(log10(raw)))
            val err = raw / pow
            val mant = when {
                err < 1.5 -> 1.0
                err < 3.5 -> 2.0
                err < 7.5 -> 5.0
                else -> 10.0
            }
            return mant * pow
        }

        private fun bump(step: Double, up: Boolean): Double {
            val pow = 10.0.pow(floor(log10(step) + 1e-12))
            val m = step / pow
            val seq = doubleArrayOf(1.0, 2.0, 5.0, 10.0)
            val i = seq.indices.minByOrNull { abs(seq[it] - m) } ?: 0
            return if (up) {
                if (i < seq.lastIndex) seq[i + 1] * pow else 2.0 * pow * 10.0
            } else {
                if (i > 0) seq[i - 1] * pow else 5.0 * pow / 10.0
            }
        }

        private fun lineHeight(p: Paint): Float = p.fontMetrics.descent - p.fontMetrics.ascent
    }

    private class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)

    private data class AxisScale(val lo: Double, val hi: Double, val step: Double)

    private data class ExtraCard(
        val id: Int,
        val root: View,
        val source: Spinner,
        val customName: EditText,
        val summary: TextView,
        val tune: SwitchCompat,
        val est: TextView,
        val chart: FitChart,
    )

    companion object {
        private const val TAG = "FuelSmooth"
        private const val PAD = 48
        private const val REQ_NOTIF = 3501
        private val TIP_IDS = listOf("tip_small", "tip_medium", "tip_large")
        private val X_TICKS = intArrayOf(0, 25, 50, 75, 100)
    }
}
