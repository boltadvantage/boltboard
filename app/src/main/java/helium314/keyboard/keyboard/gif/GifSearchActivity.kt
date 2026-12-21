// SPDX-License-Identifier: GPL-3.0-only
// BoltBoard: GIF picker powered by KLIPY. Shown in a gap above the keyboard, like EmojiSearchActivity.
package helium314.keyboard.keyboard.gif

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.staggeredgrid.LazyHorizontalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PlatformImeOptions
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.emoji.EmojiSearchActivity
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.CloseIcon
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SearchIcon
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

private const val TAG = "gif-search"

class GifSearchActivity : ComponentActivity() {
    private val colors = Settings.getValues().mColors
    private val mainHandler = Handler(Looper.getMainLooper())
    private var screenHeight = 0
    private var imeOpened = false
    private var imeVisible = false
    private var imeClosed = false
    private var selectedUri: String? = null
    private var sending = false

    // UI state
    private val items = mutableStateListOf<GifItem>()
    private var status by mutableStateOf<String?>(null)
    private var loading by mutableStateOf(false)
    private var hasNext = false
    private var nextPage = 1
    private var query = ""
    private var requestToken = 0
    private var searchRunnable: Runnable? = null

    private val closer = Runnable {
        if (!imeVisible) {
            imeClosed = true
            finish()
        }
    }

    @OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        screenHeight = windowManager.defaultDisplay.height
        KeyboardSwitcher.getInstance().resetKeyboardStateToAlphabet()
        val hasKey = KlipyApi.apiKey(this) != null
        enableEdgeToEdge()
        setContent {
            LocalContext.current.setTheme(KeyboardTheme.getKeyboardTheme(this).mStyleId)
            val textColor = Color(colors.get(ColorType.EMOJI_KEY_TEXT))
            Surface(modifier = Modifier.fillMaxSize(), color = Color(0x80000000)) {
                var heightDp by remember { mutableStateOf(0.dp) }
                Column(modifier = Modifier.fillMaxSize().clickable(onClick = { finish() })
                    .windowInsetsPadding(WindowInsets.safeDrawing.exclude(WindowInsets(bottom = heightDp))),
                    verticalArrangement = Arrangement.Bottom
                ) {
                    val localDensity = LocalDensity.current
                    var heightPx by remember { mutableIntStateOf(0) }
                    Column(modifier = Modifier.wrapContentHeight().background(Color(colors.get(ColorType.MAIN_BACKGROUND)))
                        .clickable(false) {}.onGloballyPositioned {
                            val bottom = it.localToScreen(Offset(0f, it.size.height.toFloat())).y.toInt()
                            imeVisible = bottom < screenHeight - 100
                            if (hasKey) {
                                if (imeOpened && !imeVisible && !sending) mainHandler.postDelayed(closer, 200)
                                if (imeVisible && !imeOpened) {
                                    imeOpened = true
                                    mainHandler.removeCallbacks(closer)
                                }
                            }
                            heightPx = it.size.height
                            heightDp = with(localDensity) { it.size.height.toDp() }
                        }) {
                        val fontFamily = remember { KeyboardTypeface.customFontFamily() }
                        Row(modifier = Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { finish() }) {
                                Icon(painter = painterResource(R.drawable.ic_arrow_back),
                                    stringResource(R.string.spoken_description_action_previous), tint = textColor)
                            }
                            Text(text = stringResource(R.string.gif), fontSize = 18.sp, fontFamily = fontFamily,
                                color = textColor, modifier = Modifier.weight(1f))
                            Text(text = stringResource(R.string.boltboard_gif_powered_by), fontSize = 11.sp,
                                fontFamily = fontFamily, color = textColor.copy(alpha = 0.6f),
                                modifier = Modifier.padding(end = 12.dp))
                        }
                        if (!hasKey) {
                            NoKeyContent(textColor)
                        } else {
                            GifGrid(textColor)
                            SearchField(heightPx, fontFamily)
                        }
                    }
                }
            }
        }
        if (hasKey) load(reset = true)
    }

    @androidx.compose.runtime.Composable
    private fun NoKeyContent(textColor: Color) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.boltboard_gif_no_key), color = textColor, textAlign = TextAlign.Center)
            TextButton(onClick = {
                startActivity(Intent().setClassName(packageName, "helium314.keyboard.settings.SettingsActivity")
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                finish()
            }) { Text(stringResource(R.string.boltboard_gif_open_settings)) }
        }
    }

    @androidx.compose.runtime.Composable
    private fun GifGrid(textColor: Color) {
        val gridState = rememberLazyStaggeredGridState()
        val nearEnd by remember {
            derivedStateOf {
                val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                last >= items.size - 6
            }
        }
        LaunchedEffect(nearEnd, items.size) {
            if (nearEnd && hasNext && !loading && items.isNotEmpty()) load(reset = false)
        }
        LaunchedEffect(requestTokenState) { if (items.isEmpty()) gridState.scrollToItem(0) }
        Box(modifier = Modifier.fillMaxWidth().height(gridHeight())) {
            LazyHorizontalStaggeredGrid(
                rows = StaggeredGridCells.Fixed(gridRows()),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                horizontalItemSpacing = 4.dp,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(items, key = { i, it -> "${it.slug}_$i" }) { _, item ->
                    val ratio = (item.previewWidth.toFloat() / item.previewHeight.coerceAtLeast(1)).coerceIn(0.5f, 2.5f)
                    Box(modifier = Modifier.fillMaxHeight().width((rowHeightDp() * ratio).dp).clip(RoundedCornerShape(6.dp))
                        .background(Color(colors.get(ColorType.EMOJI_SEARCH_BACKGROUND)))
                        .clickable { onGifSelected(item) }) {
                        AndroidView(
                            factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                            update = { iv -> bindImage(iv, item.previewUrl) },
                            onReset = { iv -> iv.setImageDrawable(null); iv.tag = null },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
            val msg = status ?: if (loading && items.isEmpty()) "…" else null
            if (msg != null)
                Text(msg, color = textColor, textAlign = TextAlign.Center, modifier = Modifier.align(Alignment.Center).padding(16.dp))
        }
    }

    private var requestTokenState by mutableIntStateOf(0)

    // BoltBoard: big panel like Gboard (about half of the space above the keyboard)
    private fun isLandscape() = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    private fun gridRows() = if (isLandscape()) 1 else 3
    private fun gridHeight() = if (isLandscape()) 110.dp else 330.dp
    private fun rowHeightDp() = if (isLandscape()) 100 else 104

    @OptIn(ExperimentalMaterial3Api::class)
    @androidx.compose.runtime.Composable
    private fun SearchField(heightPx: Int, fontFamily: androidx.compose.ui.text.font.FontFamily?) {
        val focusRequester = remember { FocusRequester() }
        var text by remember { mutableStateOf(TextFieldValue("")) }
        var recents by remember { mutableStateOf(RecentSearches.get(this, RecentSearches.GIF)) }
        if (text.text.isEmpty())
            RecentSearchChips(recents, Color(colors.get(ColorType.KEY_BACKGROUND)), Color(colors.get(ColorType.KEY_TEXT)),
                fontFamily, onSelect = {
                    text = TextFieldValue(it, androidx.compose.ui.text.TextRange(it.length))
                    scheduleSearch(it, 0)
                }, onRemove = {
                    RecentSearches.remove(this, RecentSearches.GIF, it)
                    recents = RecentSearches.get(this, RecentSearches.GIF)
                })
        val textFieldColors = TextFieldDefaults.colors().copy(
            unfocusedContainerColor = Color(colors.get(ColorType.KEY_BACKGROUND)), // BoltBoard: pill like Gboard
            unfocusedIndicatorColor = Color.Transparent, focusedIndicatorColor = Color.Transparent,
            unfocusedTextColor = Color(colors.get(ColorType.EMOJI_SEARCH_TEXT)),
            cursorColor = Color(colors.get(ColorType.EMOJI_SEARCH_TEXT)),
            unfocusedLeadingIconColor = Color(colors.get(ColorType.EMOJI_SEARCH_TEXT)),
            unfocusedTrailingIconColor = Color(colors.get(ColorType.EMOJI_SEARCH_TEXT)),
            unfocusedPlaceholderColor = lerp(Color(colors.get(ColorType.KEY_BACKGROUND)),
                Color(colors.get(ColorType.EMOJI_SEARCH_TEXT)), 0.5f))
        CompositionLocalProvider(
            LocalTextSelectionColors provides textFieldColors.textSelectionColors,
            LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = fontFamily),
        ) {
            BasicTextField(
                value = text,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).clip(RoundedCornerShape(24.dp)).heightIn(40.dp, 44.dp).focusRequester(focusRequester),
                textStyle = TextStyle(fontFamily = fontFamily, textDirection = TextDirection.Content, color = textFieldColors.unfocusedTextColor),
                onValueChange = {
                    val changed = it.text != text.text
                    text = it
                    if (changed) scheduleSearch(it.text, 400)
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Search,
                    platformImeOptions = PlatformImeOptions(
                        EmojiSearchActivity.encodePrivateImeOptions(EmojiSearchActivity.PrivateImeOptions(heightPx)))),
                keyboardActions = KeyboardActions(onSearch = {
                    RecentSearches.add(this@GifSearchActivity, RecentSearches.GIF, text.text) // BoltBoard: remember submitted searches too
                    scheduleSearch(text.text, 0)
                }),
                singleLine = true,
                cursorBrush = SolidColor(textFieldColors.cursorColor)
            ) {
                TextFieldDefaults.DecorationBox(
                    value = text.text,
                    colors = textFieldColors,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    visualTransformation = VisualTransformation.None,
                    innerTextField = it,
                    placeholder = { Text(stringResource(R.string.boltboard_gif_search_hint), fontFamily = fontFamily) },
                    leadingIcon = { SearchIcon() },
                    trailingIcon = {
                        IconButton(onClick = {
                            text = TextFieldValue()
                            scheduleSearch("", 0)
                        }) { CloseIcon(android.R.string.cancel) }
                    },
                    singleLine = true,
                    enabled = true,
                    interactionSource = remember { MutableInteractionSource() },
                )
            }
        }
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
    }

    private fun scheduleSearch(text: String, delayMs: Long) {
        searchRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (text.trim() == query && items.isNotEmpty()) return@Runnable
            query = text.trim()
            load(reset = true)
        }
        searchRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun load(reset: Boolean) {
        if (reset) {
            requestToken++
            requestTokenState = requestToken
            items.clear()
            nextPage = 1
            hasNext = false
        }
        val token = requestToken
        val page = nextPage
        val q = query
        loading = true
        status = null
        executor.execute {
            val result = runCatching { KlipyApi.fetch(applicationContext, q, page) }
            mainHandler.post {
                if (token != requestToken) return@post
                loading = false
                result.onSuccess {
                    items.addAll(it.items)
                    hasNext = it.hasNext && it.items.isNotEmpty()
                    nextPage = page + 1
                    if (items.isEmpty()) status = getString(R.string.boltboard_gif_no_results)
                }.onFailure {
                    Log.w(TAG, "loading failed: ${it.message}")
                    if (items.isEmpty()) status = getString(R.string.boltboard_gif_error, it.message ?: "")
                }
            }
        }
    }

    private fun bindImage(iv: ImageView, url: String) {
        if (iv.tag == url) return
        iv.tag = url
        iv.setImageDrawable(null)
        memoryCache.get(url)?.let { setDrawable(iv, it); return }
        executor.execute {
            val drawable = try {
                val file = File(cacheDir, "gif_preview/" + sha1(url))
                if (!file.exists()) KlipyApi.download(url, file)
                decode(file)
            } catch (e: Exception) {
                Log.w(TAG, "preview failed: ${e.message}")
                null
            } ?: return@execute
            mainHandler.post {
                memoryCache.put(url, drawable)
                if (iv.tag == url) setDrawable(iv, drawable)
            }
        }
    }

    private fun setDrawable(iv: ImageView, d: Drawable) {
        iv.setImageDrawable(d)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && d is AnimatedImageDrawable) d.start()
    }

    private fun decode(file: File): Drawable? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
                // keep previews small to save memory
                val maxDim = 320
                val w = info.size.width
                val h = info.size.height
                if (w > maxDim || h > maxDim) {
                    val scale = maxDim.toFloat() / maxOf(w, h)
                    decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                }
            }
        } else {
            BitmapFactory.decodeFile(file.path)?.let { BitmapDrawable(resources, it) }
        }

    private fun onGifSelected(item: GifItem) {
        if (sending) return
        sending = true
        status = null
        val q = query
        if (q.isNotBlank()) RecentSearches.add(this, RecentSearches.GIF, q)
        executor.execute {
            try {
                val dir = File(cacheDir, GIF_SEND_DIR)
                dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600 * 1000L }?.forEach { it.delete() }
                val safeName = item.slug.replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "gif" }
                val file = File(dir, "$safeName.gif")
                if (!file.exists()) KlipyApi.download(item.sendUrl, file)
                val uri = FileProvider.getUriForFile(applicationContext, "$packageName.gifprovider", file)
                KlipyApi.registerShare(applicationContext, item.slug, q)
                mainHandler.post {
                    selectedUri = uri.toString()
                    finish()
                }
            } catch (e: Exception) {
                Log.w(TAG, "sending failed: ${e.message}")
                mainHandler.post {
                    sending = false
                    status = getString(R.string.boltboard_gif_error, e.message ?: "")
                }
            }
        }
    }

    override fun onStop() {
        val intent = Intent(GIF_SEARCH_DONE_ACTION).setPackage(packageName).putExtra(IME_CLOSED_KEY, imeClosed)
        selectedUri?.let { intent.putExtra(GIF_URI_KEY, it) }
        selectedUri = null
        sendBroadcast(intent)
        super.onStop()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        const val GIF_SEARCH_DONE_ACTION = "GIF_SEARCH_DONE"
        const val IME_CLOSED_KEY = "IME_CLOSED"
        const val GIF_URI_KEY = "GIF_URI"
        const val GIF_SEND_DIR = "gif_send"
        private val executor = Executors.newFixedThreadPool(4)
        private val memoryCache = LruCache<String, Drawable>(48)

        private fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
