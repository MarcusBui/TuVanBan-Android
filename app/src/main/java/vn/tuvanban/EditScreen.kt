@file:OptIn(ExperimentalMaterial3Api::class)

package vn.tuvanban

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun EditScreen(vm: AppViewModel, id: String?) {
    val old = id?.let { vm.docById(it) }
    if (id != null && old == null) {
        LaunchedEffect(Unit) { vm.back() }
        return
    }
    var code by remember(id) { mutableStateOf(old?.code ?: "") }
    var title by remember(id) { mutableStateOf(old?.title ?: "") }
    var type by remember(id) { mutableStateOf(old?.type ?: "") }
    var field by remember(id) { mutableStateOf(old?.field ?: "") }
    var issuer by remember(id) { mutableStateOf(old?.issuer ?: "") }
    var signer by remember(id) { mutableStateOf(old?.signer ?: "") }
    var position by remember(id) { mutableStateOf(old?.position ?: "") }
    var date by remember(id) {
        mutableStateOf(if (old != null) isoToVn(old.date) else LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")))
    }
    var note by remember(id) { mutableStateOf(old?.note ?: "") }
    var newFile by remember(id) { mutableStateOf<Uri?>(null) }
    var newFileName by remember(id) { mutableStateOf("") }
    var removeFile by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableStateOf("") }
    var dup by remember(id) { mutableStateOf<Doc?>(null) }
    var saving by remember(id) { mutableStateOf(false) }

    // ---- nhận diện nội dung file (OCR) ----
    var autoOcr by remember { mutableStateOf(true) }
    var dateIsDefault by remember(id) { mutableStateOf(old == null) }
    var ocrNote by remember(id) { mutableStateOf("") }
    var ocrErr by remember(id) { mutableStateOf(false) }
    var ocrText by remember(id) { mutableStateOf("") }
    var showOcrText by remember(id) { mutableStateOf(false) }

    fun applyAnalysis(a: Analysis, overwrite: Boolean) {
        val p = a.fields
        val done = mutableListOf<String>()
        fun pick(cur: String, v: String?, label: String): String? {
            if (v != null && v.isNotBlank() && (overwrite || cur.isBlank())) {
                done.add(label)
                return v
            }
            return null
        }
        pick(code, p.code, "số/ký hiệu")?.let { code = it }
        pick(title, p.title, "trích yếu")?.let { title = it }
        pick(type, p.docType, "loại")?.let { type = it }
        pick(issuer, p.issuer, "cơ quan")?.let { issuer = it }
        pick(signer, p.signer, "người ký")?.let { signer = it }
        pick(position, p.position, "chức vụ")?.let { position = it }
        p.date?.let { iso ->
            if (overwrite || date.isBlank() || dateIsDefault) {
                date = isoToVn(iso)
                dateIsDefault = false
                done.add("ngày ban hành")
            }
        }
        ocrText = a.text
        ocrErr = done.isEmpty()
        ocrNote = if (done.isEmpty()) {
            "Đã đọc file (${a.method}) nhưng chưa nhận ra thông tin nào – hãy nhập tay."
        } else {
            "Đã nhận diện bằng ${a.method} và điền: ${done.joinToString(", ")}. Hãy kiểm tra lại trước khi lưu."
        }
    }

    fun runOcr(uri: Uri?, overwrite: Boolean) {
        ocrErr = false
        ocrNote = "Đang đọc nội dung file..."
        val cb: (Result<Analysis>) -> Unit = { r ->
            r.onSuccess { applyAnalysis(it, overwrite) }.onFailure {
                ocrErr = true
                ocrNote = it.message ?: "Không nhận diện được file này."
            }
        }
        if (uri != null) vm.analyzeUri(uri, cb) else if (old != null) vm.analyzeExisting(old, cb)
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            newFile = uri
            newFileName = vm.displayName(uri)
            removeFile = false
            if (autoOcr) runOcr(uri, false)
        }
    }

    fun doSave() {
        if (saving) return
        saving = true
        vm.saveDoc(Draft(id, code, title, type, field, issuer, signer, position, date, note, newFile, removeFile)) {
            vm.back()
        }
    }

    fun trySave() {
        if (title.isBlank()) { error = "Vui lòng nhập tên văn bản / trích yếu."; return }
        if (vnToIso(date) == null) { error = "Ngày ban hành không hợp lệ. Hãy nhập dạng dd/mm/yyyy (ví dụ 21/01/2009)."; return }
        error = ""
        val d = vm.findDuplicate(code, id)
        if (d != null) { dup = d; return }
        doSave()
    }

    val shownFile = when {
        newFile != null -> newFileName
        old?.hasFile == true && !removeFile -> old.fileName ?: ""
        else -> ""
    }

    Scaffold(
        topBar = {
            BackTopBar(if (id == null) "Thêm văn bản mới" else "Chỉnh sửa văn bản", onBack = { vm.back() }) {
                TextButton(onClick = { trySave() }, enabled = !saving) {
                    Text("LƯU", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold)
                }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(code, { code = it }, label = { Text("Số / ký hiệu") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(title, { title = it }, label = { Text("Tên văn bản / Trích yếu *") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            PickerField("Loại văn bản", type, vm.data.types, "(chưa chọn)") { type = it }
            PickerField("Lĩnh vực", field, vm.data.fields, "(chưa chọn)") { field = it }
            OutlinedTextField(issuer, { issuer = it }, label = { Text("Cơ quan ban hành") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            val issuers = vm.data.issuers()
            if (issuers.isNotEmpty()) {
                PickerField("Gợi ý cơ quan đã dùng", "", issuers, "Chọn nhanh từ danh sách") { if (it.isNotEmpty()) issuer = it }
            }
            OutlinedTextField(signer, { signer = it }, label = { Text("Người ký") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(position, { position = it }, label = { Text("Chức vụ") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                date, { date = maskDate(it); dateIsDefault = false },
                label = { Text("Ngày ban hành (dd/mm/yyyy)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(note, { note = it }, label = { Text("Ghi chú") }, minLines = 3, modifier = Modifier.fillMaxWidth())

            Text("File đính kèm", style = MaterialTheme.typography.labelMedium, color = Muted)
            Text(shownFile.ifEmpty { "(chưa có)" })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Chọn file...") }
                if (shownFile.isNotEmpty()) {
                    OutlinedButton(onClick = { newFile = null; removeFile = true }) { Text("Gỡ file", color = Danger) }
                }
            }
            if (shownFile.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = autoOcr, onCheckedChange = { autoOcr = it })
                    Text("Tự nhận diện & điền thông tin khi chọn file", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(
                    onClick = { runOcr(newFile, true) },
                    enabled = !vm.ocrBusy && (newFile != null || (old?.hasFile == true && !removeFile)),
                ) { Text("Nhận diện lại từ file (ghi đè)") }
            }
            if (vm.ocrBusy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.padding(2.dp))
                    Text("Đang đọc nội dung file...", color = Muted)
                }
            } else if (ocrNote.isNotEmpty()) {
                Text(ocrNote, color = if (ocrErr) Danger else Brand, style = MaterialTheme.typography.bodySmall)
            }
            if (ocrText.isNotEmpty()) {
                TextButton(onClick = { showOcrText = !showOcrText }) { Text(if (showOcrText) "Ẩn văn bản đọc được" else "Xem văn bản đọc được từ file") }
                if (showOcrText) Text(ocrText.take(3000), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            if (error.isNotEmpty()) Text(error, color = Danger)
            Button(
                onClick = { trySave() },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Brand),
            ) { Text(if (saving) "Đang lưu..." else "Lưu văn bản") }
        }
    }

    val d = dup
    if (d != null) {
        AlertDialog(
            onDismissRequest = { dup = null },
            title = { Text("Trùng số/ký hiệu") },
            text = { Text("Đã có văn bản mang số/ký hiệu \"${code.trim()}\".\n\nVăn bản hiện có: ${d.title}\n\nBạn vẫn muốn lưu văn bản này?") },
            confirmButton = { TextButton(onClick = { dup = null; doSave() }) { Text("Vẫn lưu") } },
            dismissButton = { TextButton(onClick = { dup = null }) { Text("Hủy") } },
        )
    }
}
