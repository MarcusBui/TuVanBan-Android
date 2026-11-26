package vn.tuvanban

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ActivationScreen(vm: AppViewModel) {
    var key by remember { mutableStateOf("") }
    val clip = LocalClipboardManager.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Kích hoạt Tủ văn bản", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Brand)
        Text(
            "Nhập khóa bản quyền để sử dụng. Nếu chưa có khóa, hãy gửi Mã máy bên dưới cho người cung cấp phần mềm.",
            color = Muted, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
        )
        Text("MÃ MÁY CỦA BẠN", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(vm.machineCode, fontFamily = FontFamily.Monospace, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { clip.setText(AnnotatedString(vm.machineCode)) }) { Text("Sao chép") }
        }
        Text("KHÓA BẢN QUYỀN", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
        OutlinedTextField(
            value = key, onValueChange = { key = it },
            placeholder = { Text("TVB1-XXXXX-XXXXX-...") },
            minLines = 4, modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { vm.activate(key) },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Brand),
        ) { Text("Kích hoạt") }
        if (vm.activationError.isNotEmpty()) {
            Text(vm.activationError, color = Danger, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
