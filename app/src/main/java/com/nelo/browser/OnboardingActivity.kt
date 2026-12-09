package com.nelo.browser

import android.app.role.RoleManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.button.MaterialButton

/** Ecranul de pornire: slide-urile cu mascota, apoi întrebarea despre browserul prestabilit. */
class OnboardingActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var mascot: MascotView
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var primary: MaterialButton
    private lateinit var secondary: MaterialButton
    private var step = 0
    private val pages = listOf(Mascot.ONB1, Mascot.ONB2, Mascot.ONB3, Mascot.ONB4, Mascot.ONB5)

    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finishOnboarding()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (java.io.File(filesDir, NeloApp.CRASH_FILE).exists()) {
            startActivity(Intent(this, CrashActivity::class.java))
            finish()
            return
        }
        prefs = Prefs(this)

        // Linkurile deschise din alte aplicații merg direct în browser, fără ecranul de pornire.
        if (prefs.onboarded || intent.action == Intent.ACTION_VIEW) {
            openMain()
            return
        }
        // Prima pornire: aplicația începe în engleză, indiferent de limba telefonului.
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))

        val dp = { v: Int -> Ui.dp(this, v) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.bg))
            setPadding(dp(24), dp(40), dp(24), dp(32))
        }

        mascot = MascotView(this)
        root.addView(mascot, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        title = TextView(this).apply {
            setTextColor(getColor(R.color.ink))
            textSize = 24f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        subtitle = TextView(this).apply {
            setTextColor(getColor(R.color.muted))
            textSize = 15f
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        root.addView(subtitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        primary = MaterialButton(this).apply {
            isAllCaps = false
            cornerRadius = dp(28)
            minimumHeight = dp(52)
            backgroundTintList = ColorStateList.valueOf(getColor(R.color.blue))
            setTextColor(Color.WHITE)
        }
        root.addView(primary, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(24)
        })

        secondary = MaterialButton(this).apply {
            isAllCaps = false
            cornerRadius = dp(28)
            minimumHeight = dp(52)
            backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            setTextColor(getColor(R.color.blue))
            strokeColor = ColorStateList.valueOf(getColor(R.color.blue))
            strokeWidth = dp(2)
        }
        root.addView(secondary, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        })

        setContentView(root)
        show(0)
    }

    private fun show(s: Int) {
        step = s
        if (s < pages.size) {
            mascot.play(pages[s])
            title.visibility = View.GONE
            subtitle.visibility = View.GONE
            primary.text = getString(R.string.onb_next)
            primary.setOnClickListener { show(step + 1) }
            secondary.text = getString(R.string.onb_skip)
            secondary.setOnClickListener { show(pages.size) }
        } else {
            mascot.play(Mascot.WELCOME)
            title.text = getString(R.string.onb_q_title)
            subtitle.text = getString(R.string.onb_q_text)
            title.visibility = View.VISIBLE
            subtitle.visibility = View.VISIBLE
            primary.text = getString(R.string.onb_yes)
            primary.setOnClickListener { askDefault() }
            secondary.text = getString(R.string.onb_no)
            secondary.setOnClickListener { finishOnboarding() }
        }
        // Trecere estompată între slide-uri.
        mascot.animate().cancel()
        mascot.alpha = 0f
        mascot.animate().alpha(1f).setDuration(320).start()
    }

    /** Deschide fereastra din Android prin care alegi browserul prestabilit. */
    private fun askDefault() {
        val rm = getSystemService(RoleManager::class.java)
        if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && !rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
            roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
        } else {
            finishOnboarding()
        }
    }

    private fun finishOnboarding() {
        prefs.onboarded = true
        openMain()
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java).apply { data = intent.data })
        finish()
    }
}
