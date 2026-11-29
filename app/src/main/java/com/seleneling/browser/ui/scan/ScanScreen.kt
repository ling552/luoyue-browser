package com.seleneling.browser.ui.scan

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.seleneling.browser.scan.ScanAction
import com.seleneling.browser.scan.ScanClassifier
import com.seleneling.browser.scan.ScanDecoder
import com.seleneling.browser.scan.ScanHit
import com.seleneling.browser.scan.ScanLayout
import com.seleneling.browser.scan.ScanVerdict
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LocalLyPalette
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object ScanScreenSpec {
    const val TITLE = "扫一扫"
    const val HINT = "将二维码或条形码放入框内"
    const val ALBUM = "相册"
    const val FLASH = "手电筒"
    const val TAG = "scan-screen"
    const val TAG_RESULT = "scan-result-card"
}

/**
 * 扫码全屏页（设计稿 46b）。识别成功后必须停在结果卡，绝不自动打开。
 * [hasCamera] 为 false 时只显示「相册」（无权限或仅从相册进入）。
 * [preview] 非空时用于截图，不启动相机。
 * [initialVerdict] / [initialImage] 便于截图和相册多码点选。
 */
@Composable
fun ScanScreen(
    hasCamera: Boolean,
    onClose: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onSearch: (String) -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
    preview: (@Composable () -> Unit)? = null,
    initialVerdict: ScanVerdict? = null,
    initialImage: Bitmap? = null,
    initialHits: List<ScanHit> = emptyList(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    var torch by remember { mutableStateOf(false) }
    var verdict by remember { mutableStateOf(initialVerdict) }
    var image by remember { mutableStateOf(initialImage) }
    var hits by remember { mutableStateOf(initialHits) }
    var freezeCamera by remember { mutableStateOf(initialVerdict != null) }
    val view = LocalView.current
    fun buzz() { view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val maxW = with(density) { config.screenWidthDp.dp.toPx().toInt().coerceAtLeast(1) }
        val maxH = with(density) { config.screenHeightDp.dp.toPx().toInt().coerceAtLeast(1) }
        scope.launch {
            val (found, bmp) = withContext(Dispatchers.IO) {
                val decoded = runCatching { ScanDecoder.decodeUri(context.contentResolver, uri) }.getOrDefault(emptyList())
                val display = runCatching { ScanDecoder.decodeDisplayBitmap(context.contentResolver, uri, maxW, maxH) }.getOrNull()
                decoded to display
            }
            val previous = image
            image = bmp
            if (previous != null && previous != initialImage && previous !== bmp && !previous.isRecycled) previous.recycle()
            hits = found
            freezeCamera = true
            if (found.size == 1) {
                verdict = ScanClassifier.classify(found.first().text)
                buzz()
            } else {
                verdict = null
            }
        }
    }

    BackHandler(onBack = onClose)
    val glass = LocalGlass.current.enabled
    Box(modifier.fillMaxSize().background(if (glass) Color.Transparent else Color(0xFF12141A)).testTag(ScanScreenSpec.TAG)) {
        when {
            image != null -> {
                // 玻璃主题根背景是透明的，相册信箱必须用不透明底，避免透出底下网页。
                Box(Modifier.fillMaxSize().background(Color(0xFF12141A))) {
                    Image(image!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    if (hits.size > 1 && verdict == null) {
                        MultiCodeMarkers(image!!, hits) { hit ->
                            verdict = ScanClassifier.classify(hit.text)
                            buzz()
                        }
                    }
                }
            }
            preview != null -> preview()
            hasCamera && !freezeCamera -> CameraPreview(
                torch = torch,
                onHit = { text ->
                    freezeCamera = true
                    verdict = ScanClassifier.classify(text)
                    buzz()
                },
            )
            else -> Box(Modifier.fillMaxSize().background(Color(0xFF1A1D24)))
        }

        // 框外压暗 + 取景框（有结果图且多码点选时不画框，避免挡住标记）
        if (image == null || hits.size <= 1) ViewfinderMask()

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp)) {
                Box(
                    Modifier.size(36.dp).align(Alignment.CenterStart).clip(CircleShape).background(Color(0x28FFFFFF)).clickable(onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) { LyIcon(LyIcons.Close, "关闭", Color.White, size = 20.dp) }
                Text(ScanScreenSpec.TITLE, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
            }
            Spacer(Modifier.weight(1f))
            Text(ScanScreenSpec.HINT, color = Color.White, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 28.dp))
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly) {
                ScanRoundButton(LyIcons.PhotoLibrary, ScanScreenSpec.ALBUM) {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                if (hasCamera) {
                    // 关闭时仍用无斜线的手电筒图标（设计稿 46b），点亮后由按钮背景区分
                    ScanRoundButton(LyIcons.FlashlightOn, ScanScreenSpec.FLASH) { torch = !torch }
                }
            }
            if (verdict != null) {
                ScanResultCard(
                    verdict = verdict!!,
                    onAction = { action ->
                        val v = verdict!!
                        when (action) {
                            ScanAction.OPEN -> v.openUrl?.let { onOpenUrl(it); onClose() }
                            ScanAction.SEARCH -> v.searchQuery?.let { onSearch(it); onClose() }
                            ScanAction.COPY -> onCopy(v.copyText)
                        }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                )
            } else {
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ScanRoundButton(icon: Int, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(Color(0x2EFFFFFF)).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { LyIcon(icon, label, Color.White, size = 24.dp) }
        Spacer(Modifier.height(8.dp))
        Text(label, color = Color.White, fontSize = 12.sp)
    }
}

@Composable
fun ScanResultCard(verdict: ScanVerdict, onAction: (ScanAction) -> Unit, modifier: Modifier = Modifier) {
    val dark = LocalLyPalette.current.isDark
    val glass = LocalGlass.current.enabled
    val bg = if (dark) Color(0xF2242834) else Color(0xF5FFFFFF)
    val fg = if (dark) Color(0xFFECEEF4) else Color(0xFF1C1E24)
    val sub = if (dark) Color(0xFF969EAC) else Color(0xFF6E7684)
    val copyColor = if (dark) Color(0xFF78B4FF) else Color(0xFF0A6EE6)
    val maxContent = (LocalConfiguration.current.screenHeightDp * 0.4f).dp
    val scroll = rememberScrollState()
    val shape = RoundedCornerShape(18.dp)
    val body = @Composable {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp).testTag(ScanScreenSpec.TAG_RESULT)) {
            Box(Modifier.fillMaxWidth().heightIn(max = maxContent)) {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                    Text(verdict.title, color = sub, fontSize = 12.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(verdict.display, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                if (scroll.canScrollForward) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(28.dp)
                            .background(Brush.verticalGradient(listOf(bg.copy(alpha = 0f), bg))),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                verdict.actions.forEach { action ->
                    val primary = action == ScanAction.OPEN || action == ScanAction.SEARCH
                    if (primary) {
                        Box(
                            Modifier.padding(start = 8.dp).clip(RoundedCornerShape(12.dp)).background(LyAccent)
                                .clickable { onAction(action) }.padding(horizontal = 20.dp, vertical = 8.dp),
                        ) { Text(ScanClassifier.actionLabel(action, verdict.kind), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    } else {
                        Text(
                            ScanClassifier.actionLabel(action, verdict.kind),
                            color = copyColor, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp).clickable { onAction(action) },
                        )
                    }
                }
            }
        }
    }
    if (glass) {
        GlassSurface(
            modifier.fillMaxWidth(),
            shape,
            GlassStyle.Bar,
            solidColor = bg,
            shadow = false,
            glassFill = if (dark) Color(0xF024283A) else Color(0xADFFFFFF),
            fallbackFill = bg,
            content = { body() },
        )
    } else {
        Column(modifier.fillMaxWidth().clip(shape).background(bg)) { body() }
    }
}

@Composable
private fun ViewfinderMask() {
    val dim = Color(0x99000000)
    val blue = LyAccent
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val size = 240.dp
        val density = LocalDensity.current
        val frame = with(density) { size.toPx() }
        Canvas(Modifier.fillMaxSize()) {
            val fx = (this.size.width - frame) / 2f
            val fy = (this.size.height - frame) / 2f - 20.dp.toPx()
            // 四边压暗
            drawRect(dim, Offset(0f, 0f), Size(this.size.width, fy))
            drawRect(dim, Offset(0f, fy + frame), Size(this.size.width, this.size.height - fy - frame))
            drawRect(dim, Offset(0f, fy), Size(fx, frame))
            drawRect(dim, Offset(fx + frame, fy), Size(this.size.width - fx - frame, frame))
            val k = 28.dp.toPx()
            val stroke = 4.dp.toPx()
            fun corner(x: Float, y: Float, sx: Float, sy: Float) {
                drawLine(blue, Offset(x, y), Offset(x + sx * k, y), strokeWidth = stroke)
                drawLine(blue, Offset(x, y), Offset(x, y + sy * k), strokeWidth = stroke)
            }
            corner(fx, fy, 1f, 1f)
            corner(fx + frame, fy, -1f, 1f)
            corner(fx, fy + frame, 1f, -1f)
            corner(fx + frame, fy + frame, -1f, -1f)
            // 扫描中线
            drawLine(blue.copy(alpha = 0.8f), Offset(fx + 16.dp.toPx(), fy + frame * 0.46f), Offset(fx + frame - 16.dp.toPx(), fy + frame * 0.46f), strokeWidth = 2.dp.toPx())
        }
    }
}

@Composable
private fun MultiCodeMarkers(image: Bitmap, hits: List<ScanHit>, onPick: (ScanHit) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val boxW = with(density) { maxWidth.toPx() }
        val boxH = with(density) { maxHeight.toPx() }
        val fitted = ScanLayout.fit(boxW, boxH, image.width, image.height)
        hits.forEach { hit ->
            val (cx, cy) = ScanLayout.markerCenter(fitted, hit.nx, hit.ny)
            val start = with(density) { (cx - 14.dp.toPx()).toDp() }
            val top = with(density) { (cy - 14.dp.toPx()).toDp() }
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .offset(start, top)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(LyAccent)
                    .border(2.dp, Color.White, CircleShape)
                    .clickable { onPick(hit) },
            )
        }
    }
}

@Composable
private fun CameraPreview(torch: Boolean, onHit: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val done = remember { AtomicBoolean(false) }
    val disposed = remember { AtomicBoolean(false) }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            runCatching { camera?.cameraControl?.enableTorch(false) }
            runCatching { boundProvider?.unbindAll() }
            executor.shutdown()
        }
    }
    LaunchedEffect(torch, camera) {
        if (!disposed.get()) camera?.cameraControl?.enableTorch(torch)
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val view = PreviewView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
            val providerFuture = ProcessCameraProvider.getInstance(ctx)
            providerFuture.addListener({
                if (disposed.get()) return@addListener
                val provider = providerFuture.get()
                if (disposed.get()) return@addListener
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { proxy ->
                    if (done.get() || disposed.get()) { proxy.close(); return@setAnalyzer }
                    val plane = proxy.planes.firstOrNull()
                    if (plane != null) {
                        val buf = plane.buffer
                        val data = ByteArray(buf.remaining())
                        buf.get(data)
                        val hit = ScanDecoder.decodeYuv(data, proxy.width, proxy.height, plane.rowStride)
                        if (hit != null && !disposed.get() && done.compareAndSet(false, true)) {
                            android.os.Handler(android.os.Looper.getMainLooper()).post { onHit(hit.text) }
                        }
                    }
                    proxy.close()
                }
                runCatching {
                    if (disposed.get()) return@runCatching
                    provider.unbindAll()
                    if (disposed.get()) return@runCatching
                    val cam = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    camera = cam
                    boundProvider = provider
                    if (disposed.get()) {
                        runCatching { cam.cameraControl.enableTorch(false) }
                        runCatching { provider.unbindAll() }
                    }
                }
            }, ContextCompat.getMainExecutor(ctx))
            view
        },
    )
}

fun hasCameraPermission(context: android.content.Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
