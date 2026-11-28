package org.gapsigner.cold

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import org.gapsigner.core.btc.BtcMultisigWallet
import org.gapsigner.core.btc.BtcNetwork
import org.gapsigner.core.btc.CosignerKey
import org.gapsigner.core.btc.MultisigDescriptor
import org.gapsigner.core.ur.PsbtUr
import org.gapsigner.core.ur.PsbtUrDecoder

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                ColdApp()
            }
        }
    }
}

class ColdViewModel : ViewModel() {

    var wallet: BtcMultisigWallet? = null
        private set
    var address by mutableStateOf("")
        private set
    var message by mutableStateOf("")
        private set

    fun createWallet(threshold: String, keys: List<String>, ownSecret: String?) {
        runCatching {
            val expressions = keys.map { it.trim() }.filter { it.isNotEmpty() }
            require(expressions.size >= 2) { "至少填写两把公钥" }
            val cosigners = expressions.mapIndexed { index, expression ->
                CosignerKey(
                    publicKey = expression,
                    secretKey = if (index == 0) ownSecret?.trim()?.takeIf { it.isNotEmpty() } else null
                )
            }
            wallet?.close()
            wallet = BtcMultisigWallet.create(
                MultisigDescriptor(threshold.trim().toInt(), cosigners),
                BtcNetwork.MAINNET
            )
            address = wallet!!.receiveAddress(0)
            message = "钱包已创建"
        }.onFailure { message = it.message ?: "创建失败" }
    }

    fun sign(psbt: String): String? = runCatching {
        wallet?.sign(psbt) ?: error("请先创建钱包")
    }.onFailure { message = it.message ?: "签名失败" }.getOrNull()

    override fun onCleared() {
        wallet?.close()
        wallet = null
    }
}

@Composable
private fun ColdApp() {
    val vm: ColdViewModel = viewModel()
    var tab by remember { mutableIntStateOf(0) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Text("钱包") },
                    label = { Text("钱包") }
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    icon = { Text("签名") },
                    label = { Text("签名") }
                )
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (tab == 0) SetupScreen(vm) else SignScreen(vm)
        }
    }
}

@Composable
private fun SetupScreen(vm: ColdViewModel) {
    var threshold by remember { mutableStateOf("2") }
    var key1 by remember { mutableStateOf("") }
    var key2 by remember { mutableStateOf("") }
    var key3 by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("钱包设置", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(threshold, { threshold = it }, label = { Text("阈值") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(key1, { key1 = it }, label = { Text("公钥 1") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(key2, { key2 = it }, label = { Text("公钥 2") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(key3, { key3 = it }, label = { Text("公钥 3（可选）") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            secret,
            { secret = it },
            label = { Text("本机私钥表达式（可选）") },
            modifier = Modifier.fillMaxWidth()
        )
        Button(onClick = { vm.createWallet(threshold, listOf(key1, key2, key3), secret) }) {
            Text("创建钱包")
        }
        if (vm.address.isNotEmpty()) {
            Text("收款地址 0", style = MaterialTheme.typography.labelMedium)
            Text(vm.address, style = MaterialTheme.typography.bodySmall)
        }
        if (vm.message.isNotEmpty()) {
            Text(vm.message, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SignScreen(vm: ColdViewModel) {
    var psbt by remember { mutableStateOf("") }
    var signed by remember { mutableStateOf("") }
    val decoder = remember { PsbtUrDecoder() }
    var progress by remember { mutableStateOf(0.0) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("扫描签名", style = MaterialTheme.typography.titleMedium)
        Text("进度 ${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)

        QrScanner { raw ->
            val result = decoder.receive(raw)
            progress = decoder.progress
            if (result != null) psbt = result
        }

        if (psbt.isNotEmpty()) {
            Text("待签名 PSBT", style = MaterialTheme.typography.labelMedium)
            Text(psbt.take(120) + "...", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { vm.sign(psbt)?.let { signed = it } }) {
                Text("签名")
            }
        }

        if (signed.isNotEmpty()) {
            Text("签名结果二维码", style = MaterialTheme.typography.labelMedium)
            AnimatedQr(signed)
        }

        if (vm.message.isNotEmpty()) {
            Text(vm.message, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AnimatedQr(content: String) {
    val frames = remember(content) { PsbtUr.encode(content, maxFragmentLen = 120) }
    var index by remember(content) { mutableIntStateOf(0) }

    LaunchedEffect(frames) {
        while (frames.size > 1) {
            delay(200)
            index = (index + 1) % frames.size
        }
    }

    val bitmap = remember(frames, index) { qrBitmap(frames[index], 720) }
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = "签名结果二维码",
        modifier = Modifier.fillMaxWidth().height(320.dp)
    )
    Text("第 ${index + 1}/${frames.size} 帧", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun QrScanner(onResult: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
    }

    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(Manifest.permission.CAMERA)
    }

    if (!granted) {
        Text("需要相机权限")
        return
    }

    AndroidView(
        modifier = Modifier.fillMaxWidth().height(280.dp),
        factory = { ctx ->
            val view = PreviewView(ctx)
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(view.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                val scanner = BarcodeScanning.getClient()
                analysis.setAnalyzer(ContextCompat.getMainExecutor(ctx)) { proxy ->
                    val media = proxy.image
                    if (media == null) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    val image = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                    scanner.process(image)
                        .addOnSuccessListener { codes ->
                            codes.firstOrNull()?.rawValue?.let(onResult)
                        }
                        .addOnCompleteListener { proxy.close() }
                }

                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
            }, ContextCompat.getMainExecutor(ctx))
            view
        }
    )
}

private fun qrBitmap(content: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    for (x in 0 until size) {
        for (y in 0 until size) {
            bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
        }
    }
    return bitmap
}
