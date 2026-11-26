@file:OptIn(ExperimentalMaterial3Api::class)

package vn.tuvanban

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// ====================================================================== Thùng rác

@Composable
fun TrashScreen(vm: AppViewModel) {
    var restoreAsk by remember { mutableStateOf<Doc?>(null) }
    var purgeAsk by remember { mutableStateOf<Doc?>(null) }
    var emptyAsk by remember { mutableStateOf(false) }
    val trash = vm.data.trash

    Scaffold(
        topBar = {
            BackTopBar("Thùng rác", onBack = { vm.back() }) {
                if (trash.isNotEmpty()) TextButton(onClick = { emptyAsk = true }) { Text("DỌN SẠCH", color = Color.White) }
            }
        },
    ) { pad ->
        if (trash.isEmpty()) {
            Column(Modifier.padding(pad).fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Thùng rác đang trống.", color = Muted)
            }
        } else {
            LazyColumn(
                Modifier.padding(pad),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(trash, key = { it.id }) { d ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(d.title, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${d.code.ifEmpty { "Chưa có số" }} · Xóa ${(d.deletedAt ?: "").take(10)}",
                                color = Muted, style = MaterialTheme.typography.bodySmall,
                            )
                            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    if (vm.findDuplicate(d.code, d.id) != null) restoreAsk = d else vm.restoreDoc(d.id)
                                }) { Text("Khôi phục") }
                                OutlinedButton(onClick = { purgeAsk = d }) { Text("Xóa vĩnh viễn", color = Danger) }
                            }
                        }
                    }
                }
            }
        }
    }

    restoreAsk?.let { d ->
        AlertDialog(
            onDismissRequest = { restoreAsk = null },
            title = { Text("Trùng số/ký hiệu") },
            text = { Text("Trong kho đã có văn bản cùng số/ký hiệu \"${d.code}\". Bạn vẫn muốn khôi phục?") },
            confirmButton = { TextButton(onClick = { restoreAsk = null; vm.restoreDoc(d.id) }) { Text("Khôi phục") } },
            dismissButton = { TextButton(onClick = { restoreAsk = null }) { Text("Hủy") } },
        )
    }
    purgeAsk?.let { d ->
        AlertDialog(
            onDismissRequest = { purgeAsk = null },
            title = { Text("Xóa vĩnh viễn") },
            text = { Text("Xóa vĩnh viễn văn bản này? Không thể hoàn tác.") },
            confirmButton = { TextButton(onClick = { purgeAsk = null; vm.purgeDoc(d.id) }) { Text("Xóa", color = Danger) } },
            dismissButton = { TextButton(onClick = { purgeAsk = null }) { Text("Hủy") } },
        )
    }
    if (emptyAsk) {
        AlertDialog(
            onDismissRequest = { emptyAsk = false },
            title = { Text("Dọn thùng rác") },
            text = { Text("Xóa vĩnh viễn toàn bộ thùng rác?") },
            confirmButton = { TextButton(onClick = { emptyAsk = false; vm.emptyTrash() }) { Text("Dọn sạch", color = Danger) } },
            dismissButton = { TextButton(onClick = { emptyAsk = false }) { Text("Hủy") } },
        )
    }
}

// ====================================================================== Danh mục

private sealed interface CatDialog {
    data class Add(val isType: Boolean) : CatDialog
    data class Rename(val isType: Boolean, val old: String) : CatDialog
    data class Delete(val isType: Boolean, val name: String) : CatDialog
}

@Composable
fun CategoriesScreen(vm: AppViewModel) {
    var dialog by remember { mutableStateOf<CatDialog?>(null) }

    Scaffold(topBar = { BackTopBar("Danh mục", onBack = { vm.back() }) }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
            for (isType in listOf(true, false)) {
                val list = if (isType) vm.data.types else vm.data.fields
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (isType) "LOẠI VĂN BẢN" else "LĨNH VỰC",
                            fontWeight = FontWeight.Bold, color = Brand, modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { dialog = CatDialog.Add(isType) }) { Text("+ Thêm") }
                    }
                }
                items(list, key = { (if (isType) "t:" else "f:") + it }) { name ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("$name  (${vm.usageCount(isType, name)})", modifier = Modifier.weight(1f))
                        IconButton(onClick = { dialog = CatDialog.Rename(isType, name) }) { Icon(Icons.Filled.Edit, "Đổi tên") }
                        IconButton(onClick = { dialog = CatDialog.Delete(isType, name) }) { Icon(Icons.Filled.Delete, "Xóa", tint = Danger) }
                    }
                }
            }
        }
    }

    when (val dlg = dialog) {
        is CatDialog.Add -> NameDialog(
            title = if (dlg.isType) "Thêm loại văn bản" else "Thêm lĩnh vực",
            initial = "",
            onConfirm = { vm.addCategory(dlg.isType, it) },
            onDismiss = { dialog = null },
        )
        is CatDialog.Rename -> NameDialog(
            title = "Đổi tên",
            initial = dlg.old,
            onConfirm = { vm.renameCategory(dlg.isType, dlg.old, it) },
            onDismiss = { dialog = null },
        )
        is CatDialog.Delete -> {
            val n = vm.usageCount(dlg.isType, dlg.name)
            val label = if (dlg.isType) "loại văn bản" else "lĩnh vực"
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("Xóa khỏi danh mục") },
                text = {
                    Text("Xóa $label \"${dlg.name}\" khỏi danh mục?" + if (n > 0) " Hiện có $n văn bản đang dùng mục này, các văn bản đó sẽ để trống $label." else "")
                },
                confirmButton = { TextButton(onClick = { vm.deleteCategory(dlg.isType, dlg.name); dialog = null }) { Text("Xóa", color = Danger) } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Hủy") } },
            )
        }
        null -> {}
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onConfirm: (String) -> Boolean, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var err by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(text, { text = it; err = "" }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (err.isNotEmpty()) Text(err, color = Danger, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { if (onConfirm(text)) onDismiss() else err = "Tên trống hoặc đã tồn tại trong danh mục." }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } },
    )
}

// ====================================================================== Sao lưu / khôi phục

@Composable
fun BackupScreen(vm: AppViewModel) {
    var overwrite by remember { mutableStateOf(false) }
    var overwriteAsk by remember { mutableStateOf<android.net.Uri?>(null) }

    val zipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportBackup(uri, zip = true)
    }
    val jsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportBackup(uri, zip = false)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            if (overwrite) overwriteAsk = uri else vm.importBackup(uri, ImportMode.Merge)
        }
    }

    Scaffold(topBar = { BackTopBar("Sao lưu / Khôi phục", onBack = { vm.back() }) }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Định dạng sao lưu tương thích với bản máy tính và bản HTML cũ: sao lưu ở máy này, khôi phục ở máy kia (và ngược lại).", color = Muted)
            Text("SAO LƯU", fontWeight = FontWeight.Bold, color = Brand)
            Button(
                onClick = { zipLauncher.launch("TuVanBan_Backup_${todayStamp()}.zip") },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Brand),
            ) { Text("Sao lưu thông minh (.zip, kèm file đính kèm)") }
            OutlinedButton(onClick = { jsonLauncher.launch("TuVanBan_Backup_${todayStamp()}.json") }, modifier = Modifier.fillMaxWidth()) {
                Text("Sao lưu JSON")
            }
            Text("KHÔI PHỤC / NHẬP TỪ MÁY TÍNH", fontWeight = FontWeight.Bold, color = Brand, modifier = Modifier.padding(top = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = !overwrite, onClick = { overwrite = false })
                Text("GỘP vào kho hiện tại, bỏ qua văn bản trùng số/ký hiệu", modifier = Modifier.weight(1f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = overwrite, onClick = { overwrite = true })
                Text("GHI ĐÈ toàn bộ kho hiện tại (xóa dữ liệu và file đính kèm đang có)", modifier = Modifier.weight(1f))
            }
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text("Chọn file sao lưu (.zip / .json)...")
            }
            if (vm.busy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                    Text("Đang xử lý, vui lòng đợi...")
                }
            }
        }
    }

    overwriteAsk?.let { uri ->
        AlertDialog(
            onDismissRequest = { overwriteAsk = null },
            title = { Text("Ghi đè") },
            text = { Text("GHI ĐÈ sẽ thay thế toàn bộ dữ liệu hiện tại và file đính kèm. Tiếp tục?") },
            confirmButton = { TextButton(onClick = { overwriteAsk = null; vm.importBackup(uri, ImportMode.Overwrite) }) { Text("Ghi đè", color = Danger) } },
            dismissButton = { TextButton(onClick = { overwriteAsk = null }) { Text("Hủy") } },
        )
    }
}
