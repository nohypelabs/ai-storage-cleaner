package com.aicleaner.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aicleaner.BuildConfig
import com.aicleaner.proactive.ReminderScheduler
import com.aicleaner.billing.BillingManager
import com.aicleaner.ui.glass.LiquidGlassShowcaseScreen
import com.aicleaner.ui.screens.MainScreen
import com.aicleaner.ui.theme.AIStorageCleanerTheme
import com.aicleaner.ui.theme.AppTheme
import com.aicleaner.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {

    private var hasStoragePermission by mutableStateOf(false)

    // Permission launcher for Android 10 and below
    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        hasStoragePermission = permissions.values.all { it }
    }

    // MANAGE_EXTERNAL_STORAGE launcher for Android 11+
    private val manageStorageLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasStoragePermission = Environment.isExternalStorageManager()
    }

    // Izin notifikasi untuk pengingat Dora (Android 13+). Ditolak pun pengingat tetap muncul di chat.
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val mainViewModel: MainViewModel by lazy { ViewModelProvider(this)[MainViewModel::class.java] }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferHighestRefreshRate()

        // Check initial permission state
        hasStoragePermission = checkStoragePermission()

        // Layar contoh komponen kaca: adb shell am start -n com.aicleaner/.ui.MainActivity --ez glass_showcase true
        if (intent?.getBooleanExtra("glass_showcase", false) == true) {
            setContent {
                AIStorageCleanerTheme(theme = AppTheme.GLASS) { LiquidGlassShowcaseScreen() }
            }
            return
        }

        // Uji pengingat tanpa menunggu jadwal: adb shell am start -n com.aicleaner/.ui.MainActivity --ez proactive_check true
        if (BuildConfig.BUILD_TYPE != "release" && intent?.getBooleanExtra("proactive_check", false) == true) {
            // --ei proactive_delay <detik>: beri waktu untuk menutup app dulu, supaya jalur latar ikut teruji
            ReminderScheduler.runNow(applicationContext, intent.getIntExtra("proactive_delay", 0).toLong())
        }
        askNotificationPermissionOnce()

        setContent {
            val viewModel: MainViewModel = viewModel()
            val appTheme by viewModel.appTheme.collectAsState()
            AIStorageCleanerTheme(theme = appTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val billingManager = remember {
                        BillingManager(
                            context = this@MainActivity,
                            onPremiumToken = { token ->
                                runOnUiThread {
                                    viewModel.savePremiumToken(token)
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Premium purchase token diterima. Validasi server saat chat berikutnya.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            onStatus = { message ->
                                runOnUiThread {
                                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }

                    LaunchedEffect(Unit) {
                        billingManager.start()
                    }

                    DisposableEffect(billingManager) {
                        onDispose {
                            billingManager.release()
                        }
                    }

                    MainScreen(
                        viewModel = viewModel,
                        hasStoragePermission = hasStoragePermission,
                        onRequestPermission = { requestStoragePermission() },
                        onStartPremiumPurchase = {
                            billingManager.launchPremiumPurchase(this@MainActivity)
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Pengingat yang disusun selagi app di latar muncul begitu chat dibuka lagi
        mainViewModel.appVisible = true
        mainViewModel.showPendingNudge()
    }

    private fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted && mainViewModel.shouldAskNotificationPermission()) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Minta mode layar dengan refresh rate tertinggi (90/120 Hz kalau HP-nya punya) di resolusi yang sama.
    private fun preferHighestRefreshRate() {
        runCatching {
            @Suppress("DEPRECATION")
            val display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay
            val current = display?.mode ?: return
            val best = display.supportedModes
                .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                .maxByOrNull { it.refreshRate } ?: return
            window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
        }
    }

    private fun checkStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                manageStorageLauncher.launch(intent)
            } catch (e: Exception) {
                val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                manageStorageLauncher.launch(intent)
            }
        } else {
            storagePermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    override fun onPause() {
        mainViewModel.appVisible = false
        super.onPause()
    }
}
