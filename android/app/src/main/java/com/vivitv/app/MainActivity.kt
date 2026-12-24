package com.vivitv.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.vivitv.app.ui.ViviTvApp
import com.vivitv.app.ui.theme.ViviTvTheme

class MainActivity : ComponentActivity() {

    private val viewModel: ViviTvViewModel by viewModels()

    // Live USB drive plug/unplug detector
    private val usbMountReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            viewModel.discoverAndScanMountedDrives()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addDataScheme("file")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(usbMountReceiver, filter, RECEIVER_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(usbMountReceiver, filter)
        }

        setContent {
            ViviTvTheme {
                ViviTvApp(
                    viewModel = viewModel,
                    onRequestStoragePermission = { openAllFilesPermissionSettings() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.discoverAndScanMountedDrives()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(usbMountReceiver) }
        super.onDestroy()
    }

    private fun openAllFilesPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:$packageName")
            }
            runCatching { startActivity(intent) }.onFailure {
                runCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            }
        }
    }
}
