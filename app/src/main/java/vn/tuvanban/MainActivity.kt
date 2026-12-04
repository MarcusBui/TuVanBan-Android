package vn.tuvanban

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.MaterialTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    // Updater trong app: chờ DownloadManager báo tải APK xong rồi nhờ
    // ViewModel mở trình cài đặt (xem AppUpdater.finishDownload).
    private var apkDownloadReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        apkDownloadReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                if (id >= 0) vm.onApkDownloadComplete(id)
            }
        }
        try {
            val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(apkDownloadReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(apkDownloadReceiver, filter)
            }
        } catch (ignored: Exception) {
        }
        setContent {
            TvbTheme {
                Surface(color = MaterialTheme.colorScheme.background) { AppRoot(vm) }
            }
        }
    }

    override fun onDestroy() {
        try {
            apkDownloadReceiver?.let { unregisterReceiver(it) }
        } catch (ignored: Exception) {
        }
        super.onDestroy()
    }
}

@Composable
fun AppRoot(vm: AppViewModel) {
    val ctx = LocalContext.current

    LaunchedEffect(vm.toast) {
        vm.toast?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
            vm.toast = null
        }
    }

    if (!vm.licensed) {
        ActivationScreen(vm)
    } else {
        BackHandler(enabled = vm.canGoBack()) { vm.back() }
        when (val top = vm.stack.last()) {
            Screen.Home -> HomeScreen(vm)
            is Screen.Detail -> DetailScreen(vm, top.id)
            is Screen.Edit -> EditScreen(vm, top.id)
            Screen.Trash -> TrashScreen(vm)
            Screen.Categories -> CategoriesScreen(vm)
            Screen.Backup -> BackupScreen(vm)
            Screen.OcrCheck -> OcrCheckScreen(vm)
        }
    }

    vm.infoDialog?.let { msg ->
        AlertDialog(
            onDismissRequest = { vm.infoDialog = null },
            title = { Text("Tủ văn bản") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { vm.infoDialog = null }) { Text("OK") } },
        )
    }
}
