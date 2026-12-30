package com.waleedsoft.checkdevice

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var inspector: DeviceInspector
    private lateinit var tvReport: TextView
    private var lastReport: JSONObject? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        inspector = DeviceInspector(this)
        tvReport = findViewById(R.id.tvReport)

        findViewById<Button>(R.id.btnScan).setOnClickListener { runScan() }
        findViewById<Button>(R.id.btnShare).setOnClickListener { shareReport() }

        runScan()
    }

    private fun runScan() {
        val report = inspector.generateFullReport()
        lastReport = report
        tvReport.text = inspector.formatReadableText(report)
    }

    private fun shareReport() {
        val report = lastReport ?: inspector.generateFullReport()
        try {
            val file = inspector.exportReportFile(report)
            val uri = FileProvider.getUriForFile(
                this,
                "${packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Waleed Soft Device BugReport")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share BugReport"))
        } catch (e: Exception) {
            Toast.makeText(this, "Export failed: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
