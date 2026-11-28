@file:OptIn(ExperimentalMaterial3Api::class)

package vn.tuvanban

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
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
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---- Tiêu đề & trạng thái ----
            SectionCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusChip(doc.code.ifEmpty { "Chưa có số" }, ChipBg, Ink)
                    if (doc.type.isNotEmpty()) StatusChip(doc.type, BlueSoft, Blue)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { vm.toggleStar(doc.id) }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            if (doc.starred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            "Quan trọng",
                            tint = if (doc.starred) Amber else Muted,
                        )
                    }
                    IconButton(onClick = { vm.toggleFrequent(doc.id) }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            if (doc.frequent) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            "Thường dùng",
                            tint = if (doc.frequent) Blue else Muted,
                        )
                    }
                }
                Text(
                    doc.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Ink,
                )
            }

            // ---- File đính kèm ----
            SectionCard(title = "Tệp đính kèm") {
                if (doc.hasFile) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.AttachFile, contentDescription = null, tint = Brand, modifier = Modifier.size(18.dp))
                        Text(doc.fileName ?: "tep_dinh_kem", fontWeight = FontWeight.Medium, color = Ink)
                    }
                    Button(
                        onClick = { openOrShare(ctx, vm, doc, share = false) },
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Brand, contentColor = Color.White),
                    ) {
                        Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text("Xem toàn văn")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { saveLauncher.launch(makeDownloadName(doc)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Lưu về máy")
                        }
                        OutlinedButton(
                            onClick = { openOrShare(ctx, vm, doc, share = true) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Chia sẻ")
                        }
                    }
                } else {
                    Text("Văn bản này chưa có file đính kèm.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }

            // ---- Thông tin chi tiết ----
            SectionCard(title = "Thông tin chi tiết") {
                InfoRow("Loại văn bản", doc.type)
                HorizontalDivider(color = CardBorder.copy(alpha = 0.6f))
                InfoRow("Lĩnh vực", doc.field)
                HorizontalDivider(color = CardBorder.copy(alpha = 0.6f))
                InfoRow("Cơ quan ban hành", doc.issuer)
                HorizontalDivider(color = CardBorder.copy(alpha = 0.6f))
                InfoRow("Ngày ban hành", formatDate(doc.date).takeIf { it != "---" } ?: "")
                HorizontalDivider(color = CardBorder.copy(alpha = 0.6f))
                InfoRow("Người ký", doc.signer)
                HorizontalDivider(color = CardBorder.copy(alpha = 0.6f))
                InfoRow("Chức vụ", doc.position)
                if (doc.note.isNotEmpty()) {
                    HorizontalDivider(color = CardBorder.copy(alpha = 0.6f))
                    InfoRow("Ghi chú", doc.note)
                }
            }

            // ---- Liên kết ----
            SectionCard(title = "Văn bản liên quan") {
                val rels = vm.data.relations.filter { it.from == doc.id || it.to == doc.id }.mapNotNull { r ->
                    val out = r.from == doc.id
                    val other = vm.docById(if (out) r.to else r.from) ?: return@mapNotNull null
                    val base = relLabel(r.type)
                    val label = if (out) base else "Được ${base.lowercase()}"
                    Triple(other, label, r)
                }
                if (rels.isEmpty()) {
                    Text("Chưa có liên kết nào.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                rels.forEach { (other, label, _) ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { vm.push(Screen.Detail(other.id)) },
                        shape = RoundedCornerShape(10.dp),
                        color = ChipBg,
                        border = BorderStroke(1.dp, CardBorder),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Filled.Link, contentDescription = null, tint = Brand, modifier = Modifier.size(14.dp))
                                Text(label, color = Brand, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Text(other.code.ifEmpty { other.title }, color = Ink, fontWeight = FontWeight.SemiBold)
                            Text(other.title, maxLines = 2, style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                    }
                }
                OutlinedButton(
                    onClick = { relDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("+ Quản lý liên kết")
                }
            }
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
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
        Text(value.ifEmpty { "---" }, color = if (value.isEmpty()) Muted else Ink, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun RelationsDialog(vm: AppViewModel, doc: Doc, onDismiss: () -> Unit) {
    var typeKey by remember { mutableStateOf("related") }
    var outgoing by remember { mutableStateOf(true) }
    var filter by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<Doc?>(null) }
    var msg by remember { mutableStateOf("") }

    val flt = foldVi(filter.trim())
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
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("$label: ${other.code.ifEmpty { other.title }}", modifier = Modifier.weight(1f), maxLines = 2)
                        TextButton(onClick = { vm.removeRelation(r.id) }) { Text("Gỡ", color = Danger) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
    )
}
