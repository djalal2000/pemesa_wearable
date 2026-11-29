package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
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
    private val quitRefresh = object : Runnable {
        override fun run() {
            if (!displayActive || quitting) return
            refreshQuitButton()
            refreshCollectionStatus()
            binding.root.postDelayed(this, 1000L)
        }
    }

    private fun quitReason(reason: QuitBlock): Int = when (reason) {
        QuitBlock.ACTIVE -> R.string.quit_active
        QuitBlock.PENDING -> R.string.quit_pending
        QuitBlock.CONTROL -> R.string.quit_control
        QuitBlock.VERIFY_STOP -> R.string.quit_verify
    }

    private fun refreshQuitButton() {
        val owner = service
        val reason = owner?.quitBlockReason()
        binding.quitPemesaButton.isEnabled = owner != null && reason == null && !quitting
        binding.quitStatus.text = if (reason != null) getString(quitReason(reason)) else ""
        binding.quitStatus.visibility = if (reason != null) View.VISIBLE else View.GONE
    }

    private fun refreshCollectionStatus() {
        binding.collectionClock.render(service?.collectionClockSnapshot())
    }

    private fun observeDisplay() {
        if (!displayActive) return
        service?.attachDisplay { text ->
            if (displayActive) {
                binding.deviceconnectionStatusTv.visibility = View.VISIBLE
                if (binding.deviceconnectionStatusTv.text.toString() != text)
                    binding.deviceconnectionStatusTv.text = text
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
            binding.deviceconnectionStatusTv.text = "PEMESA service disconnected"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // Respect the system screen timeout; acquisition belongs to the foreground service.
        binding.quitPemesaButton.setOnClickListener {
            val owner = service ?: return@setOnClickListener
            val reason = owner.quitIfIdle()
            if (reason != null) {
                Toast.makeText(this, quitReason(reason), Toast.LENGTH_SHORT).show()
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
            binding.deviceconnectionStatusTv.text = "Allow heart rate or physical activity permission in watch settings to enable PEMESA background collection."
            return
        }
        val intent = Intent(this, RecordingService::class.java)
        try {
            ContextCompat.startForegroundService(this, intent)
            bound = bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (error: Exception) {
            binding.deviceconnectionStatusTv.text = "Unable to start PEMESA service. Open the app and check permissions."
            Toast.makeText(this, "PEMESA service unavailable", Toast.LENGTH_LONG).show()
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
