package app.harf.voice

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner

val Vazir = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private val Bg1 = Color(0xFF0C0A1D)
private val Bg2 = Color(0xFF1B0F3F)
private val Violet = Color(0xFF7C4DFF)
private val Magenta = Color(0xFFFF4FD8)
private val Cyan = Color(0xFF22E6FF)
private val Card = Color(0x14FFFFFF)

const val MODEL_URL = "https://huggingface.co/TelegramMessenger/TinyASR"
const val CREATOR_HF_URL = "https://huggingface.co/TelegramMessenger"
const val LIB_URL = "https://github.com/dkaraush/tinyasr"
const val LIB_AUTHOR_URL = "https://github.com/dkaraush"
const val VAD_URL = "https://github.com/snakers4/silero-vad"
const val FONT_URL = "https://github.com/rastikerdar/vazirmatn"
const val LICENSE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { HarfTheme { App() } }
    }
}

@Composable
fun HarfTheme(content: @Composable () -> Unit) {
    val base = Typography()
    val typo = Typography(
        headlineLarge = base.headlineLarge.copy(fontFamily = Vazir, fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontFamily = Vazir, fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontFamily = Vazir, fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontFamily = Vazir, fontWeight = FontWeight.Medium),
        bodyLarge = base.bodyLarge.copy(fontFamily = Vazir),
        bodyMedium = base.bodyMedium.copy(fontFamily = Vazir),
        bodySmall = base.bodySmall.copy(fontFamily = Vazir),
        labelLarge = base.labelLarge.copy(fontFamily = Vazir, fontWeight = FontWeight.Medium),
        labelMedium = base.labelMedium.copy(fontFamily = Vazir),
    )
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Violet, secondary = Magenta, tertiary = Cyan,
            background = Bg1, surface = Bg2, onPrimary = Color.White, onSurface = Color.White, onBackground = Color.White
        ),
        typography = typo
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { content() }
    }
}

private enum class Screen { HOME, SETTINGS, ABOUT }

@Composable
private fun App() {
    var screen by remember { mutableStateOf(Screen.HOME) }
    BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Bg2, Bg1, Bg1)))
    ) {
        AnimatedContent(targetState = screen, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "nav") { s ->
            when (s) {
                Screen.HOME -> HomeScreen(onSettings = { screen = Screen.SETTINGS }, onAbout = { screen = Screen.ABOUT })
                Screen.SETTINGS -> SettingsScreen(onBack = { screen = Screen.HOME }, onAbout = { screen = Screen.ABOUT })
                Screen.ABOUT -> AboutScreen(onBack = { screen = Screen.HOME })
            }
        }
    }
}

// ---------- helpers ----------
fun Context.open(url: String) = try {
    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
} catch (_: Throwable) {
}

fun Context.accessibilityOn(): Boolean {
    val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val me = ComponentName(this, HarfAccessibilityService::class.java).flattenToString()
    return enabled.split(':').any { it.equals(me, ignoreCase = true) }
}

fun Context.imeOn(): Boolean {
    val imm = getSystemService(InputMethodManager::class.java)
    return imm.enabledInputMethodList.any { it.packageName == packageName }
}

@Composable
private fun rememberResumeTick(): Int {
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick
}

@Composable
private fun TopBar(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "بازگشت", tint = Color.White)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier
            .weight(1f)
            .padding(horizontal = 8.dp))
        actions()
    }
}

@Composable
private fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Card)
            .border(1.dp, Brush.linearGradient(listOf(Violet.copy(alpha = .5f), Magenta.copy(alpha = .25f), Cyan.copy(alpha = .3f))), RoundedCornerShape(22.dp))
            .padding(18.dp),
        content = content
    )
}

// ---------- home ----------
@Composable
private fun HomeScreen(onSettings: () -> Unit, onAbout: () -> Unit) {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    val engineState by AsrEngine.state.collectAsState()
    val progress by AsrEngine.progress.collectAsState()

    var micOk by remember { mutableStateOf(false) }
    var notifOk by remember { mutableStateOf(true) }
    var a11yOk by remember { mutableStateOf(false) }
    var imeOk by remember { mutableStateOf(false) }
    LaunchedEffect(tick) {
        micOk = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        notifOk = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        a11yOk = ctx.accessibilityOn()
        imeOk = ctx.imeOn()
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        micOk = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        notifOk = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .imePadding()
    ) {
        TopBar("", onBack = null) {
            IconButton(onClick = onAbout) { Icon(Icons.Rounded.Info, "درباره", tint = Color.White) }
            IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "تنظیمات", tint = Color.White) }
        }
        Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painterResource(R.drawable.ic_logo), contentDescription = null,
                modifier = Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(28.dp))
            )
            Spacer(Modifier.height(14.dp))
            Text("حرف", style = MaterialTheme.typography.headlineLarge.copy(fontSize = 44.sp), color = Color.White)
            Text(
                "هر جا می‌نویسی، فقط بگو.\nتایپ صوتی فارسی، کاملاً آفلاین",
                style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = .7f), textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))

            GlassCard {
                Text("راه‌اندازی", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.height(10.dp))
                StepRow(
                    icon = Icons.Rounded.Memory,
                    title = "مدل فارسی آفلاین",
                    sub = when (engineState) {
                        AsrEngine.State.READY -> "آماده — روی خود گوشی اجرا می‌شود"
                        AsrEngine.State.PREPARING -> "در حال آماده‌سازی… ${(progress * 100).toInt()}٪"
                        AsrEngine.State.ERROR -> "خطا در بارگذاری؛ برای تلاش دوباره لمس کنید"
                        AsrEngine.State.IDLE -> "در صف آماده‌سازی"
                    },
                    done = engineState == AsrEngine.State.READY,
                    progress = if (engineState == AsrEngine.State.PREPARING) progress else null,
                    onClick = { if (engineState == AsrEngine.State.ERROR) { AsrEngine.state.value = AsrEngine.State.IDLE; AsrEngine.ensureLoaded(ctx) } }
                )
                StepRow(Icons.Rounded.Mic, "دسترسی میکروفون", if (micOk && notifOk) "داده شد" else "برای شنیدن صدای شما", micOk && notifOk) {
                    val list = mutableListOf(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
                    perm.launch(list.toTypedArray())
                }
                StepRow(Icons.Rounded.BubbleChart, "حباب شناور در همه برنامه‌ها",
                    if (a11yOk) "فعال است" else "در «دسترس‌پذیری»، سرویس «حرف» را روشن کنید", a11yOk) {
                    ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                StepRow(Icons.Rounded.Keyboard, "صفحه‌کلید صوتی (اختیاری)",
                    if (imeOk) "فعال است" else "برای برنامه‌هایی که حباب در آن‌ها کار نمی‌کند", imeOk) {
                    ctx.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                }
                if (!a11yOk) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "اگر اندروید گفت «تنظیم محدود شده»: به اطلاعات برنامهٔ حرف بروید، از منوی ⋮ گزینهٔ «اجازه به تنظیمات محدود» را بزنید و دوباره امتحان کنید.",
                        style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .55f)
                    )
                    TextButton(onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                    }) { Text("باز کردن اطلاعات برنامه", color = Cyan) }
                }
            }

            Spacer(Modifier.height(16.dp))
            TryCard(ready = engineState == AsrEngine.State.READY && micOk)
            Spacer(Modifier.height(16.dp))
            GlassCard {
                Text("چطور کار می‌کند؟", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.height(8.dp))
                listOf(
                    "روی هر کادر متنی در هر برنامه بزنید؛ گوی «حرف» کنارش ظاهر می‌شود.",
                    "یک‌بار لمس کنید و حرف بزنید، دوباره لمس کنید تا بنویسد.",
                    "یا گوی را نگه دارید، حرف بزنید و رها کنید.",
                    "گوی را بکشید تا جابه‌جا شود؛ روی ✕ پایین صفحه رها کنید تا پنهان شود.",
                ).forEach {
                    Row(Modifier.padding(vertical = 4.dp)) {
                        Box(Modifier.padding(top = 9.dp).size(6.dp).clip(CircleShape).background(Magenta))
                        Spacer(Modifier.width(10.dp))
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .8f))
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun StepRow(icon: ImageVector, title: String, sub: String, done: Boolean, progress: Float? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(if (done) Brush.linearGradient(listOf(Violet, Cyan)) else Brush.linearGradient(listOf(Color(0x33FFFFFF), Color(0x22FFFFFF)))),
            contentAlignment = Alignment.Center
        ) { Icon(if (done) Icons.Rounded.Check else icon, null, tint = Color.White) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .6f))
            if (progress != null) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().clip(CircleShape), color = Cyan, trackColor = Color(0x22FFFFFF))
            }
        }
        if (!done) Icon(Icons.Rounded.ChevronLeft, null, tint = Color.White.copy(alpha = .5f))
    }
}

@Composable
private fun TryCard(ready: Boolean) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("گوی را لمس کنید و فارسی حرف بزنید") }
    val orbRef = remember { mutableStateOf<OrbView?>(null) }
    val dictation = remember {
        Dictation(ctx, object : Dictation.Listener {
            override fun onStarted() { hint = "در حال شنیدن…" }
            override fun onLevel(level: Float) { orbRef.value?.setLevel(level) }
            override fun onPartial(t: String) { if (t.isNotBlank()) hint = t }
            override fun onProcessing() { orbRef.value?.mode = OrbView.Mode.PROCESSING; hint = "در حال نوشتن…" }
            override fun onFinal(t: String) {
                orbRef.value?.mode = if (t.isNotBlank()) OrbView.Mode.DONE else OrbView.Mode.IDLE
                hint = "گوی را لمس کنید و فارسی حرف بزنید"
                if (t.isNotBlank()) text = if (text.isBlank()) t else "$text $t"
            }
            override fun onError(message: String) { orbRef.value?.mode = OrbView.Mode.IDLE; hint = message }
        })
    }
    DisposableEffect(Unit) { onDispose { dictation.cancel() } }

    GlassCard {
        Text("امتحان کنید", style = MaterialTheme.typography.titleMedium, color = Color.White)
        Spacer(Modifier.height(4.dp))
        Text(hint, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .65f), maxLines = 2)
        AndroidView(
            factory = { c ->
                OrbView(c).apply {
                    orbRadius = 34 * c.resources.displayMetrics.density
                    setOnClickListener {
                        if (Prefs.haptics) performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                        if (dictation.isActive) dictation.stop()
                        else if (mode != OrbView.Mode.PROCESSING && dictation.start()) mode = OrbView.Mode.LISTENING
                    }
                    orbRef.value = this
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
        )
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp),
            placeholder = { Text("متن شما اینجا نوشته می‌شود…", color = Color.White.copy(alpha = .4f)) },
            textStyle = TextStyle(fontFamily = Vazir, fontSize = 17.sp, color = Color.White, textAlign = TextAlign.Start),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Violet, unfocusedBorderColor = Color(0x33FFFFFF), cursorColor = Cyan)
        )
        if (!ready) {
            Spacer(Modifier.height(6.dp))
            Text("ابتدا مراحل راه‌اندازی را کامل کنید.", style = MaterialTheme.typography.bodySmall, color = Magenta.copy(alpha = .9f))
        }
    }
}

// ---------- settings ----------
@Composable
private fun SettingsScreen(onBack: () -> Unit, onAbout: () -> Unit) {
    val v by Prefs.version.collectAsState()
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
    ) {
        TopBar("تنظیمات", onBack)
        key(v) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                SectionTitle("حباب شناور")
                GlassCard {
                    ToggleRow("نمایش حباب", "گوی «حرف» روی برنامه‌های دیگر", Prefs.bubbleEnabled) { Prefs.bubbleEnabled = it }
                    ToggleRow("فقط هنگام تایپ", "حباب فقط وقتی کادر متنی فعال است دیده شود", Prefs.onlyWhenTyping) { Prefs.onlyWhenTyping = it }
                    ToggleRow("نگه‌دار و حرف بزن", "با نگه داشتن گوی ضبط کن و با رها کردن بنویس", Prefs.holdToTalk) { Prefs.holdToTalk = it }
                    ToggleRow("پیش‌نمایش زنده", "نمایش متن هم‌زمان با صحبت", Prefs.livePreview) { Prefs.livePreview = it }
                    ToggleRow("لرزش", "بازخورد لمسی هنگام شروع و پایان", Prefs.haptics) { Prefs.haptics = it }
                    Spacer(Modifier.height(8.dp))
                    Text("اندازهٔ حباب: ${Prefs.bubbleSizeDp}", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    var size by remember { mutableFloatStateOf(Prefs.bubbleSizeDp.toFloat()) }
                    Slider(
                        value = size, onValueChange = { size = it }, valueRange = 44f..80f,
                        onValueChangeFinished = { Prefs.bubbleSizeDp = size.toInt() },
                        colors = SliderDefaults.colors(thumbColor = Magenta, activeTrackColor = Violet)
                    )
                }
                SectionTitle("نوشتن")
                GlassCard {
                    ToggleRow("دقت بالا", "جستجوی پرتویی (beam=4) برای متن نهایی؛ کمی کندتر", Prefs.accurate) { Prefs.accurate = it }
                    ToggleRow("پاراگراف‌بندی خودکار", "شکستن متن‌های بلند به پاراگراف", Prefs.paragraphs) { Prefs.paragraphs = it }
                    ToggleRow("فاصلهٔ هوشمند", "افزودن خودکار فاصله کنار متن قبلی", Prefs.autoSpace) { Prefs.autoSpace = it }
                    ToggleRow("سوگیری با عنوان صفحه", "استفاده از نام گفت‌وگو برای تشخیص بهتر اسم‌ها", Prefs.contextBias) { Prefs.contextBias = it }
                }
                SectionTitle("حریم خصوصی")
                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Lock, null, tint = Cyan)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "همهٔ پردازش روی خود گوشی انجام می‌شود. حرف مجوز اینترنت ندارد و هیچ صدا یا متنی را جایی نمی‌فرستد.",
                            style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .8f)
                        )
                    }
                }
                SectionTitle("درباره")
                GlassCard(Modifier.clickable(onClick = onAbout)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Info, null, tint = Color.White)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("درباره برنامه", style = MaterialTheme.typography.titleMedium, color = Color.White)
                            Text("مدل TinyASR از Telegram Messenger", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .6f))
                        }
                        Icon(Icons.Rounded.ChevronLeft, null, tint = Color.White.copy(alpha = .5f))
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun SectionTitle(t: String) {
    Text(t, style = MaterialTheme.typography.labelLarge, color = Cyan, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp, start = 6.dp))
}

@Composable
private fun ToggleRow(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    var checked by remember { mutableStateOf(value) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { checked = !checked; onChange(checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .55f))
        }
        Switch(
            checked = checked, onCheckedChange = { checked = it; onChange(it) },
            colors = SwitchDefaults.colors(checkedTrackColor = Violet, checkedThumbColor = Color.White)
        )
    }
}

// ---------- about ----------
@Composable
private fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val version = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (_: Throwable) { "" }
    }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
    ) {
        TopBar("درباره برنامه", onBack)
        Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.ic_logo), null, Modifier.size(84.dp).clip(RoundedCornerShape(24.dp)))
            Spacer(Modifier.height(10.dp))
            Text("حرف", style = MaterialTheme.typography.headlineSmall, color = Color.White)
            Text("نسخهٔ $version", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .6f))
            Spacer(Modifier.height(8.dp))
            Text(
                "حرف صدای شما را با یک مدل تشخیص گفتار کوچک و دقیق، روی خود گوشی و بدون اینترنت به متن فارسی تبدیل می‌کند و هر جا که بشود نوشت، می‌نویسد.",
                style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .75f), textAlign = TextAlign.Center
            )
            SectionTitle("مدل اصلی")
            GlassCard {
                LinkRow(Icons.Rounded.Psychology, "TinyASR در Hugging Face", "huggingface.co/TelegramMessenger/TinyASR") { ctx.open(MODEL_URL) }
                LinkRow(Icons.Rounded.Business, "سازنده: Telegram Messenger", "huggingface.co/TelegramMessenger") { ctx.open(CREATOR_HF_URL) }
                LinkRow(Icons.Rounded.Code, "کتابخانهٔ tinyasr (Rust)", "github.com/dkaraush/tinyasr") { ctx.open(LIB_URL) }
                LinkRow(Icons.Rounded.Person, "توسعه‌دهندهٔ کتابخانه: dkaraush", "github.com/dkaraush") { ctx.open(LIB_AUTHOR_URL) }
                Spacer(Modifier.height(6.dp))
                Text(
                    "مدل فارسی fa — خطای واژه ۵٫۵٪ روی FLEURS، حدود ۳۴ مگابایت، کوانتیزهٔ INT4.",
                    style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .6f)
                )
            }
            SectionTitle("اجزای دیگر")
            GlassCard {
                LinkRow(Icons.Rounded.GraphicEq, "Silero VAD", "تشخیص فعالیت صدا — MIT") { ctx.open(VAD_URL) }
                LinkRow(Icons.Rounded.FontDownload, "فونت وزیرمتن", "صابر راستی‌کردار — OFL") { ctx.open(FONT_URL) }
            }
            SectionTitle("مجوز")
            GlassCard {
                LinkRow(Icons.Rounded.Gavel, "GNU GPL v3.0", "TinyASR و این برنامه تحت مجوز GPL-3.0 منتشر می‌شوند") { ctx.open(LICENSE_URL) }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun LinkRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Violet, Magenta))), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .55f))
        }
        Icon(Icons.Rounded.OpenInNew, null, tint = Color.White.copy(alpha = .5f), modifier = Modifier.size(18.dp))
    }
}
