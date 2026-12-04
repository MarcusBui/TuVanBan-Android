@file:OptIn(ExperimentalMaterial3Api::class)

package vn.tuvanban

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val TITLES = listOf("Tủ văn bản", "Quan trọng", "Thường dùng", "Quản lý & Khác")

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
                title = {
                    Column {
                        Text(TITLES[vm.tab], fontWeight = FontWeight.Bold)
                        if (vm.tab < 3) {
                            val docCount by vm.docCount.collectAsState()
                            Text(
                                "Kho lưu trữ: $docCount văn bản",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.8f),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Brand, titleContentColor = Color.White),
            )
        },
        bottomBar = {
            Column {
                HorizontalDivider(color = CardBorder)
                NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
                    items.forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(
                            selected = vm.tab == i,
                            onClick = { vm.tab = i },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label, maxLines = 1, fontWeight = if (vm.tab == i) FontWeight.SemiBold else FontWeight.Normal) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Brand,
                                selectedTextColor = Brand,
                                indicatorColor = BrandSoft,
                                unselectedIconColor = Muted,
                                unselectedTextColor = Muted,
                            ),
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (vm.tab < 3) {
                FloatingActionButton(
                    onClick = { vm.push(Screen.Edit(null)) },
                    containerColor = Brand,
                    contentColor = Color.White,
                    shape = RoundedCornerShape(16.dp),
                ) {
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
    val lazyDocs = vm.pagedDocs.collectAsLazyPagingItems()
    val types by vm.types.collectAsState()
    val fields by vm.fields.collectAsState()
    val issuers by vm.issuersList.collectAsState()
    val years by vm.yearsList.collectAsState()
    val docCount by vm.docCount.collectAsState()
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = vm.query,
            onValueChange = { vm.query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            placeholder = { Text("Tìm số hiệu, trích yếu (có/không dấu)...", color = Muted) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Muted) },
            trailingIcon = {
                if (vm.query.isNotEmpty()) {
                    IconButton(onClick = { vm.query = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = "Xóa từ khóa", tint = Muted)
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                unfocusedBorderColor = CardBorder,
                focusedBorderColor = Brand,
            ),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { SortDropdown(vm.sortOrder) { vm.sortOrder = it } }
            item { FilterDropdown("Loại", vm.fType, types) { vm.fType = it } }
            item { FilterDropdown("Lĩnh vực", vm.fField, fields) { vm.fField = it } }
            item { FilterDropdown("Cơ quan", vm.fIssuer, issuers) { vm.fIssuer = it } }
            item { FilterDropdown("Năm", vm.fYear, years) { vm.fYear = it } }
        }

        if (vm.needsBackupReminder()) {
            BackupReminderBanner(
                onBackup = { vm.push(Screen.Backup) },
                onDismiss = { vm.backupReminderDismissed = true },
            )
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Hiển thị ${lazyDocs.itemCount} văn bản",
                color = Muted,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            if (vm.hasActiveFilters()) {
                TextButton(onClick = { vm.clearFilters() }) { Text("Xóa bộ lọc", color = Brand) }
            }
        }
        val isEmpty = lazyDocs.loadState.refresh is LoadState.NotLoading && lazyDocs.itemCount == 0
        if (isEmpty) {
            EmptyState(
                icon = Icons.Filled.Description,
                title = if (docCount == 0) "Kho tài liệu đang trống" else "Không tìm thấy văn bản phù hợp",
                subtitle = if (docCount == 0) "Bấm nút + ở góc dưới bên phải để thêm văn bản mới." else "Thử thay đổi từ khóa hoặc xóa bộ lọc đang chọn.",
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(
                    count = lazyDocs.itemCount,
                    key = lazyDocs.itemKey { it.id },
                    contentType = lazyDocs.itemContentType { "doc" },
                ) { index ->
                    val d = lazyDocs[index]
                    if (d != null) {
                        DocCard(
                            d = d,
                            onClick = { vm.push(Screen.Detail(d.id)) },
                            onStar = { vm.toggleStar(d.id) },
                            onFreq = { vm.toggleFrequent(d.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SortDropdown(current: SortOrder, onSelect: (SortOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val active = current != SortOrder.UPDATED_DESC
    Box {
        FilterChip(
            selected = active,
            onClick = { open = true },
            shape = RoundedCornerShape(10.dp),
            colors = FilterChipDefaults.filterChipColors(
                containerColor = Color.White,
                selectedContainerColor = BrandSoft,
                selectedLabelColor = Brand,
                selectedLeadingIconColor = Brand,
                selectedTrailingIconColor = Brand,
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = active,
                borderColor = CardBorder,
                selectedBorderColor = Brand.copy(alpha = 0.35f),
            ),
            leadingIcon = { Icon(Icons.Filled.Sort, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text(if (active) current.label else "Sắp xếp", maxLines = 1) },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, contentDescription = null) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortOrder.values().forEach { order ->
                DropdownMenuItem(
                    text = {
                        Text(
                            order.label,
                            fontWeight = if (order == current) FontWeight.Bold else FontWeight.Normal,
                            color = if (order == current) Brand else Ink,
                        )
                    },
                    onClick = { onSelect(order); open = false },
                )
            }
        }
    }
}

@Composable
private fun BackupReminderBanner(onBackup: () -> Unit, onDismiss: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(12.dp),
        color = AmberSoft,
        border = BorderStroke(1.dp, Amber.copy(alpha = 0.35f)),
    ) {
        Row(
            Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = Amber, modifier = Modifier.size(20.dp))
            Text(
                "Nên sao lưu định kỳ để tránh mất dữ liệu.",
                style = MaterialTheme.typography.bodySmall,
                color = Ink,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
            TextButton(onClick = onBackup) { Text("Sao lưu", color = Brand, fontWeight = FontWeight.Bold) }
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.Close, contentDescription = "Ẩn nhắc nhở", tint = Muted, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun DocCard(d: Doc, onClick: () -> Unit, onStar: () -> Unit, onFreq: () -> Unit) {
    val fileExt = d.fileName?.substringAfterLast('.', "")?.uppercase()?.takeIf { it.isNotEmpty() && it.length <= 5 }
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        border = BorderStroke(1.dp, CardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 6.dp),
                ) {
                    StatusChip(d.code.ifEmpty { "Chưa có số" }, ChipBg, Ink)
                    if (d.hasFile) StatusChip(fileExt ?: "File", BrandSoft, Brand)
                    if (d.type.isNotEmpty()) StatusChip(d.type, BlueSoft, Blue)
                }
                Text(
                    d.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Ink,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                val details = listOfNotNull(
                    d.field.takeIf { it.isNotEmpty() },
                    d.issuer.takeIf { it.isNotEmpty() },
                    formatDate(d.date).takeIf { it != "---" },
                ).joinToString(" · ")
                if (details.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        details,
                        color = Muted,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onStar, modifier = Modifier.size(38.dp)) {
                    Icon(
                        if (d.starred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        "Quan trọng",
                        tint = if (d.starred) Amber else Color(0xFFCBD5E1),
                    )
                }
                IconButton(onClick = onFreq, modifier = Modifier.size(38.dp)) {
                    Icon(
                        if (d.frequent) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        "Thường dùng",
                        tint = if (d.frequent) Blue else Color(0xFFCBD5E1),
                    )
                }
            }
        }
    }
}

@Composable
private fun MoreScreen(vm: AppViewModel) {
    val clip = LocalClipboardManager.current
    val trashCount by vm.trashCount.collectAsState()
    val types by vm.types.collectAsState()
    val fields by vm.fields.collectAsState()
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard(title = "Quản lý dữ liệu") {
            ListItem(
                headlineContent = { Text("Thùng rác", fontWeight = FontWeight.Medium) },
                supportingContent = { Text("$trashCount văn bản đã xóa tạm") },
                leadingContent = { Icon(Icons.Filled.Delete, null, tint = Danger) },
                trailingContent = { Icon(Icons.Filled.ChevronRight, null, tint = Muted) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { vm.push(Screen.Trash) },
            )
            HorizontalDivider(color = CardBorder)
            ListItem(
                headlineContent = { Text("Danh mục loại & lĩnh vực", fontWeight = FontWeight.Medium) },
                supportingContent = { Text("${types.size} loại · ${fields.size} lĩnh vực") },
                leadingContent = { Icon(Icons.Filled.Folder, null, tint = Brand) },
                trailingContent = { Icon(Icons.Filled.ChevronRight, null, tint = Muted) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { vm.push(Screen.Categories) },
            )
            HorizontalDivider(color = CardBorder)
            ListItem(
                headlineContent = { Text("Sao lưu / Khôi phục", fontWeight = FontWeight.Medium) },
                supportingContent = { Text("Lần cuối: ${vm.lastBackupText()}") },
                leadingContent = { Icon(Icons.Filled.Backup, null, tint = Brand) },
                trailingContent = { Icon(Icons.Filled.ChevronRight, null, tint = Muted) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { vm.push(Screen.Backup) },
            )
        }

        SectionCard(title = "Hệ thống & Bản quyền") {
            ListItem(
                headlineContent = { Text("Trạng thái bản quyền", fontWeight = FontWeight.Medium) },
                supportingContent = { Text(vm.licenseText.ifEmpty { "Chưa kích hoạt" }) },
                leadingContent = { Icon(Icons.Filled.Key, null, tint = Brand) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            HorizontalDivider(color = CardBorder)
            ListItem(
                headlineContent = { Text("Mã máy thiết bị", fontWeight = FontWeight.Medium) },
                supportingContent = { Text(vm.machineCode, fontFamily = FontFamily.Monospace) },
                leadingContent = { Icon(Icons.Filled.PhoneAndroid, null, tint = Muted) },
                trailingContent = {
                    IconButton(onClick = {
                        clip.setText(AnnotatedString(vm.machineCode))
                        vm.toast = "Đã sao chép mã máy"
                    }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Sao chép mã máy", tint = Brand)
                    }
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            )
            HorizontalDivider(color = CardBorder)
            ListItem(
                headlineContent = { Text("Kiểm tra nhận diện", fontWeight = FontWeight.Medium) },
                supportingContent = { Text("Model OCR, Tesseract, Play Services, PdfBox") },
                leadingContent = { Icon(Icons.Filled.Search, null, tint = Brand) },
                trailingContent = { Icon(Icons.Filled.ChevronRight, null, tint = Muted) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { vm.push(Screen.OcrCheck) },
            )
        }

        // Giới thiệu & bản quyền — gọn như QLHS Android: tên app + phiên
        // bản + bản quyền + liên hệ, không đoạn dài. Phiên bản lấy từ
        // PackageManager (AppUpdater) thay vì ghi cứng, khỏi lệch như
        // trước (mục này từng ghi 1.0.0 trong khi build.gradle.kts là 1.1.0).
        SectionCard(title = "Giới thiệu & Bản quyền") {
            val ctx = LocalContext.current
            val versionName = remember { AppUpdater.appVersionName(ctx.applicationContext) }
            Text(
                "Tủ văn bản $versionName (Android)",
                fontWeight = FontWeight.SemiBold,
                color = Ink,
            )
            Text(
                "Bản quyền: Bùi Tiên Sinh — PC01 Cà Mau",
                color = Muted,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Liên hệ: 0939935467",
                color = Muted,
                style = MaterialTheme.typography.bodySmall,
            )
            HorizontalDivider(color = CardBorder)
            // Cập nhật phiên bản — như mục "Cập nhật phần mềm" bên QLHS
            // Android: 1 nút kiểm tra + 1 dòng trạng thái; có bản mới thì
            // hiện thêm nút "Cập nhật ngay" (tải APK từ GitHub Releases
            // rồi cài đè tại chỗ, không cần gỡ bản cũ).
            Text(
                vm.updateStatus,
                color = Muted,
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(
                onClick = { vm.checkUpdate() },
                enabled = !vm.updateBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(if (vm.updateBusy) "Đang kiểm tra..." else "↻ Kiểm tra cập nhật")
            }
            if (vm.updateInfo != null) {
                Button(
                    onClick = { vm.installUpdate() },
                    enabled = !vm.updateBusy,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Brand, contentColor = Color.White),
                ) {
                    Text("⬆ Cập nhật ngay")
                }
            }
        }
    }
}
