package vn.tuvanban

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material3.MaterialTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TvbTheme {
                val vm: AppViewModel = viewModel()
                Surface(color = MaterialTheme.colorScheme.background) { AppRoot(vm) }
            }
        }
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
