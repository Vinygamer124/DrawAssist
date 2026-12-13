package com.drawassist.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrawAssistApp(openCvOk: Boolean, vm: DrawViewModel = viewModel()) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.loadImage(uri)
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    LaunchedEffect(Unit) { if (!granted) permLauncher.launch(Manifest.permission.CAMERA) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Trợ lý vẽ") },
                actions = {
                    IconButton(onClick = { pick() }) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Chọn ảnh")
                    }
                }
            )
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            CameraArea(vm, granted, openCvOk) { permLauncher.launch(Manifest.permission.CAMERA) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Controls(vm, onPick = { pick() })
            }
        }
    }
}

@Composable
private fun CameraArea(vm: DrawViewModel, granted: Boolean, openCvOk: Boolean, askPermission: () -> Unit) {
    val region = vm.region()
    val bitmap = if (vm.viewMode == ViewMode.EDGES) vm.edges else vm.reference
    val outline = when {
        vm.locked -> Color(0xFFFFC107)
        vm.tracking == Tracking.TRACKING -> Color(0xFF4CAF50)
        else -> Color(0xFFFF7043)
    }

    // Khung 3:4 trùng tỉ lệ khung phân tích -> toạ độ chuẩn hoá khớp từng điểm ảnh
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(3f / 4f)
            .background(Color.Black)
    ) {
        when {
            !openCvOk -> CenterText("Không tải được thư viện OpenCV")
            !granted -> Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Cần quyền camera để đặt ảnh lên tập vẽ", color = Color.White)
                Spacer(Modifier.size(12.dp))
                Button(onClick = askPermission) { Text("Cấp quyền camera") }
            }
            else -> {
                CameraView(Modifier.fillMaxSize(), vm.torch, vm)
                OverlayCanvas(
                    modifier = Modifier.fillMaxSize(),
                    region = region,
                    bitmap = bitmap,
                    opacity = vm.opacity,
                    fit = vm.fitMode,
                    manualRotation = vm.rotation,
                    autoRotate = vm.autoRotate,
                    gridN = vm.gridN,
                    gridOn = vm.gridOn,
                    outline = outline,
                    editing = vm.editing,
                    onCorner = vm::nudgeCorner
                )
                val status = when {
                    vm.editing -> "Kéo 4 góc để chỉnh vùng vẽ"
                    vm.locked -> "Đã khoá vị trí"
                    vm.tracking == Tracking.TRACKING -> "Đang bám trang vở"
                    vm.tracking == Tracking.LOST -> "Mất dấu — giữ nguyên vị trí cuối"
                    else -> "Đang tìm trang vở…"
                }
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.6f)
                ) {
                    Text(status, color = Color.White, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                }
                if (vm.reference == null) {
                    Surface(
                        modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Black.copy(alpha = 0.6f)
                    ) {
                        Text("Bấm biểu tượng ảnh để chọn ảnh cần vẽ", color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp))
                    }
                }
                if (vm.busy) CenterText("Đang xử lý ảnh…")
            }
        }
    }
}

@Composable
private fun CenterText(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Controls(vm: DrawViewModel, onPick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        vm.message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = onPick) {
                Icon(Icons.Default.AddPhotoAlternate, null)
                Spacer(Modifier.width(8.dp))
                Text("Chọn ảnh")
            }
            Spacer(Modifier.weight(1f))
            FilledIconToggleButton(checked = vm.locked, onCheckedChange = { vm.changeLock(it) }) {
                Icon(if (vm.locked) Icons.Default.Lock else Icons.Default.LockOpen, "Khoá vị trí")
            }
            FilledIconToggleButton(checked = vm.gridOn, onCheckedChange = { vm.gridOn = it }) {
                Icon(Icons.Default.GridOn, "Lưới")
            }
            FilledIconToggleButton(checked = vm.torch, onCheckedChange = { vm.torch = it }) {
                Icon(if (vm.torch) Icons.Default.FlashOn else Icons.Default.FlashOff, "Đèn")
            }
            IconButton(onClick = { vm.rotateImage() }) { Icon(Icons.Default.RotateRight, "Xoay ảnh") }
        }

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ViewMode.entries.forEachIndexed { i, m ->
                SegmentedButton(
                    selected = vm.viewMode == m,
                    onClick = { vm.viewMode = m },
                    shape = SegmentedButtonDefaults.itemShape(i, ViewMode.entries.size)
                ) { Text(m.label) }
            }
        }

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            FitMode.entries.forEachIndexed { i, m ->
                SegmentedButton(
                    selected = vm.fitMode == m,
                    onClick = { vm.fitMode = m },
                    shape = SegmentedButtonDefaults.itemShape(i, FitMode.entries.size)
                ) { Text(m.label) }
            }
        }

        LabeledSlider("Độ hiện của ảnh", "${(vm.opacity * 100).roundToInt()}%",
            vm.opacity, 0.1f..1f) { vm.opacity = it }
        LabeledSlider("Đường xé cách gáy", "${(vm.tear * 1000).roundToInt() / 10f}% trang",
            vm.tear, 0f..0.25f) { vm.tear = it }

        Text("Cạnh gáy lò xo", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = vm.sideChoice == null,
                onClick = { vm.sideChoice = null },
                label = { Text("Tự động (${vm.detectedSide.label})") }
            )
            Side.entries.forEach { s ->
                FilterChip(
                    selected = vm.sideChoice == s,
                    onClick = { vm.sideChoice = s },
                    label = { Text(s.label) }
                )
            }
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Tự xoay ảnh cho vừa vùng vẽ", Modifier.weight(1f))
            Switch(checked = vm.autoRotate, onCheckedChange = { vm.autoRotate = it })
        }

        if (vm.gridOn) {
            LabeledSlider("Số ô lưới", "${vm.gridN} × ${vm.gridN}",
                vm.gridN.toFloat(), 2f..10f) { vm.gridN = it.roundToInt() }
        }

        if (vm.editing) {
            Button(onClick = { vm.finishEditing() }, modifier = Modifier.fillMaxWidth()) { Text("Xong chỉnh tay") }
        } else {
            FilledTonalButton(onClick = { vm.startEditing() }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Edit, null)
                Spacer(Modifier.width(8.dp))
                Text("Chỉnh tay 4 góc vùng vẽ")
            }
        }

        Text(
            "Mẹo: đặt điện thoại cố định trên giá đỡ, chờ viền xanh bám đúng vùng dưới đường xé rồi bấm khoá để khỏi bị tay che làm lệch.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: String,
    v: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.labelLarge)
        }
        Slider(value = v, onValueChange = onChange, valueRange = range)
    }
}
