package com.example

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.example.ads.AdsManager
import com.example.notifications.NotificationNavigation
import com.example.notifications.markNotificationPermissionAsked
import com.example.notifications.shouldAskNotificationPermission
import com.example.payments.RazorpayPaymentCoordinator
import com.example.ui.navigation.SalarySaathiApp
import com.example.ui.theme.SalarySaathiTheme
import com.razorpay.PaymentData
import com.razorpay.PaymentResultWithDataListener
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity(), PaymentResultWithDataListener {
  // No result handling: Settings and the notification panel read the live state each time they resume.
  private val notificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    ensureWebViewCacheDir()
    AdsManager.onAppStart()
    configureAppCheck(this, intent)
    NotificationNavigation.ensureChannel(this)
    NotificationNavigation.fromIntent(intent)
    enableEdgeToEdge()
    setContent {
      SalarySaathiTheme {
        SalarySaathiApp()
      }
    }
    if (shouldAskNotificationPermission()) {
      markNotificationPermissionAsked()
      notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
  }

  private fun ensureWebViewCacheDir() {
    val appCacheDir = applicationContext.cacheDir
    lifecycleScope.launch(Dispatchers.IO) {
      runCatching {
        val codeCacheDir = File(appCacheDir, "WebView/Default/HTTP Cache/Code Cache/js")
        if (!codeCacheDir.exists() && !codeCacheDir.mkdirs() && !codeCacheDir.exists()) {
          Log.w("MainActivity", "Could not pre-create WebView code cache directory: ${codeCacheDir.path}")
        }
      }
    }
  }

  override fun onStart() {
    super.onStart()
    NotificationNavigation.setAppInForeground(true)
    AdsManager.onAppForeground(this)
  }

  override fun onStop() {
    NotificationNavigation.setAppInForeground(false)
    AdsManager.onAppBackground()
    super.onStop()
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    NotificationNavigation.fromIntent(intent)
  }

  override fun onPaymentSuccess(razorpayPaymentId: String?, paymentData: PaymentData?) {
    RazorpayPaymentCoordinator.dispatchSuccess(this, razorpayPaymentId, paymentData)
  }

  override fun onPaymentError(code: Int, response: String?, paymentData: PaymentData?) {
    RazorpayPaymentCoordinator.dispatchError(this, code, response, paymentData)
  }
}

