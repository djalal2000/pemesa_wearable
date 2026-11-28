package com.bharathvishal.messagecommunicationusingwearabledatalayer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

internal fun heartPermission(): String = if (Build.VERSION.SDK_INT >= 36)
    "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS

internal fun hasHeartPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, heartPermission()) == PackageManager.PERMISSION_GRANTED
