@file:OptIn(ExperimentalMaterial3Api::class)

package vn.tuvanban

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider

private fun openOrShare(ctx: Context, vm: AppViewModel, doc: Doc, share: Boolean) {
    val f = vm.attachmentFile(doc)
    if (f == null) {
        Toast.makeText(ctx, "Không tìm thấy file đính kèm.", Toast.LENGTH_SHORT).show()
        return
    }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
    val mime = doc.fileType?.takeIf { it.isNotEmpty() } ?: guessMime(f.name)
    val intent = if (share) {
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            "Chia sẻ văn bản",
        )
    } else {
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    try {
        ctx.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "Không có ứng dụng nào mở được loại file này.", Toast.LENGTH_LONG).show()
    }
}

@Composable
fun DetailScreen(vm: AppViewModel, id: String) {
    val doc = vm.docById(id)
    if (doc == null) {
        LaunchedEffect(Unit) { vm.back() }
        return
    }
    val ctx = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var relDialog by remember { mutableStateOf(false) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        if (uri != null) vm.saveAttachmentTo(doc, uri)
    }

    Scaffold(
        topBar = {
            BackTopBar("Chi tiết văn bản", onBack = { vm.back() }) {
                IconButton(onClick = { vm.push(Screen.Edit(doc.id)) }) { Icon(Icons.Filled.Edit, "Sửa") }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Xóa") }
            }
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(doc.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Brand)
            Text("Số ký hiệu: ${doc.code.ifEmpty { "Chưa cập nhật" }}", color = Muted)

            if (doc.hasFile) {
                Text("Đính kèm: ${doc.fileName ?: ""}", fontWeight = FontWeight.SemiBold)
                Button(
                    onClick = { openOrShare(ctx, vm, doc, share = false) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Brand),
                ) { Text("Xem toàn văn (ứng dụng mặc định)") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { saveLauncher.launch(makeDownloadName(doc)) }, modifier = Modifier.weight(1f)) { Text("Lưu về máy") }
                    OutlinedButton(onClick = { openOrShare(ctx, vm, doc, share = true) }, modifier = Modifier.weight(1f)) { Text("Chia sẻ") }
                }
            } else {
                Text("Văn bản này chưa có file đính kèm.", color = Muted)
            }

            InfoRow("Loại văn bản", doc.type)
            InfoRow("Lĩnh vực", doc.field)
            InfoRow("Cơ quan ban hành", doc.issuer)
            InfoRow("Ngày ban hành", formatDate(doc.date).takeIf { it != "---" } ?: "")
            InfoRow("Người ký", doc.signer)
            InfoRow("Chức vụ", doc.position)
            InfoRow("Ghi chú", doc.note)

            Text("Quan hệ với văn bản khác", fontWeight = FontWeight.SemiBold)
            val rels = vm.data.relations.filter { it.from == doc.id || it.to == doc.id }.mapNotNull { r ->
                val out = r.from == doc.id
                val other = vm.docById(if (out) r.to else r.from) ?: return@mapNotNull null
                val base = relLabel(r.type)
                val label = if (out) base else "Được ${base.lowercase()}"
                Triple(other, label, r)
            }
            if (rels.isEmpty()) Text("Chưa có liên kết", color = Muted)
            rels.forEach { (other, label, _) ->
                Column(Modifier.fillMaxWidth().clickable { vm.push(Screen.Detail(other.id)) }.padding(vertical = 4.dp)) {
                    Text(label, color = Muted, style = MaterialTheme.typography.labelMedium)
                    Text(other.code.ifEmpty { other.title }, color = Brand, fontWeight = FontWeight.SemiBold)
                    Text(other.title, maxLines = 2, style = MaterialTheme.typography.bodySmall)
                }
            }
            TextButton(onClick = { relDialog = true }) { Text("+ Quản lý liên kết") }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Xóa văn bản") },
            text = { Text("Chuyển văn bản này vào Thùng rác? Bạn vẫn có thể khôi phục sau đó.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.trashDoc(doc.id); vm.back() }) { Text("Xóa", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Hủy") } },
        )
    }
    if (relDialog) RelationsDialog(vm, doc) { relDialog = false }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column {
        Text(label, color = Muted, style = MaterialTheme.typography.labelMedium)
        Text(value.ifEmpty { "---" })
    }
}

@Composable
private fun RelationsDialog(vm: AppViewModel, doc: Doc, onDismiss: () -> Unit) {
    var typeKey by remember { mutableStateOf("related") }
    var outgoing by remember { mutableStateOf(true) }
    var filter by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<Doc?>(null) }
    var msg by remember { mutableStateOf("") }

    val flt = filter.trim().lowercase()
    val cands = vm.data.docs.filter { it.id != doc.id && (flt.isEmpty() || haystack(it).contains(flt)) }.take(15)
    val existing = vm.data.relations.filter { it.from == doc.id || it.to == doc.id }.mapNotNull { r ->
        val out = r.from == doc.id
        val other = vm.docById(if (out) r.to else r.from) ?: return@mapNotNull null
        Triple(r, if (out) relLabel(r.type) else "Được ${relLabel(r.type).lowercase()}", other)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Liên kết văn bản") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PickerField("Loại quan hệ", relLabel(typeKey), REL_TYPES.map { it.second }, "Liên quan") { sel ->
                    typeKey = REL_TYPES.firstOrNull { it.second == sel }?.first ?: "related"
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = outgoing, onClick = { outgoing = true }, label = { Text("Này → kia") })
                    FilterChip(selected = !outgoing, onClick = { outgoing = false }, label = { Text("Kia → này") })
                }
                OutlinedTextField(
                    value = filter, onValueChange = { filter = it; target = null },
                    label = { Text("Tìm văn bản đích") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                cands.forEach { c ->
                    Text(
                        (if (target?.id == c.id) "✓ " else "") + (c.code.ifEmpty { "-" }) + " — " + c.title,
                        maxLines = 2,
                        color = if (target?.id == c.id) Brand else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (target?.id == c.id) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.fillMaxWidth().clickable { target = c }.padding(vertical = 4.dp),
                    )
                }
                Button(
                    onClick = {
                        val t = target
                        if (t == null) msg = "Hãy chọn văn bản đích."
                        else {
                            val ok = if (outgoing) vm.addRelation(doc.id, t.id, typeKey) else vm.addRelation(t.id, doc.id, typeKey)
                            msg = if (ok) "Đã thêm liên kết." else "Liên kết này đã tồn tại."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Brand),
                ) { Text("Thêm liên kết") }
                if (msg.isNotEmpty()) Text(msg, color = Muted, style = MaterialTheme.typography.bodySmall)
                Text("Liên kết hiện có", fontWeight = FontWeight.SemiBold)
                if (existing.isEmpty()) Text("Chưa có liên kết nào.", color = Muted)
                existing.forEach { (r, label, other) ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("$label: ${other.code.ifEmpty { other.title }}", modifier = Modifier.weight(1f), maxLines = 2)
                        TextButton(onClick = { vm.removeRelation(r.id) }) { Text("Gỡ", color = Danger) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
    )
}
