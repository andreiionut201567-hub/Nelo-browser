package com.nelo.browser

import android.app.DownloadManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.view.Gravity
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class DownloadsActivity : AppCompatActivity() {
    private lateinit var prefs: Prefs
    private lateinit var list: LinearLayout
    private lateinit var hero: MascotView
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 1500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_page)
        prefs = Prefs(this)
        findViewById<TextView>(R.id.pageTitle).setText(R.string.menu_downloads)
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        val body = findViewById<LinearLayout>(R.id.pageBody)
        hero = MascotView(this).apply { tileRadius = Ui.dp(this@DownloadsActivity, 32).toFloat() }
        body.addView(hero, LinearLayout.LayoutParams(Ui.dp(this, 200), Ui.dp(this, 200)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = Ui.dp(this@DownloadsActivity, 16)
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(list)
    }

    override fun onResume() {
        super.onResume()
        hero.replay(Mascot.DOWNLOAD)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        hero.stop()
        super.onPause()
    }

    private fun render() {
        val dm = getSystemService(DownloadManager::class.java)
        list.removeAllViews()
        var count = 0
        dm.query(DownloadManager.Query())?.use { c ->
            val iId = c.getColumnIndex(DownloadManager.COLUMN_ID)
            val iTitle = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
            val iStatus = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val iTotal = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val iSoFar = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            while (c.moveToNext()) {
                count++
                val id = c.getLong(iId)
                val status = c.getInt(iStatus)
                val total = c.getLong(iTotal)
                val sofar = c.getLong(iSoFar)
                val state = when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> Formatter.formatShortFileSize(this, total)
                    DownloadManager.STATUS_FAILED -> getString(R.string.dl_failed)
                    DownloadManager.STATUS_PAUSED -> getString(R.string.dl_paused)
                    else -> if (total > 0) getString(R.string.dl_progress, (sofar * 100 / total).toInt()) else getString(R.string.dl_pending)
                }
                val remove = ImageButton(this).apply {
                    setImageResource(R.drawable.ic_close)
                    setBackgroundResource(android.R.color.transparent)
                    contentDescription = getString(R.string.close)
                    layoutParams = LinearLayout.LayoutParams(Ui.dp(this@DownloadsActivity, 40), Ui.dp(this@DownloadsActivity, 40))
                    setOnClickListener { dm.remove(id); render() }
                }
                list.addView(Ui.row(this, c.getString(iTitle) ?: "", state, remove) {
                    if (status == DownloadManager.STATUS_SUCCESSFUL) open(dm, id)
                })
            }
        }
        if (count == 0) list.addView(Ui.note(this, getString(R.string.dl_empty)))
        Fonts.apply(list, prefs.uiFont)
    }

    private fun open(dm: DownloadManager, id: Long) {
        val uri = dm.getUriForDownloadedFile(id) ?: return
        val mime = dm.getMimeTypeForDownloadedFile(id)
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) {
        }
    }
}
