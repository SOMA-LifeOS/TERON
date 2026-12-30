package com.yeonsik.fitnessbridge

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ExportActivity : ComponentActivity() {
    private lateinit var reader: SamsungWorkoutReader
    private lateinit var exporter: HealthConnectExporter
    private lateinit var dateInput: EditText
    private lateinit var status: TextView
    private lateinit var results: LinearLayout
    private lateinit var controls: List<Button>
    private var busy = false
    private val zone get() = ZoneId.systemDefault()

    private val healthPermissions = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { granted ->
        status.setText(if (granted.containsAll(exporter.permissions)) R.string.health_permissions_granted
            else R.string.health_permissions_missing)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_export)
        reader = SamsungWorkoutReader(applicationContext)
        exporter = HealthConnectExporter(applicationContext)
        dateInput = findViewById(R.id.source_date)
        status = findViewById(R.id.export_status)
        results = findViewById(R.id.workout_results)
        controls = listOf(findViewById(R.id.samsung_permission), findViewById(R.id.health_connect_permission),
            findViewById(R.id.load_workouts))
        dateInput.setText(savedInstanceState?.getString("date") ?: LocalDate.now(zone).toString())
        dateInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { results.removeAllViews() }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        controls[0].setOnClickListener {
            task(getString(R.string.samsung_permission_task)) {
                reader.requestPermissions(this@ExportActivity)
                status.setText(if (reader.hasPermissions()) R.string.samsung_permissions_granted
                    else R.string.samsung_permissions_missing)
            }
        }
        controls[1].setOnClickListener {
            if (HealthConnectClient.getSdkStatus(this) == HealthConnectClient.SDK_AVAILABLE) {
                healthPermissions.launch(exporter.permissions)
            } else status.setText(R.string.health_connect_unavailable)
        }
        controls[2].setOnClickListener { loadWorkouts() }
        findViewById<Button>(R.id.privacy_information).setOnClickListener {
            startActivity(Intent(this, PrivacyActivity::class.java))
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("date", dateInput.text.toString())
        super.onSaveInstanceState(outState)
    }

    private fun loadWorkouts() {
        val date = try { LocalDate.parse(dateInput.text.toString()) } catch (_: Exception) {
            status.setText(R.string.invalid_date)
            return
        }
        results.removeAllViews()
        task(getString(R.string.load_workouts_task)) {
            val rows = withContext(Dispatchers.IO) { reader.readWorkouts(date, zone) }
            status.text = getString(R.string.workouts_loaded, rows.size)
            rows.forEach { source ->
                val plan = try { ExportPlan.from(source) } catch (_: IllegalArgumentException) { null }
                results.addView(Button(this@ExportActivity).apply {
                    isAllCaps = false
                    text = getString(R.string.workout_summary,
                        source.start.atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")),
                        source.title, durationText(source), plan?.heartRate?.samples?.size ?: 0,
                        getString(if (plan == null) R.string.no_measured_heart_rate else R.string.export_workout))
                    isEnabled = plan != null
                    setOnClickListener { confirmExport(date, source) }
                })
            }
        }
    }

    private fun confirmExport(date: LocalDate, source: SourceWorkout) {
        if (busy) return
        val plan = ExportPlan.from(source)
        AlertDialog.Builder(this).setTitle(R.string.confirm_title)
            .setMessage(getString(R.string.confirm_body, source.title, durationText(source), plan.heartRate.samples.size))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.export_action) { _, _ ->
                task(getString(R.string.export_task)) {
                    val verification = withContext(Dispatchers.IO) {
                        val before = reader.readWorkouts(date, zone)
                        val fresh = before.singleOrNull { it.sourceId == source.sourceId }
                        check(fresh == source) { "조회 이후 원본이 바뀌었습니다. 다시 조회하세요." }
                        val written = exporter.export(ExportPlan.from(fresh))
                        val after = reader.readWorkouts(date, zone)
                        check(after == before) { "원본 재조회가 일치하지 않습니다. 원본을 확인하세요." }
                        written
                    }
                    status.text = getString(R.string.verified, verification.exerciseCount,
                        verification.sampleCount, verification.excludedSamples)
                }
            }.show()
    }

    private fun task(label: String, action: suspend () -> Unit) {
        if (busy) return
        lifecycleScope.launch {
            setBusy(true)
            status.text = getString(R.string.task_running, label)
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                // SDK exception messages may contain source details. Never log or display them.
                status.text = if (failure is ExportSafetyException) failure.message
                    else getString(R.string.task_failed, label, failure.javaClass.simpleName)
            } finally { setBusy(false) }
        }
    }

    private fun setBusy(value: Boolean) {
        busy = value
        dateInput.isEnabled = !value
        controls.forEach { it.isEnabled = !value }
        results.isEnabled = !value
    }

    private fun durationText(source: SourceWorkout): String {
        val seconds = Duration.between(source.start, source.end).seconds
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }
}
