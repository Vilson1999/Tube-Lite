package com.example.ui.components

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * Offline error screen with automatic retry via ConnectivityManager.NetworkCallback
 * as soon as a validated internet connection returns.
 */
@Composable
fun OfflineOverlay(
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val latestOnRetry by rememberUpdatedState(onRetry)

  DisposableEffect(context) {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    if (cm == null) {
      return@DisposableEffect onDispose {}
    }
    val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    val lastAutoRetryAt = java.util.concurrent.atomic.AtomicLong(0L)
    val triggerDebouncedRetry: () -> Unit = {
      val now = android.os.SystemClock.elapsedRealtime()
      val prev = lastAutoRetryAt.get()
      if (now - prev >= 1500L && lastAutoRetryAt.compareAndSet(prev, now)) {
        mainHandler.post { latestOnRetry() }
      }
    }
    fun isValidatedOnline(caps: NetworkCapabilities?): Boolean {
      return caps != null &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
    val callback =
      object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
          val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
          if (isValidatedOnline(caps)) {
            triggerDebouncedRetry()
          }
        }

        override fun onCapabilitiesChanged(
          network: Network,
          networkCapabilities: NetworkCapabilities,
        ) {
          if (isValidatedOnline(networkCapabilities)) {
            triggerDebouncedRetry()
          }
        }
      }
    runCatching { cm.registerDefaultNetworkCallback(callback) }
    val activeCaps =
      runCatching { cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } }.getOrNull()
    if (isValidatedOnline(activeCaps)) {
      mainHandler.postDelayed({ triggerDebouncedRetry() }, 600L)
    }
    onDispose {
      mainHandler.removeCallbacksAndMessages(null)
      runCatching { cm.unregisterNetworkCallback(callback) }
    }
  }

  Surface(
    color = MaterialTheme.colorScheme.background,
    modifier = modifier.fillMaxSize().testTag("offline_error_overlay"),
  ) {
    Column(
      modifier = Modifier.fillMaxSize().padding(32.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
      ) {
        Icon(
          painter = painterResource(R.drawable.ic_wifi_off),
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.padding(20.dp).size(40.dp),
        )
      }
      Spacer(modifier = Modifier.height(20.dp))
      Text(
        text = stringResource(R.string.offline_title),
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
      )
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = stringResource(R.string.offline_message),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
      Spacer(modifier = Modifier.height(24.dp))
      Button(
        onClick = onRetry,
        modifier = Modifier.testTag("offline_retry_button"),
      ) {
        Icon(
          imageVector = Icons.Rounded.Refresh,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(text = stringResource(R.string.action_retry))
      }
    }
  }
}
