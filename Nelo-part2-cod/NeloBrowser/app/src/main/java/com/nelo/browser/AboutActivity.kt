package com.nelo.browser

import android.content.Intent
import android.os.Bundle
import android.text.Html
import android.text.method.LinkMovementMethod
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class AboutActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)
        findViewById<TextView>(R.id.pageTitle).setText(R.string.about_title)
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        val version = packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        findViewById<TextView>(R.id.aboutVersion).text = getString(R.string.about_version, version)
        findViewById<TextView>(R.id.aboutLinks).apply {
            text = Html.fromHtml(getString(R.string.about_links), Html.FROM_HTML_MODE_COMPACT)
            movementMethod = LinkMovementMethod.getInstance()
        }
        findViewById<View>(R.id.btnPolicy).setOnClickListener {
            startActivity(Intent(this, PolicyActivity::class.java))
        }
    }
}
