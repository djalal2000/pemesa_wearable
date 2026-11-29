package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.Color
import android.widget.TextView
import java.util.Locale
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.bharathvishal.messagecommunicationusingwearabledatalayer.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding
    private var service: RecordingService? = null
    private var bound = false
    private var requestedPermissions = false
    private var visible = false
    private var displayActive = false
    private var quitting = false
    private var lastClock: CollectionClockSnapshot? = null
    private var lastLanguage: String? = null

    private fun text(id: Int, vararg args: Any): String = WatchLanguage.text(this, id, *args)
    private val quitRefresh = object : Runnable {
        override fun run() {
            if (!displayActive || quitting) return
            refreshQuitButton()
            refreshCollectionStatus()
            binding.root.postDelayed(this, 1000L)
        }
    }

    private fun quitNotice(reason: QuitBlock?): String = when (reason) {
        QuitBlock.ACTIVE, null -> ""
        QuitBlock.PENDING -> text(R.string.quit_pending)
        QuitBlock.CONTROL -> text(R.string.quit_control)
        QuitBlock.VERIFY_STOP -> text(R.string.quit_verify)
    }

    private fun refreshQuitButton() {
        val owner = service
        val reason = owner?.quitBlockReason()
        binding.quitPemesaButton.isEnabled = owner != null && reason == null && !quitting
        // Keep Quit protection, but omit the active-collection instruction.
        val notice = quitNotice(reason)
        setTextIfChanged(binding.quitStatus, notice)
        val visibility = if (notice.isBlank()) View.INVISIBLE else View.VISIBLE
        if (binding.quitStatus.visibility != visibility) binding.quitStatus.visibility = visibility
    }

    private fun setTextIfChanged(view: TextView, text: String) {
        if (view.text.toString() != text) view.text = text
    }

    private fun refreshCollectionStatus() {
        val snapshot = service?.collectionClockSnapshot()
        binding.collectionClock.render(snapshot)
        val language = WatchLanguage.get(this)
        if (lastClock == snapshot && lastLanguage == language) return
        lastClock = snapshot
        lastLanguage = language
        setTextIfChanged(binding.quitPemesaButton, text(R.string.quit_pemesa))
        val state = snapshot?.state
        val seconds = snapshot?.seconds ?: 0L
        setTextIfChanged(binding.collectionState, text(when (state) {
            CollectionDisplayState.READY -> R.string.collection_ready
            CollectionDisplayState.STARTING -> R.string.collection_starting
            CollectionDisplayState.RUNNING -> R.string.collection_running
            CollectionDisplayState.PAUSED -> R.string.collection_paused
            CollectionDisplayState.STOPPED -> R.string.collection_stopped
            null -> R.string.collection_unavailable
        }).uppercase(Locale.forLanguageTag(language)))
        binding.collectionState.setTextColor(collectionAccent(state))
        setTextIfChanged(binding.collectionTime, String.format(Locale.ROOT, "%02d:%02d:%02d",
            seconds / 3600, seconds / 60 % 60, seconds % 60))
    }

    private fun renderDetails(info: WatchDisplay) {
        val connectionColor = when (info.connected) {
            true -> Color.rgb(168, 230, 163)
            false -> Color.rgb(255, 159, 166)
            null -> Color.rgb(162, 191, 203)
        }
        binding.deviceconnectionStatusTv.setTextColor(connectionColor)
        setTextIfChanged(binding.deviceconnectionStatusTv, if (info.connected == null) info.connection else "● ${info.connection}")
        val details = info.participant != null
        setTextIfChanged(binding.participantInfo, if (details) "ID: ${info.participant} · ${info.profession.orEmpty()}" else "")
        setTextIfChanged(binding.activityInfo, displayActivityLabel(info.activity.orEmpty(), WatchLanguage.get(this)))
        setTextIfChanged(binding.heartInfo, info.bpm?.let { "♡ $it BPM" }.orEmpty())
        setTextIfChanged(binding.stepsInfo, info.steps?.let { text(R.string.watch_steps_value, it) }.orEmpty())
        setTextIfChanged(binding.lightInfo, info.lux?.let { "$it lux" }.orEmpty())
        setTextIfChanged(binding.fatigueInfo, info.fatigue?.let { text(R.string.watch_fatigue_value, it) }.orEmpty())
        for (view in listOf(binding.participantInfo, binding.activityInfo, binding.heartInfo, binding.stepsInfo, binding.lightInfo, binding.fatigueInfo)) {
            val visibility = if (details) View.VISIBLE else View.INVISIBLE
            if (view.visibility != visibility) view.visibility = visibility
        }
    }

    private fun observeDisplay() {
        if (!displayActive) return
        service?.attachDisplay { info ->
            if (displayActive) {
                renderDetails(info)
                refreshCollectionStatus()
                refreshQuitButton()
            }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (!visible) return
            val owner = (binder as RecordingService.LocalBinder).service
            service = owner
            if (displayActive) {
                refreshQuitButton()
                refreshCollectionStatus()
                observeDisplay()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            refreshQuitButton()
            refreshCollectionStatus()
            renderDetails(WatchDisplay(text(R.string.collection_unavailable)))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        refreshCollectionStatus()
        renderDetails(WatchDisplay(text(R.string.mobile_device_is_connected)))
        // Long labels remain available even on small circular displays.
        for (label in listOf(binding.participantInfo, binding.activityInfo)) {
            label.setOnLongClickListener {
                if (label.text.isNotBlank()) {
                    androidx.appcompat.app.AlertDialog.Builder(this).setMessage(label.text)
                        .setPositiveButton(text(android.R.string.ok), null).show()
                    true
                } else false
            }
        }
        // Respect the system screen timeout; acquisition belongs to the foreground service.
        binding.quitPemesaButton.setOnClickListener {
            val owner = service ?: return@setOnClickListener
            val reason = owner.quitIfIdle()
            if (reason != null) {
                val notice = quitNotice(reason)
                if (notice.isNotBlank()) Toast.makeText(this, notice, Toast.LENGTH_SHORT).show()
                refreshQuitButton()
            } else {
                quitting = true
                binding.quitPemesaButton.isEnabled = false
                // onStop unbinds; destruction releases listeners and the wake lock.
                finishAndRemoveTask()
            }
        }
        requestedPermissions = savedInstanceState?.getBoolean("permissionsRequested") ?: false
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Returning to the watch face does not stop the service or the session.
                moveTaskToBack(true)
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("permissionsRequested", requestedPermissions)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        visible = true
    }

    override fun onResume() {
        super.onResume()
        displayActive = true
        observeDisplay()
        binding.root.removeCallbacks(quitRefresh)
        binding.root.post(quitRefresh)
        val permissions = buildList {
            add(heartPermission())
            if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACTIVITY_RECOGNITION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (!requestedPermissions && permissions.isNotEmpty()) {
            requestedPermissions = true
            ActivityCompat.requestPermissions(this, permissions.toTypedArray(), 1001)
        } else ensureService()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001 && visible && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) ensureService()
    }

    private fun ensureService() {
        if (bound || !visible) return
        if (Build.VERSION.SDK_INT >= 34 && !hasHeartPermission(this) &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) {
            renderDetails(WatchDisplay(text(R.string.watch_permissions_required)))
            return
        }
        val intent = Intent(this, RecordingService::class.java)
        try {
            ContextCompat.startForegroundService(this, intent)
            bound = bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (error: Exception) {
            renderDetails(WatchDisplay(text(R.string.collection_unavailable)))
            Toast.makeText(this, text(R.string.notice_service_unavailable), Toast.LENGTH_LONG).show()
        }
    }

    override fun onPause() {
        displayActive = false
        binding.root.removeCallbacks(quitRefresh)
        service?.detachDisplay()
        super.onPause()
    }

    override fun onStop() {
        visible = false
        binding.root.removeCallbacks(quitRefresh)
        service?.detachDisplay()
        service = null
        if (bound) {
            unbindService(connection)
            bound = false
        }
        super.onStop()
    }
}
