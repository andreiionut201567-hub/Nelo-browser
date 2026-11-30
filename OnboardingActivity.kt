package com.nelo.browser

import android.app.RoleManager
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Ecranul de start: 5 slide-uri cu mascota, apoi întrebarea despre browserul implicit. */
class OnboardingActivity : AppCompatActivity() {

    private val slides = listOf(
        Mascot.ONB_WELCOME, Mascot.ONB_HI, Mascot.ONB_FAST, Mascot.ONB_DOWNLOADS, Mascot.ONB_DONE
    )
    private lateinit var prefs: Prefs
    private var index = 0
    private val dots = mutableListOf<View>()

    private val roleLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finishOnboarding()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        if (prefs.onboarded) {
            openMain()
            return
        }
        // Prima pornire: aplicația începe în engleză. Utilizatorul poate schimba din Setări.
        if (AppCompatDelegate.getApplicationLocales().isEmpty) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("en"))
        }
        prefs.applyTheme()
        setContentView(R.layout.activity_onboarding)

        val row = findViewById<LinearLayout>(R.id.dots)
        repeat(slides.size) {
            val d = View(this)
            val size = Ui.dp(this, 8)
            d.layoutParams = LinearLayout.LayoutParams(size, size).apply {
                setMargins(Ui.dp(this@OnboardingActivity, 4), 0, Ui.dp(this@OnboardingActivity, 4), 0)
            }
            row.addView(d)
            dots.add(d)
        }
        findViewById<MaterialButton>(R.id.btnNext).setOnClickListener {
            if (index < slides.size - 1) show(index + 1) else askDefault()
        }
        findViewById<TextView>(R.id.btnSkip).setOnClickListener { askDefault() }
        findViewById<MascotView>(R.id.onbMascot).play(slides[0])
        updateUi()
    }

    override fun onResume() {
        super.onResume()
        if (::prefs.isInitialized && !prefs.onboarded) {
            findViewById<MascotView>(R.id.onbMascot).replay(slides[index])
        }
    }

    override fun onPause() {
        findViewById<MascotView>(R.id.onbMascot).stop()
        super.onPause()
    }

    private fun show(i: Int) {
        index = i
        val m = findViewById<MascotView>(R.id.onbMascot)
        m.animate().alpha(0f).setDuration(160).withEndAction {
            m.play(slides[i])
            m.animate().alpha(1f).setDuration(260).start()
        }.start()
        updateUi()
    }

    private fun updateUi() {
        val last = index == slides.size - 1
        findViewById<MaterialButton>(R.id.btnNext).setText(if (last) R.string.onb_start else R.string.onb_next)
        findViewById<TextView>(R.id.btnSkip).visibility = if (last) View.INVISIBLE else View.VISIBLE
        dots.forEachIndexed { i, d ->
            d.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(getColor(if (i == index) R.color.blue else R.color.muted))
            }
        }
    }

    private fun askDefault() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.onb_default_title)
            .setMessage(R.string.onb_default_text)
            .setPositiveButton(R.string.onb_yes) { _, _ -> requestRole() }
            .setNegativeButton(R.string.onb_later) { _, _ -> finishOnboarding() }
            .setCancelable(false)
            .show()
    }

    /** Deschide fereastra Android care cere să fie ales browserul implicit. */
    private fun requestRole() {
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
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
