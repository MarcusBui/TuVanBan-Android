@file:OptIn(ExperimentalMaterial3Api::class)

package vn.tuvanban

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val TITLES = listOf("Tất cả văn bản", "Quan trọng", "Thường dùng", "Khác")

@Composable
fun HomeScreen(vm: AppViewModel) {
    val items: List<Pair<String, ImageVector>> = listOf(
        "Tất cả" to Icons.Filled.Description,
        "Quan trọng" to Icons.Filled.Star,
        "Thường dùng" to Icons.Filled.Bookmark,
        "Khác" to Icons.Filled.MoreHoriz,
    )
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(TITLES[vm.tab], fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Brand, titleContentColor = Color.White),
            )
        },
        bottomBar = {
            NavigationBar {
                items.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = vm.tab == i,
                        onClick = { vm.tab = i },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (vm.tab < 3) {
                FloatingActionButton(onClick = { vm.push(Screen.Edit(null)) }, containerColor = Brand, contentColor = Color.White) {
                    Icon(Icons.Filled.Add, contentDescription = "Thêm văn bản")
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (vm.tab == 3) MoreScreen(vm) else DocList(vm)
        }
    }
}

@Composable
private fun DocList(vm: AppViewModel) {
    val list = vm.filtered()
    val data = vm.data
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = vm.query,
            onValueChange = { vm.query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            placeholder = { Text("Tìm số hiệu, trích yếu, nội dung...") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { FilterDropdown("Loại", vm.fType, data.types) { vm.fType = it } }
            item { FilterDropdown("Lĩnh vực", vm.fField, data.fields) { vm.fField = it } }
            item { FilterDropdown("Cơ quan", vm.fIssuer, data.issuers()) { vm.fIssuer = it } }
            item { FilterDropdown("Năm", vm.fYear, data.years()) { vm.fYear = it } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${list.size} văn bản", color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            if (vm.query.isNotEmpty() || vm.fType.isNotEmpty() || vm.fField.isNotEmpty() || vm.fIssuer.isNotEmpty() || vm.fYear.isNotEmpty()) {
                TextButton(onClick = { vm.clearFilters() }) { Text("Xóa bộ lọc") }
            }
        }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (data.docs.isEmpty()) "Kho tài liệu đang trống.\nBấm + để thêm văn bản." else "Không tìm thấy văn bản nào phù hợp.",
                    color = Muted,
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(list, key = { it.id }) { d ->
                    DocCard(d, onClick = { vm.push(Screen.Detail(d.id)) }, onStar = { vm.toggleStar(d.id) }, onFreq = { vm.toggleFrequent(d.id) })
                }
            }
        }
    }
}

@Composable
private fun DocCard(d: Doc, onClick: () -> Unit, onStar: () -> Unit, onFreq: () -> Unit) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(d.title, fontWeight = FontWeight.Bold, color = Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Chip(d.code.ifEmpty { "Chưa có số" }, Color(0xFFF1F3F2), Color(0xFF4B5563))
                    if (d.hasFile) Chip("Có file", BrandSoft, Brand)
                }
                val meta = listOf(d.type, d.field).filter { it.isNotEmpty() }.joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, color = Ink, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                val sub = listOf(d.issuer, formatDate(d.date).takeIf { it != "---" } ?: "").filter { it.isNotEmpty() }.joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column {
                IconButton(onClick = onStar) {
                    Icon(if (d.starred) Icons.Filled.Star else Icons.Outlined.StarBorder, "Quan trọng", tint = if (d.starred) Amber else Color(0xFFB0B5BC))
                }
                IconButton(onClick = onFreq) {
                    Icon(if (d.frequent) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder, "Thường dùng", tint = if (d.frequent) Blue else Color(0xFFB0B5BC))
                }
            }
        }
    }
}

@Composable
fun Chip(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(text, color = fg, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp), maxLines = 1)
    }
}

@Composable
private fun MoreScreen(vm: AppViewModel) {
    Column(Modifier.fillMaxSize()) {
        ListItem(
            headlineContent = { Text("Thùng rác") },
            supportingContent = { Text("${vm.data.trash.size} văn bản") },
            leadingContent = { Icon(Icons.Filled.Delete, null, tint = Danger) },
            modifier = Modifier.clickable { vm.push(Screen.Trash) },
        )
        ListItem(
            headlineContent = { Text("Danh mục loại văn bản & lĩnh vực") },
            leadingContent = { Icon(Icons.Filled.Folder, null, tint = Brand) },
            modifier = Modifier.clickable { vm.push(Screen.Categories) },
        )
        ListItem(
            headlineContent = { Text("Sao lưu / Khôi phục") },
            supportingContent = { Text("Tương thích với bản máy tính (ZIP, JSON)") },
            leadingContent = { Icon(Icons.Filled.Backup, null, tint = Brand) },
            modifier = Modifier.clickable { vm.push(Screen.Backup) },
        )
        ListItem(
            headlineContent = { Text("Bản quyền") },
            supportingContent = { Text(vm.licenseText.ifEmpty { "Chưa kích hoạt" }) },
            leadingContent = { Icon(Icons.Filled.Key, null, tint = Brand) },
        )
        ListItem(
            headlineContent = { Text("Mã máy này") },
            supportingContent = { Text(vm.machineCode) },
        )
    }
}
