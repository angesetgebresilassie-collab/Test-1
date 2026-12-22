package com.test1.player

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * How the floating nav bar behaves:
 * Auto = tucks in (icons only) when you scroll down and expands when you scroll up,
 * Tucked = always icons only, Expanded = always icons with labels.
 */
enum class NavMode(val label: String) {
    Auto("Auto"),
    Tucked("Tucked in"),
    Expanded("Expanded"),
}

/**
 * The Account tab's data: a display name, an avatar, and a background image with adjustable blur,
 * plus the nav bar mode. Images are copied (downscaled) into the app's private storage, so they
 * keep working after the original photo is moved or deleted. Everything is saved in
 * SharedPreferences + files.
 *
 * Each value is its own flow so that, for example, dragging the blur slider or typing a name only
 * recomposes the piece of UI that shows it, not the whole Home screen.
 */
class AccountViewModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("account", Context.MODE_PRIVATE)
    private val dir = File(app.filesDir, "account")

    val name = MutableStateFlow(prefs.getString("name", "") ?: "")
    val blurDp = MutableStateFlow(prefs.getFloat("blur", 16f))
    val avatarPath = MutableStateFlow(existing(prefs.getString("avatar", null)))
    val backgroundPath = MutableStateFlow(existing(prefs.getString("background", null)))
    val navMode = MutableStateFlow(
        runCatching { NavMode.valueOf(prefs.getString("navMode", null) ?: "") }.getOrDefault(NavMode.Auto)
    )

    private fun existing(path: String?): String? = path?.takeIf { File(it).exists() }

    fun setName(value: String) {
        name.value = value
        prefs.edit().putString("name", value).apply()
    }

    fun setNavMode(mode: NavMode) {
        navMode.value = mode
        prefs.edit().putString("navMode", mode.name).apply()
    }

    /** Live while the slider moves; [saveBlur] persists it when the finger lifts. */
    fun setBlur(value: Float) {
        blurDp.value = value
    }

    fun saveBlur() {
        prefs.edit().putFloat("blur", blurDp.value).apply()
    }

    fun setAvatar(uri: Uri) = import(uri, "avatar", 512) { avatarPath.value = it }
    fun setBackground(uri: Uri) = import(uri, "background", 1600) { backgroundPath.value = it }
    fun clearAvatar() = remove("avatar") { avatarPath.value = null }
    fun clearBackground() = remove("background") { backgroundPath.value = null }

    private fun import(uri: Uri, kind: String, maxPx: Int, publish: (String?) -> Unit) {
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { copyDownscaled(uri, kind, maxPx) } ?: return@launch
            val old = prefs.getString(kind, null)
            prefs.edit().putString(kind, path).apply()
            publish(path)
            if (old != null && old != path) withContext(Dispatchers.IO) { File(old).delete() }
        }
    }

    private fun remove(kind: String, publish: () -> Unit) {
        val old = prefs.getString(kind, null)
        prefs.edit().remove(kind).apply()
        publish()
        if (old != null) viewModelScope.launch(Dispatchers.IO) { File(old).delete() }
    }

    /** Decodes [uri] at a safe size, fixes the photo's rotation and saves it as a JPEG. */
    private fun copyDownscaled(uri: Uri, kind: String, maxPx: Int): String? = runCatching {
        val resolver = app.contentResolver

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2

        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("could not decode image")

        val orientation = runCatching {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        val rotated = if (degrees != 0f) {
            Bitmap.createBitmap(
                decoded, 0, 0, decoded.width, decoded.height,
                Matrix().apply { postRotate(degrees) }, true,
            )
        } else decoded

        val longest = maxOf(rotated.width, rotated.height)
        val final = if (longest > maxPx) {
            val scale = maxPx.toFloat() / longest
            Bitmap.createScaledBitmap(
                rotated,
                (rotated.width * scale).toInt().coerceAtLeast(1),
                (rotated.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else rotated

        dir.mkdirs()
        // A new file name each time, so the screen reloads even when the user re-picks an image.
        val file = File(dir, "$kind-${System.currentTimeMillis()}.jpg")
        file.outputStream().use { final.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        file.absolutePath
    }.getOrNull()
}

/** Loads a saved image file off the main thread. Keeps showing the previous image while a new one loads. */
@Composable
fun rememberFileImage(path: String?, maxPx: Int): ImageBitmap? {
    val image by produceState<ImageBitmap?>(initialValue = null, path, maxPx) {
        value = if (path == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
            }
        }
    }
    return image
}

/** The accent colour of the background image (null for no image or greyscale art). */
@Composable
fun rememberBackgroundAccent(background: ImageBitmap?): Color? {
    val accent by produceState<Color?>(initialValue = null, background) {
        value = if (background == null) {
            null
        } else {
            withContext(Dispatchers.Default) { background.accentColor() }
        }
    }
    return accent
}

private fun Modifier.softBlur(blurDp: Float): Modifier =
    if (blurDp >= 0.5f) blur(blurDp.dp, BlurredEdgeTreatment.Unbounded) else this

// ---------------------------------------------------------------------------------------------
// Pre-blurred background
//
// Modifier.blur on a full-screen image makes the GPU redo the blur on every frame that anything
// above or around it changes, and the whole screen is the blur source for the nav bar, so it
// would be redone on every scroll frame. Instead the blur is computed once on a small copy of
// the image (a background thread, only when the image or slider changes) and drawn as a plain
// image, which costs next to nothing per frame.
// ---------------------------------------------------------------------------------------------

private const val BLUR_BASE_PX = 480

private fun makeBlurBase(src: ImageBitmap): Bitmap {
    val bmp = src.asAndroidBitmap()
    val soft = if (bmp.config == Bitmap.Config.HARDWARE) bmp.copy(Bitmap.Config.ARGB_8888, false) else bmp
    val longest = maxOf(soft.width, soft.height)
    val scale = BLUR_BASE_PX.toFloat() / longest
    return if (scale < 1f) {
        Bitmap.createScaledBitmap(
            soft,
            (soft.width * scale).toInt().coerceAtLeast(1),
            (soft.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    } else {
        soft
    }
}

/** One horizontal + vertical running-sum box blur pass over a single colour channel. */
private fun boxBlurChannel(a: IntArray, w: Int, h: Int, r: Int) {
    if (r < 1) return
    val tmp = IntArray(maxOf(w, h))
    val div = 2 * r + 1
    for (y in 0 until h) {
        val row = y * w
        var sum = 0
        for (i in -r..r) sum += a[row + i.coerceIn(0, w - 1)]
        for (x in 0 until w) {
            tmp[x] = sum / div
            val add = (x + r + 1).coerceAtMost(w - 1)
            val sub = (x - r).coerceAtLeast(0)
            sum += a[row + add] - a[row + sub]
        }
        for (x in 0 until w) a[row + x] = tmp[x]
    }
    for (x in 0 until w) {
        var sum = 0
        for (i in -r..r) sum += a[i.coerceIn(0, h - 1) * w + x]
        for (y in 0 until h) {
            tmp[y] = sum / div
            val add = (y + r + 1).coerceAtMost(h - 1)
            val sub = (y - r).coerceAtLeast(0)
            sum += a[add * w + x] - a[sub * w + x]
        }
        for (y in 0 until h) a[y * w + x] = tmp[y]
    }
}

/** Three box-blur passes approximate a Gaussian blur well. */
private fun boxBlur(src: Bitmap, radius: Int): Bitmap {
    val w = src.width
    val h = src.height
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)
    val r = IntArray(w * h) { (px[it] shr 16) and 0xFF }
    val g = IntArray(w * h) { (px[it] shr 8) and 0xFF }
    val b = IntArray(w * h) { px[it] and 0xFF }
    repeat(3) {
        boxBlurChannel(r, w, h, radius)
        boxBlurChannel(g, w, h, radius)
        boxBlurChannel(b, w, h, radius)
    }
    for (i in px.indices) {
        px[i] = (0xFF shl 24) or
            (r[i].coerceIn(0, 255) shl 16) or
            (g[i].coerceIn(0, 255) shl 8) or
            b[i].coerceIn(0, 255)
    }
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(px, 0, w, 0, 0, w, h)
    return out
}

/**
 * The background as it should be drawn: the blurred copy for the chosen blur, or the sharp image
 * when blur is ~0. While a new blur is being computed the previous one stays on screen.
 */
@Composable
private fun rememberBlurredBackground(source: ImageBitmap?, blurDp: Float, density: Float): ImageBitmap? {
    val base by produceState<Bitmap?>(initialValue = null, source) {
        value = if (source == null) null else withContext(Dispatchers.Default) { makeBlurBase(source) }
    }
    val blurred by produceState<ImageBitmap?>(initialValue = null, base, blurDp, density) {
        val b = base
        if (b == null || blurDp < 0.5f) {
            value = null
        } else {
            delay(40) // dragging the slider restarts this, so only the settled value is computed
            val ratio = maxOf(b.width, b.height) / 2400f // the copy is much smaller than the screen
            val radius = (blurDp * density * ratio).toInt().coerceAtLeast(1)
            value = withContext(Dispatchers.Default) { boxBlur(b, radius).asImageBitmap() }
        }
    }
    return if (blurDp < 0.5f) source else blurred
}

/**
 * The app-wide background: the user's image blurred by the chosen amount under a dark scrim, or
 * the plain dark colour when none is set. Reads the blur itself, so dragging the slider only
 * redraws this layer.
 */
@Composable
fun AppBackground(bitmap: ImageBitmap?, account: AccountViewModel) {
    val blur by account.blurDp.collectAsState()
    val density = LocalDensity.current.density
    val shown = rememberBlurredBackground(bitmap, blur, density)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (shown != null) {
            Image(
                bitmap = shown,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
            )
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
    }
}

@Composable
fun AccountScreen(
    vm: AccountViewModel,
    avatar: ImageBitmap?,
    background: ImageBitmap?,
    bottomPad: Dp,
) {
    val name by vm.name.collectAsState()
    val blur by vm.blurDp.collectAsState()
    val navMode by vm.navMode.collectAsState()
    val accent = LocalAccent.current
    val imageOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.setAvatar(uri)
    }
    val pickBackground = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.setBackground(uri)
    }
    val cardColors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.80f),
    )

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 16.dp)
            .padding(top = 6.dp, bottom = bottomPad),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Avatar + name card
        Card(
            Modifier.fillMaxWidth().glassRim(28.dp, topAlpha = 0.22f, bottomAlpha = 0.05f),
            shape = RoundedCornerShape(28.dp),
            colors = cardColors,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    Modifier
                        .size(120.dp)
                        .bouncyClickable(0.94f, ripple = false) { pickAvatar.launch(imageOnly) },
                    contentAlignment = Alignment.Center,
                ) {
                    // Accent halo ring
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .border(
                                width = 2.5.dp,
                                brush = Brush.linearGradient(listOf(accent, hueShift(accent, 48f))),
                                shape = CircleShape,
                            )
                            .padding(5.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (avatar != null) {
                            Image(
                                bitmap = avatar,
                                contentDescription = "Avatar",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            Icon(
                                Icons.Rounded.Person,
                                contentDescription = "Choose avatar",
                                modifier = Modifier.size(52.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    // Floating camera edit badge
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(2.dp)
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(accent)
                            .border(2.dp, Color(0xFF0E0F15), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.CameraAlt,
                            contentDescription = "Edit avatar",
                            tint = if (accent.luminance() > 0.52f) Color(0xFF0A0A0F) else Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val avatarBtnSource = remember { MutableInteractionSource() }
                    FilledTonalButton(
                        onClick = { pickAvatar.launch(imageOnly) },
                        interactionSource = avatarBtnSource,
                        modifier = Modifier.pressScale(avatarBtnSource, 0.96f),
                    ) {
                        Text(if (avatar == null) "Choose photo" else "Change photo")
                    }
                    if (avatar != null) {
                        TextButton(onClick = vm::clearAvatar) { Text("Remove") }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = vm::setName,
                    singleLine = true,
                    label = { Text("Your name") },
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Background + blur card
        Card(
            Modifier.fillMaxWidth().glassRim(28.dp, topAlpha = 0.22f, bottomAlpha = 0.05f),
            shape = RoundedCornerShape(28.dp),
            colors = cardColors,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AccountSectionHeader(Icons.Rounded.Wallpaper, "Background", accent)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .glassRim(20.dp, topAlpha = 0.18f)
                        .bouncyClickable(0.97f) { pickBackground.launch(imageOnly) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (background != null) {
                        Image(
                            bitmap = background,
                            contentDescription = "Background preview",
                            modifier = Modifier.fillMaxSize().softBlur(blur),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Text(
                            "Tap to choose a background",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Blur intensity",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.20f))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text(
                            "${blur.toInt()} dp",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }
                Slider(
                    value = blur,
                    onValueChange = vm::setBlur,
                    onValueChangeFinished = vm::saveBlur,
                    valueRange = 0f..40f,
                    enabled = background != null,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { pickBackground.launch(imageOnly) }) {
                        Text(if (background == null) "Choose background" else "Change background")
                    }
                    if (background != null) {
                        TextButton(onClick = vm::clearBackground) { Text("Remove") }
                    }
                }
                Text(
                    "The app's colour comes from this background until you play a song.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Nav bar mode card with connected sliding segmented control
        Card(
            Modifier.fillMaxWidth().glassRim(28.dp, topAlpha = 0.22f, bottomAlpha = 0.05f),
            shape = RoundedCornerShape(28.dp),
            colors = cardColors,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AccountSectionHeader(Icons.Rounded.Navigation, "Navigation bar", accent)
                NavModeSegmentedControl(
                    selected = navMode,
                    accent = accent,
                    onSelect = vm::setNavMode,
                )
                Text(
                    when (navMode) {
                        NavMode.Auto -> "Tucks in when you scroll down and expands when you scroll up."
                        NavMode.Tucked -> "Always tucked in: icons only."
                        NavMode.Expanded -> "Always expanded: icons with labels."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AccountSectionHeader(icon: ImageVector, title: String, accent: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun NavModeSegmentedControl(
    selected: NavMode,
    accent: Color,
    onSelect: (NavMode) -> Unit,
) {
    val modes = NavMode.values()
    val index = modes.indexOf(selected).coerceAtLeast(0)
    val onAccent = if (accent.luminance() > 0.52f) Color(0xFF0A0A0F) else Color.White

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f))
            .glassRim(99.dp, topAlpha = 0.18f, bottomAlpha = 0.04f)
            .padding(4.dp),
    ) {
        val segWidth = maxWidth / modes.size
        val offset by animateDpAsState(
            targetValue = segWidth * index,
            animationSpec = spring(dampingRatio = 0.68f, stiffness = 360f),
            label = "nav_seg_offset",
        )
        // Sliding pill indicator
        Box(
            Modifier
                .offset(x = offset)
                .width(segWidth)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(accent),
        )
        Row(Modifier.fillMaxSize()) {
            modes.forEach { mode ->
                val isSelected = mode == selected
                val textColor by animateColorAsState(
                    if (isSelected) onAccent else Color.White.copy(alpha = 0.78f),
                    tween(200),
                    label = "nav_seg_text",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(mode) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        mode.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = textColor,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
