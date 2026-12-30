package net.reticulum.wardrive.ui.permissions

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import net.reticulum.wardrive.permissions.RequiredPermissions

/**
 * Blocks [content] behind a rationale + system-prompt flow until the permissions the
 * app can't function without (location) are granted.
 * Re-checks on every ON_RESUME, since permissions can be revoked from system Settings
 * while the app is backgrounded, or granted there after the "open Settings" fallback.
 *
 * Notifications and background location are deliberately not part of the blocking gate.
 * The foreground service runs without the notification permission (the notification just
 * doesn't show in the shade), and background location is only needed beyond an active
 * session. Background location also has to be requested in its own separate prompt after
 * location is granted. Both are offered once, non-blockingly, right after.
 */
@Composable
fun PermissionsGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    var missing by remember { mutableStateOf(RequiredPermissions.missingRequired(context)) }
    var notificationsOfferDismissed by rememberSaveable { mutableStateOf(false) }
    var backgroundOfferDismissed by rememberSaveable { mutableStateOf(false) }

    val requestLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        missing = RequiredPermissions.missingRequired(context)
    }
    val notificationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        notificationsOfferDismissed = true
    }
    val backgroundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        backgroundOfferDismissed = true
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                missing = RequiredPermissions.missingRequired(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    when {
        missing.isNotEmpty() -> PermissionsRationaleScreen(
            onRequest = { requestLauncher.launch(missing.toTypedArray()) },
        )

        !notificationsOfferDismissed &&
            !RequiredPermissions.hasNotifications(context) -> NotificationsOfferScreen(
            onAllow = { notificationsLauncher.launch(RequiredPermissions.notifications) },
            onNotNow = { notificationsOfferDismissed = true },
        )

        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            !backgroundOfferDismissed &&
            !RequiredPermissions.hasBackgroundLocation(context) -> BackgroundLocationOfferScreen(
            onAllow = { backgroundLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
            onNotNow = { backgroundOfferDismissed = true },
        )

        else -> content()
    }
}

@Composable
private fun PermissionsRationaleScreen(onRequest: () -> Unit) {

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIcon()
            Text(
                "Permissions needed",
                style = MaterialTheme.typography.headlineSmall,
            )
            Column(modifier = Modifier.padding(vertical = 16.dp)) {
                Text(
                    "• Location — to attach coordinates to beacons, pings and probes.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Button(onClick = onRequest) {
                Text("Grant permissions")
            }
        }
    }
}

@Composable
private fun NotificationsOfferScreen(onAllow: () -> Unit, onNotNow: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIcon()
            Text(
                "Notifications (optional)",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                "Shows the session status with Pause and Stop buttons in the notification " +
                    "shade. Sessions run fine without it, but you can only control them " +
                    "from inside the app.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            Button(onClick = onAllow, modifier = Modifier.padding(bottom = 8.dp)) {
                Text("Allow")
            }
            OutlinedButton(onClick = onNotNow) {
                Text("Not now")
            }
        }
    }
}

@Composable
private fun BackgroundLocationOfferScreen(onAllow: () -> Unit, onNotNow: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIcon()
            Text(
                "Background location (optional)",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                "Only needed if you want beaconing to keep working when the app isn't " +
                    "the active session anymore. Skip this if you always leave a session " +
                    "running in the foreground.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            Button(onClick = onAllow, modifier = Modifier.padding(bottom = 8.dp)) {
                Text("Allow")
            }
            OutlinedButton(onClick = onNotNow) {
                Text("Not now")
            }
        }
    }
}

// painterResource() can't load @mipmap/ic_launcher directly — it's an <adaptive-icon>
// (background + foreground layers), and painterResource only supports VectorDrawables
// and rasterized formats (PNG/JPG/WEBP), so it throws IllegalArgumentException at
// runtime. Going through PackageManager.getApplicationIcon() instead gets the same
// Drawable the launcher itself shows, with the adaptive-icon layers already composited
// by the platform, then it's rasterized to a Bitmap since Compose's Image needs either
// a Painter or an ImageBitmap, not an arbitrary Drawable.
@Composable
private fun AppIcon() {
    val context = LocalContext.current
    val bitmap = remember {
        val drawable = context.packageManager.getApplicationIcon(context.packageName)
        val width = drawable.intrinsicWidth.coerceAtLeast(1)
        val height = drawable.intrinsicHeight.coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(Canvas(bmp))
        bmp.asImageBitmap()
    }
    Image(
        bitmap = bitmap,
        contentDescription = null,
        modifier = Modifier
            .padding(bottom = 16.dp)
            .size(96.dp)
            .clip(RoundedCornerShape(20.dp)),
    )
}
