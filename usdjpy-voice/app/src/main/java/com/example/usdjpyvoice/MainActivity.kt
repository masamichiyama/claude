package com.example.usdjpyvoice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var priceText: TextView
    private lateinit var statusText: TextView
    private lateinit var providerSpinner: Spinner
    private lateinit var providerHelp: TextView
    private lateinit var apiKeyEdit: EditText
    private lateinit var accountLabel: TextView
    private lateinit var accountEdit: EditText
    private lateinit var intervalEdit: EditText
    private lateinit var speakChangeCheck: CheckBox
    private lateinit var weekendCheck: CheckBox
    private var shownProvider: Provider = Provider.OANDA

    private val listener: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        priceText = findViewById(R.id.priceText)
        statusText = findViewById(R.id.statusText)
        providerSpinner = findViewById(R.id.providerSpinner)
        providerHelp = findViewById(R.id.providerHelp)
        apiKeyEdit = findViewById(R.id.apiKeyEdit)
        accountLabel = findViewById(R.id.accountLabel)
        accountEdit = findViewById(R.id.accountEdit)
        intervalEdit = findViewById(R.id.intervalEdit)
        speakChangeCheck = findViewById(R.id.speakChangeCheck)
        weekendCheck = findViewById(R.id.weekendCheck)

        providerSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, Provider.values().map { it.label }
        )
        shownProvider = prefs.provider
        providerSpinner.setSelection(shownProvider.ordinal)
        providerSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                // 切り替え前のキーを保存してから、新しいデータ元のキーを表示
                prefs.setApiKey(shownProvider, apiKeyEdit.text.toString())
                shownProvider = Provider.values()[pos]
                showProviderFields()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        accountEdit.setText(prefs.oandaAccountId)
        intervalEdit.setText(prefs.intervalSec.toString())
        speakChangeCheck.isChecked = prefs.speakChange
        weekendCheck.isChecked = prefs.weekendPause
        showProviderFields()

        findViewById<Button>(R.id.startButton).setOnClickListener { onStartClicked() }
        findViewById<Button>(R.id.stopButton).setOnClickListener { RateService.stop(this) }
        findViewById<Button>(R.id.batteryButton).setOnClickListener { requestIgnoreBattery() }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun showProviderFields() {
        providerHelp.text = shownProvider.help
        apiKeyEdit.setText(prefs.apiKey(shownProvider))
        val oanda = shownProvider == Provider.OANDA
        accountLabel.visibility = if (oanda) View.VISIBLE else View.GONE
        accountEdit.visibility = if (oanda) View.VISIBLE else View.GONE
    }

    private fun saveSettings() {
        prefs.provider = shownProvider
        prefs.setApiKey(shownProvider, apiKeyEdit.text.toString())
        prefs.oandaAccountId = accountEdit.text.toString()
        prefs.intervalSec = intervalEdit.text.toString().toIntOrNull() ?: 10
        intervalEdit.setText(prefs.intervalSec.toString())
        prefs.speakChange = speakChangeCheck.isChecked
        prefs.weekendPause = weekendCheck.isChecked
    }

    private fun onStartClicked() {
        saveSettings()
        if (prefs.apiKey(shownProvider).isBlank()) {
            Toast.makeText(this, "APIキー / トークンを入力してください", Toast.LENGTH_LONG).show()
            return
        }
        if (RateState.running) {
            // 設定変更を反映するため再起動
            RateService.stop(this)
            statusText.postDelayed({ RateService.start(this) }, 500)
        } else {
            RateService.start(this)
        }
    }

    private fun requestIgnoreBattery() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "既に解除されています", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:$packageName"))
        )
    }

    private fun render() {
        val p = RateState.price
        priceText.text = if (p == null) "---.---" else "%.3f".format(p)
        statusText.text = RateState.status
    }

    override fun onResume() {
        super.onResume()
        RateState.addListener(listener)
        render()
    }

    override fun onPause() {
        RateState.removeListener(listener)
        super.onPause()
    }
}
