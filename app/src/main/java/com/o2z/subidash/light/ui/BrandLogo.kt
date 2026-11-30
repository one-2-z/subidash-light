package com.o2z.subidash.light.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.CircleGauge
import com.composables.icons.lucide.Lucide
import com.o2z.subidash.light.R
import com.o2z.subidash.light.data.BrandLogos
import com.o2z.subidash.light.data.CarKind
import com.o2z.subidash.light.data.CarKind.LogoPick
import com.o2z.subidash.light.data.CarKind.SplashPick
import com.o2z.subidash.light.data.Repo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The header's logo: Subaru's, the make's by the VIN, the driver's own picture or nothing (Настройки → «Логотип в шапке»). */
@Composable
fun BrandLogo(modifier: Modifier) {
    val ctx = LocalContext.current
    val pick = rememberLogoPick()
    if (pick is LogoPick.Text && pick.download != null) {
        val slug = CarKind.make.collectAsStateWithLifecycle().value?.slug
        LaunchedEffect(slug, pick.download) { if (slug != null) BrandLogos.download(ctx, slug, pick.download) }
    }
    LogoView(pick, modifier)
}

/** «Без логотипа» in the settings: the header leaves the logo's room to the name. */
@Composable
fun logoShown(): Boolean = rememberLogoPick() != LogoPick.None

@Composable
private fun rememberLogoPick(): LogoPick {
    val ctx = LocalContext.current
    val ver by Repo.carVersion.collectAsStateWithLifecycle()
    val other by CarKind.other.collectAsStateWithLifecycle()
    val make by CarKind.make.collectAsStateWithLifecycle()
    val files by BrandLogos.version.collectAsStateWithLifecycle()
    return remember(ver, other, make, files) { BrandLogos.pick(ctx, Repo.settings.logoMode, other, make) }
}

/** A logo as [pick] says, fitted into [modifier]'s box. */
@Composable
fun LogoView(pick: LogoPick, modifier: Modifier, textColor: Color = C.Text) {
    when (pick) {
        LogoPick.None -> Box(modifier)
        LogoPick.Subaru -> SharpLogo("res:subaru_logo", modifier, false)
        LogoPick.Generic -> Box(modifier, contentAlignment = Alignment.Center) {
            Icon(Lucide.CircleGauge, null, tint = C.Sub, modifier = Modifier.fillMaxHeight(0.8f).fillMaxWidth(0.6f))
        }
        // on a light surface a dark logo stays as it is; the start-up screen (white text) is dark in every theme
        is LogoPick.Asset -> SharpLogo("asset:" + pick.path, modifier, textColor != C.Text || C.palette.hair == Color.White)
        is LogoPick.File -> SharpLogo(pick.path, modifier, textColor != C.Text || C.palette.hair == Color.White)
        is LogoPick.Text -> MakeName(pick.name, modifier, textColor)
    }
}

/**
 * Logos at the size they are shown, made once: a picture several times too large, left to the draw call's bilinear
 * filter, turned to mush in the header. Made off the main thread, kept for the box's size.
 */
private object LogoBitmaps {
    private val cache = android.util.LruCache<String, Pair<android.graphics.Bitmap, Boolean>>(8)

    fun cached(ref: String, w: Int, h: Int) = cache.get("$ref|$w|$h")

    /** The logos made for the header go (made again when it is drawn); returns the bytes they held. */
    fun trim(): Long { val n = cache.snapshot().values.sumOf { it.first.byteCount.toLong() }; cache.evictAll(); return n }

    fun make(ctx: android.content.Context, ref: String, boxW: Int, boxH: Int): Pair<android.graphics.Bitmap, Boolean>? {
        val key = "$ref|$boxW|$boxH"
        cache.get(key)?.let { return it }
        val src = if (ref == "res:subaru_logo") android.graphics.BitmapFactory.decodeResource(ctx.resources, R.drawable.subaru_logo) else BrandLogos.bitmap(ctx, ref)
        src ?: return null
        val dark = ref != "res:subaru_logo" && !BrandLogos.isOwn(ref) && BrandLogos.isDark(ref, src)
        val (w, h) = LogoScale.fit(src.width, src.height, boxW, boxH)
        var b: android.graphics.Bitmap = src
        LogoScale.steps(src.width, src.height, w, h).forEach { (sw, sh) -> b = android.graphics.Bitmap.createScaledBitmap(b, sw, sh, true) }
        // made smaller by more than a little: its edges back; an own picture at its size stays as it is
        if (b !== src && src.width >= w * 3 / 2) {
            val px = IntArray(w * h)
            b.getPixels(px, 0, w, 0, 0, w, h)
            val sharp = LogoScale.sharpen(px, w, h)
            b = android.graphics.Bitmap.createBitmap(sharp, w, h, android.graphics.Bitmap.Config.ARGB_8888)
        }
        return (b to dark).also { cache.put(key, it) }
    }
}

@Composable
private fun SharpLogo(ref: String, modifier: Modifier, onDark: Boolean) {
    val ctx = LocalContext.current
    var box by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    // with it: draw it light, a dark logo being invisible on the dark header (and the black start-up screen)
    val bmp by produceState(null as Pair<android.graphics.Bitmap, Boolean>?, ref, box) {
        if (box.width > 0 && box.height > 0) value = LogoBitmaps.cached(ref, box.width, box.height)
            ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { LogoBitmaps.make(ctx, ref, box.width, box.height) }
    }
    Box(modifier.onSizeChanged { box = it }) {
        val pair = bmp ?: return@Box
        val (b, dark) = pair
        Image(
            remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            colorFilter = if (dark && onDark) androidx.compose.ui.graphics.ColorFilter.tint(Color(0xFFE6E8F0), androidx.compose.ui.graphics.BlendMode.SrcIn) else null,
        )
    }
}

/** The make's name in heavy capitals, as large as the box takes. */
@Composable
private fun MakeName(name: String, modifier: Modifier, color: Color) {
    val text = name.uppercase()
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val d = LocalDensity.current
        // a capital of this weight is ~0.68 of the font size wide (with the extra spacing), ~0.72 tall
        val byWidth = with(d) { (maxWidth / (text.length.coerceAtLeast(3) * 0.68f)).toSp().value }
        val byHeight = with(d) { (maxHeight * 0.62f).toSp().value }
        val sp = minOf(byWidth, byHeight).coerceIn(8f, 160f)
        Text(
            text, maxLines = 1, softWrap = false,
            style = TextStyle(fontSize = sp.sp, fontWeight = FontWeight.Black, color = color, letterSpacing = (sp * 0.04f).sp,
                textAlign = TextAlign.Center),
        )
    }
}

/** The pick for this start: the demo drives a Subaru and the header says SUBARU, so the last real car's logo would contradict it. An own picture or the app's name, picked on purpose, stays. */
private fun splashPick(ctx: android.content.Context): SplashPick {
    val s = Repo.settings
    return if (s.demo && (s.splashMode == "subaru" || s.splashMode == "car")) SplashPick.Subaru else BrandLogos.splash(ctx)
}

/**
 * The start-up screen over everything for a moment. The Subaru emblem stays its whole time; the others (the car's logo,
 * an own picture, the app's name) stay a second at most, less once the car's data comes.
 * A tap closes it. The window behind is plain black, so nothing else flashes first.
 * [appOn]: the app is being composed behind it; [onPicture]: time for that, the picture is up (or will not come).
 */
@Composable
fun StartSplash(appOn: Boolean = true, onPicture: () -> Unit = {}) {
    // once per start of the app: the activity is created again on a turn to landscape (phones), a new VIN or a
    // theme change, and a second splash then flashed after the first, possibly a different one
    if (remember { splashShown }) return
    val ctx = LocalContext.current
    val pick = remember { splashPick(ctx) }
    DisposableEffect(Unit) { onDispose { splashShown = true } }
    // a full-screen picture stays its whole time, as the Subaru one always did
    val subaru = pick == SplashPick.Subaru
    var show by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (subaru) { delay(1800); show = false; splashShown = true; return@LaunchedEffect }
        delay(400)
        withTimeoutOrNull(600) { Repo.live.first { it.rpm != null } }
        show = false
        splashShown = true
    }
    androidx.compose.animation.AnimatedVisibility(
        show,
        enter = androidx.compose.animation.EnterTransition.None,
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(if (subaru) 600 else 300)),
    ) {
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .clickable(remember { MutableInteractionSource() }, null) { show = false; onPicture() },
            contentAlignment = Alignment.Center,
        ) {
            when (pick) {
                // drawable-port has an upright version for phones, so cropping never cuts the emblem
                SplashPick.Subaru -> Image(painterResource(R.drawable.splash), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                SplashPick.Name -> AppName()
                is SplashPick.Logo -> {
                    // an own picture takes the whole screen (fitted, on black); a logo sits in the middle
                    val photo = pick.logo is LogoPick.File && Repo.settings.splashMode == "custom"
                    if (photo) LogoView(pick.logo, Modifier.fillMaxSize())
                    else LogoView(pick.logo, Modifier.fillMaxWidth(0.46f).fillMaxHeight(0.38f), Color.White)
                }
            }
        }
    }
}

@Composable
private fun AppName() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            // the name has no make in it, so it fits any car
            androidx.compose.ui.res.stringResource(R.string.app_name), maxLines = 1,
            style = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = 1.sp),
        )
        Spacer(Modifier.height(14.dp))
        Box(Modifier.width(120.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(C.Accent))
    }
}

private val logoModes = listOf("auto" to "Авто по машине", "subaru" to "Subaru", "custom" to "Своя картинка", "none" to "Без логотипа")
private val splashModes = listOf(
    "subaru" to "Авто: Subaru или логотип марки", "car" to "Логотип марки машины",
    "custom" to "Своя картинка", "name" to "Только название",
)

/** Настройки → «Внешний вид»: the header's logo and the start-up screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrandSettings() {
    val ctx = LocalContext.current
    val s = Repo.settings
    Repo.carVersion.collectAsStateWithLifecycle().value
    BrandLogos.version.collectAsStateWithLifecycle().value
    val pickPicture = LocalPickGaugeImage.current
    val logo = s.logoMode
    val splash = s.splashMode

    T("Логотип в шапке", 15.sp)
    T("«Авто»: Subaru или логотип марки по VIN. Нет логотипа марки — её название крупными буквами", 11.sp, C.Sub)
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        logoModes.forEach { (k, l) ->
            Chip(l, logo == k, {
                // an own picture: the gallery first, the mode switches once a picture is in
                if (k == "custom" && BrandLogos.custom(ctx, "logo") == null) pickPicture("brand:logo") else s.logoMode = k
            })
        }
    }
    if (logo == "custom") {
        Spacer(Modifier.height(8.dp))
        PicturePreview(BrandLogos.custom(ctx, "logo")) { pickPicture("brand:logo") }
    }
    Spacer(Modifier.height(14.dp))
    ChoiceRow("Экран загрузки", splashModes, splash) { k ->
        if (k == "custom" && BrandLogos.custom(ctx, "splash") == null) pickPicture("brand:splash") else s.splashMode = k
    }
    if (splash == "custom") {
        Spacer(Modifier.height(8.dp))
        PicturePreview(BrandLogos.custom(ctx, "splash")) { pickPicture("brand:splash") }
    }
    if (splash == "car") {
        val make = CarKind.make.collectAsStateWithLifecycle().value
        T(make?.let { "Сейчас: ${it.name}" } ?: "Марка определится по VIN, пока — название приложения или Subaru", 11.sp, C.Sub)
    }
}

/** The splash has been on in this process (see [StartSplash]). */
private var splashShown = false

@Composable
private fun PicturePreview(path: String?, onPick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(width = 110.dp, height = 58.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black)
                .border(1.dp, C.Border, RoundedCornerShape(10.dp)).padding(6.dp),
        ) { if (path != null) LogoView(LogoPick.File(path), Modifier.fillMaxSize()) }
        Spacer(Modifier.width(10.dp))
        Chip(if (path == null) "Выбрать картинку" else "Другая картинка", false, onPick)
    }
}

/** For [CacheCleaner]: the header's logos at their shown size. */
internal fun trimLogoBitmaps(): Long = LogoBitmaps.trim()
