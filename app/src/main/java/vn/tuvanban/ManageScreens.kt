@file:OptIn(ExperimentalMaterial3Api::class)

package vn.tuvanban

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// ====================================================================== Thùng rác

@Composable
fun TrashScreen(vm: AppViewModel) {
    var restoreAsk by remember { mutableStateOf<Doc?>(null) }
    var purgeAsk by remember { mutableStateOf<Doc?>(null) }
    var emptyAsk by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val trash by vm.trashDocs.collectAsState()

    Scaffold(
        topBar = {
            BackTopBar("Thùng rác", onBack = { vm.back() }) {
                if (trash.isNotEmpty()) TextButton(onClick = { emptyAsk = true }) { Text("DỌN SẠCH", color = Color.White, fontWeight = FontWeight.Bold) }
            }
        },
    ) { pad ->
        if (trash.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.DeleteOutline,
                title = "Thùng rác đang trống",
                subtitle = "Các văn bản đã xóa tạm sẽ hiển thị tại đây.",
                modifier = Modifier.padding(pad),
            )
        } else {
            LazyColumn(
                Modifier.padding(pad).fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(trash, key = { it.id }) { d ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        border = BorderStroke(1.dp, CardBorder),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusChip(d.code.ifEmpty { "Chưa có số" }, ChipBg, Ink)
                                val del = (d.deletedAt ?: "").take(10)
                                if (del.isNotEmpty()) StatusChip("Xóa ${isoToVn(del).ifEmpty { del }}", DangerSoft, Danger)
                            }
                            Text(d.title, fontWeight = FontWeight.SemiBold, color = Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            if (vm.findDuplicate(d.code, d.id) != null) restoreAsk = d else vm.restoreDoc(d.id)
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("Khôi phục")
                                }
                                OutlinedButton(
                                    onClick = { purgeAsk = d },
                                    shape = RoundedCornerShape(10.dp),
                                ) { Text("Xóa vĩnh viễn", color = Danger) }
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
    val types by vm.types.collectAsState()
    val fields by vm.fields.collectAsState()

    Scaffold(topBar = { BackTopBar("Danh mục", onBack = { vm.back() }) }) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            for (isType in listOf(true, false)) {
                val list = if (isType) types else fields
                SectionCard {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (isType) "LOẠI VĂN BẢN" else "LĨNH VỰC",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Brand,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { dialog = CatDialog.Add(isType) }) { Text("+ Thêm", fontWeight = FontWeight.Bold) }
                    }
                    list.forEachIndexed { idx, name ->
                        if (idx > 0) HorizontalDivider(color = CardBorder.copy(alpha = 0.6f))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, color = Ink, modifier = Modifier.weight(1f))
                            StatusChip("${vm.usageCount(isType, name)}", ChipBg, Muted)
                            IconButton(onClick = { dialog = CatDialog.Rename(isType, name) }) {
                                Icon(Icons.Filled.Edit, "Đổi tên", tint = Muted, modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { dialog = CatDialog.Delete(isType, name) }) {
                                Icon(Icons.Filled.Delete, "Xóa", tint = Danger, modifier = Modifier.size(18.dp))
                            }
                        }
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
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Định dạng sao lưu tương thích hoàn toàn với bản máy tính và bản HTML cũ.",
                color = Muted,
                style = MaterialTheme.typography.bodyMedium,
            )

            SectionCard(title = "Sao lưu dữ liệu") {
                Text("Lần sao lưu gần nhất: ${vm.lastBackupText()}", color = Muted, style = MaterialTheme.typography.bodySmall)
                Button(
                    onClick = { zipLauncher.launch("TuVanBan_Backup_${todayStamp()}.zip") },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Brand, contentColor = Color.White),
                ) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Sao lưu thông minh (.zip, kèm file)")
                }
                OutlinedButton(
                    onClick = { jsonLauncher.launch("TuVanBan_Backup_${todayStamp()}.json") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("Sao lưu JSON")
                }
            }

            SectionCard(title = "Khôi phục / Nhập từ máy tính") {
                ModeOption(
                    selected = !overwrite,
                    title = "Gộp vào kho hiện tại",
                    subtitle = "Giữ dữ liệu đang có, bỏ qua văn bản trùng số/ký hiệu.",
                    onClick = { overwrite = false },
                )
                ModeOption(
                    selected = overwrite,
                    title = "Ghi đè toàn bộ kho hiện tại",
                    subtitle = "Xóa dữ liệu và file đính kèm đang có trước khi nhập.",
                    onClick = { overwrite = true },
                )
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Chọn file sao lưu (.zip / .json)...")
                }
            }

            if (vm.busy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = Brand)
                    Text("Đang xử lý, vui lòng đợi...", color = Muted)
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

@Composable
private fun ModeOption(selected: Boolean, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
        shape = RoundedCornerShape(10.dp),
        color = if (selected) BrandSoft else ChipBg,
        border = BorderStroke(1.dp, if (selected) Brand.copy(alpha = 0.4f) else CardBorder),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = selected, onClick = onClick)
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = Ink)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
            }
        }
    }
}

// ====================================================================== Kiểm tra nhận diện (OCR)

@Composable
fun OcrCheckScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<OcrCheck>?>(null) }
    // Lỗi nhận diện gần nhất (ghi lại khi nhận diện thật thất bại) — để
    // user chụp màn này là biết ngay gãy ở đâu, khỏi đoán.
    var lastError by remember { mutableStateOf<LastOcrError?>(null) }
    // Thử nhận diện trên file thật, từng bước.
    var probeRunning by remember { mutableStateOf(false) }
    var probeSteps by remember { mutableStateOf<List<OcrProbeStep>?>(null) }
    var probeError by remember { mutableStateOf("") }
    // Ép OCR: bỏ qua text layer, chạy thẳng Tesseract → ML Kit — để kiểm
    // tra OCR thật trên file mà text layer đủ chữ nhưng nhận diện thật vẫn
    // lỗi (vd NQ 04/2025), xem mã lỗi p5.* là của engine nào.
    var probeForceOcr by remember { mutableStateOf(false) }
    val probePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            probeRunning = true
            probeSteps = null
            probeError = ""
            vm.probeOcrFile(uri, probeForceOcr) { r ->
                r.onSuccess { probeSteps = it }.onFailure { probeError = it.message ?: "Lỗi không rõ" }
                probeRunning = false
            }
        }
    }

    // File của lần lỗi gần nhất còn lấy được để thử lại mà không cần chọn
    // lại (bản copy giữ lại khi nhận diện lỗi, hoặc file đính kèm của văn
    // bản đã lưu) — null thì ẩn nút thử lại.
    val lastErr = lastError
    val lastFailed = lastErr?.let { vm.resolveLastFailedFile(it) }

    fun run() {
        if (running) return
        running = true
        scope.launch {
            results = runOcrDiagnostics(ctx.applicationContext)
            lastError = OcrFailureLog.load(ctx.applicationContext)
            running = false
        }
    }
    LaunchedEffect(Unit) { run() }

    Scaffold(topBar = { BackTopBar("Kiểm tra nhận diện", onBack = { vm.back() }) }) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Kiểm tra các bộ phận nhận diện (OCR) trên máy này. Nếu có mục nào " +
                    "báo lỗi, chụp màn hình này gửi lại để được hỗ trợ.",
                color = Muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (running && results == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = Brand)
                    Text("Đang kiểm tra...", color = Muted)
                }
            }
            results?.let { list ->
                SectionCard(title = "Kết quả kiểm tra") {
                    list.forEachIndexed { idx, r ->
                        if (idx > 0) HorizontalDivider(color = CardBorder.copy(alpha = 0.6f))
                        OcrResultRow(r.ok, r.label, r.detail)
                    }
                }
            }
            OutlinedButton(
                onClick = { run() },
                enabled = !running,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(if (running) "Đang kiểm tra..." else "Kiểm tra lại")
            }

            SectionCard(title = "Lỗi nhận diện gần nhất") {
                val err = lastError
                if (err == null) {
                    Text(
                        "Chưa ghi nhận lần nhận diện nào bị lỗi.",
                        color = Muted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text("File: ${err.fileName}", fontWeight = FontWeight.SemiBold, color = Ink)
                    Text(
                        "Lúc: ${formatOcrTime(err.timeMs)}  •  Gãy ở: ${err.stage}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                    // Kết quả bước text layer của lần nhận diện thật — để
                    // đối chiếu với probe (đường thật có lấy được layer
                    // không, hay đã phải OCR lại).
                    if (err.layerInfo.isNotEmpty()) {
                        Text(
                            "Text layer: ${err.layerInfo}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = DangerSoft,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            // Lỗi cả 2 engine thì hiện đủ lý do từng engine
                            // (lấy từ OcrEnginesFailedException) để nhìn là
                            // biết mã lỗi thuộc về engine nào; lỗi khác thì
                            // hiện câu chi tiết duy nhất như cũ.
                            if (err.tessReason.isNotBlank() || err.mlReason.isNotBlank()) {
                                Text(
                                    "Tesseract: ${err.tessReason.ifBlank { "không chạy/không lỗi" }}",
                                    color = Danger,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Text(
                                    "ML Kit: ${err.mlReason.ifBlank { "không chạy/không lỗi" }}",
                                    color = Danger,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            } else {
                                Text(
                                    err.detail,
                                    color = Danger,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }

            SectionCard(title = "Thử nhận diện trên file thật") {
                Text(
                    "Chọn 1 file PDF để chạy thử từng bước: text layer → Tesseract → " +
                        "ML Kit. Khác với kiểm tra ở trên (chỉ hỏi engine có khởi động " +
                        "được không), đây là chạy OCR thật trên file nên mới thấy gãy ở bước nào. " +
                        "Bật 'ép OCR' để bỏ qua text layer và chạy thẳng Tesseract → ML Kit — " +
                        "dùng khi text layer đủ chữ mà nhận diện thật vẫn lỗi, để xem OCR có " +
                        "chạy được trên file không và mã lỗi là của engine nào.",
                    color = Muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = probeForceOcr, onCheckedChange = { probeForceOcr = it })
                    Text(
                        "Bỏ qua text layer, OCR luôn (ép OCR)",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                OutlinedButton(
                    // Lọc "*/*" như picker của form Thêm/Sửa văn bản (EditScreen):
                    // lọc "application/pdf" làm trình chọn file XÁM file PDF mà
                    // provider báo MIME khác — thường gặp "application/octet-stream"
                    // với file tải từ Zalo/Telegram hoặc tên có dấu/nhiều dấu chấm
                    // (vd "Nghị quyết 04.2025.NQ-HĐTP_30.09.2025.pdf"): user thấy
                    // file trong danh sách mà không bấm chọn được. Đuôi .pdf đã
                    // được kiểm tra trong code (runOcrProbe) nên không mất gì.
                    onClick = { probePicker.launch(arrayOf("*/*")) },
                    enabled = !probeRunning,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(if (probeRunning) "Đang thử từng bước..." else "Chọn file PDF để thử...")
                }
                if (lastErr != null && lastFailed != null) {
                    OutlinedButton(
                        onClick = {
                            probeRunning = true
                            probeSteps = null
                            probeError = ""
                            vm.probeLastFailed(lastErr, probeForceOcr) { r ->
                                r.onSuccess { probeSteps = it }.onFailure { probeError = it.message ?: "Lỗi không rõ" }
                                probeRunning = false
                            }
                        },
                        enabled = !probeRunning,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("Thử lại file lỗi gần nhất")
                    }
                }
                if (probeRunning) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = Brand)
                        Text("Đang chạy thử, vui lòng đợi...", color = Muted)
                    }
                }
                if (probeError.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = DangerSoft,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            probeError,
                            color = Danger,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                probeSteps?.let { steps ->
                    steps.forEachIndexed { idx, s ->
                        if (idx > 0) HorizontalDivider(color = CardBorder.copy(alpha = 0.6f))
                        OcrResultRow(s.ok, s.label, s.detail)
                    }
                }
            }
        }
    }
}

/** Một dòng kết quả chẩn đoán / thử nhận diện: icon ✓/✗ + nhãn + chi tiết. */
@Composable
private fun OcrResultRow(ok: Boolean, label: String, detail: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            if (ok) Icons.Filled.CheckCircle else Icons.Filled.Error,
            contentDescription = null,
            tint = if (ok) Brand else Danger,
            modifier = Modifier.size(22.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.SemiBold, color = Ink)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}
