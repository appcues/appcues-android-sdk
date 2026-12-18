package com.appcues.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build.VERSION
import android.os.Build.VERSION_CODES
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class RequestPermissionActivity : AppCompatActivity() {

    companion object {

        private const val EXTRA_PERMISSION_KEY = "EXTRA_PERMISSION"

        // since there can only be one review activity running at a time, this companion level
        // deferred can be used to await completion
        var completion: CompletableDeferred<Boolean>? = null

        fun getIntent(context: Context, permission: String): Intent = Intent(context, RequestPermissionActivity::class.java)
            .apply {
                putExtra(EXTRA_PERMISSION_KEY, permission)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
    }

    // null when the Activity was recreated without its Intent extra; see onCreate
    private val permissionKey: String? by lazy { intent.getStringExtra(EXTRA_PERMISSION_KEY) }

    private val permissionLauncher = registerForActivityResult(RequestPermission()) {
        completion?.complete(it)
        finish()
    }

    private var settingsLauncher = registerForActivityResult(StartActivityForResult()) {
        // check permission again and return the completion
        val hasPermission = permissionKey?.let {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        } ?: false
        completion?.complete(hasPermission)
        finish()
    }

    private var delayedJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // remove enter animation from this activity
        if (VERSION.SDK_INT >= VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        super.onCreate(savedInstanceState)

        // If we don't have a permission key, complete with false and finish.
        // This could happen if the Activity was terminated and recreated for some reason.
        // Returning here matters: continuing with an empty permission would make
        // permissionLauncher.launch("") throw IllegalArgumentException in ActivityCompat.requestPermissions.
        val permissionKey = permissionKey ?: run {
            completion?.complete(false)
            finish()
            return
        }

        val hasPermission = ContextCompat.checkSelfPermission(this, permissionKey)

        when {
            // first we check if the permission is already granted
            hasPermission == PackageManager.PERMISSION_GRANTED -> {
                completion?.complete(true)
                finish()
            }
            // POST_NOTIFICATION did not exist before API 33, so instead we direct user to open the settings page
            VERSION.SDK_INT < VERSION_CODES.TIRAMISU &&
                permissionKey == Manifest.permission.POST_NOTIFICATIONS &&
                !NotificationManagerCompat.from(this).areNotificationsEnabled() -> {
                val intent = Intent().apply {
                    action = Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                    data = Uri.fromParts("package", packageName, null)
                }
                settingsLauncher.launch(intent)
            }
            // Permission is denied, we try to launch the permission launcher,
            // if user has already declined too many times it will instantly return false
            hasPermission == PackageManager.PERMISSION_DENIED -> {
                permissionLauncher.launch(permissionKey)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        delayedJob = CoroutineScope(Dispatchers.Main).launch {
            // if we get stuck in this activity for any reason we should exit
            delay(timeMillis = 300)

            completion?.complete(false)
            finish()
        }
    }

    override fun onPause() {
        super.onPause()
        delayedJob?.cancel()
    }

    override fun finish() {
        super.finish()
        // remove exit animation from this activity
        if (VERSION.SDK_INT >= VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
