package `in`.suneha.app.ui.screens

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import `in`.suneha.app.ui.pdf.PdfSearchMatch
import `in`.suneha.app.ui.pdf.PdfTextExtractor
import `in`.suneha.app.ui.pdf.PdfTextIndex
import `in`.suneha.app.ui.pdf.normalizePdfSearchText
import `in`.suneha.app.ui.pdf.searchInPdfTextIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 4f
private const val DOUBLE_TAP_ZOOM = 2.5f
private const val MAX_BITMAP_PIXELS = 8_500_000
private const val SCRUBBER_MIN_PAGES = 10

private data class PageCacheKey(val pageIndex: Int, val tier: Int)

private data class CachedPdfPage(
    val image: ImageBitmap,
    val aspectRatio: Float,
    val pageWidthPt: Float,
    val pageHeightPt: Float,
    val byteCount: Int,
)

private class PdfBitmapCache(maxBytes: Int) : LruCache<PageCacheKey, CachedPdfPage>(maxBytes) {
    override fun sizeOf(key: PageCacheKey, value: CachedPdfPage): Int = value.byteCount.coerceAtLeast(1)

    fun bestForPage(pageIndex: Int, desiredTier: Int): CachedPdfPage? {
        get(PageCacheKey(pageIndex, desiredTier))?.let { return it }
        for (tier in (desiredTier - 1) downTo 1) {
            get(PageCacheKey(pageIndex, tier))?.let { return it }
        }
        for (tier in (desiredTier + 1)..3) {
            get(PageCacheKey(pageIndex, tier))?.let { return it }
        }
        return null
    }
}

private class PdfRendererHolder(
    val renderer: PdfRenderer,
    val descriptor: ParcelFileDescriptor,
    val mutex: Mutex = Mutex(),
    @Volatile var isClosed: Boolean = false,
)

private sealed interface Api35PageSearchOutcome {
    data object Unavailable : Api35PageSearchOutcome
    data class Ok(
        val matches: List<PdfSearchMatch>,
        val hasText: Boolean,
    ) : Api35PageSearchOutcome
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    title: String,
    pdfFile: File,
    onBack: () -> Unit,
    pdfIsScanned: Boolean = false,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val bitmapCache = remember(pdfFile.absolutePath) {
        val maxMem = Runtime.getRuntime().maxMemory().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val budget = (maxMem / 6).coerceIn(24 * 1024 * 1024, 72 * 1024 * 1024)
        PdfBitmapCache(budget)
    }
    val aspectRatios = remember(pdfFile.absolutePath) { mutableStateMapOf<Int, Float>() }

    var holder by remember(pdfFile.absolutePath) { mutableStateOf<PdfRendererHolder?>(null) }
    var pageCount by remember(pdfFile.absolutePath) { mutableIntStateOf(0) }
    var openError by remember(pdfFile.absolutePath) { mutableStateOf<String?>(null) }

    // Zoom & pan state
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var settledTier by remember { mutableIntStateOf(1) }

    // Search state
    var isSearchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var scanProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var matches by remember { mutableStateOf<List<PdfSearchMatch>>(emptyList()) }
    var activeMatchIndex by remember { mutableIntStateOf(0) }
    var fallbackTextIndex by remember(pdfFile.absolutePath) { mutableStateOf<PdfTextIndex?>(null) }
    var api35Unavailable by remember(pdfFile.absolutePath) { mutableStateOf(false) }
    var detectedScanned by remember(pdfFile.absolutePath) { mutableStateOf(false) }
    var scannedBannerDismissed by remember(pdfFile.absolutePath) { mutableStateOf(false) }
    var jumpToFirstAfterSearch by remember { mutableStateOf(false) }

    val isEffectivelyScanned = pdfIsScanned || detectedScanned
    val showScannedBanner = isEffectivelyScanned && !scannedBannerDismissed

    // Dialog & saving state
    var showJumpDialog by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPageIndex by remember { mutableIntStateOf(0) }

    val searchFocusRequester = remember { FocusRequester() }

    // Open & safely close PdfRenderer without racing IO renders/searches
    DisposableEffect(pdfFile.absolutePath) {
        val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var openedHolder: PdfRendererHolder? = null
        try {
            val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            val pdfRenderer = PdfRenderer(pfd)
            openedHolder = PdfRendererHolder(renderer = pdfRenderer, descriptor = pfd)
            holder = openedHolder
            pageCount = pdfRenderer.pageCount
        } catch (e: Exception) {
            openError = e.message ?: "Unable to render PDF"
        }

        onDispose {
            holder = null
            bitmapCache.evictAll()
            val h = openedHolder
            if (h != null) {
                h.isClosed = true
                cleanupScope.launch {
                    h.mutex.withLock {
                        runCatching { h.renderer.close() }
                        runCatching { h.descriptor.close() }
                    }
                    cleanupScope.cancel()
                }
            } else {
                cleanupScope.cancel()
            }
        }
    }

    // Intercept back press to exit search first
    BackHandler(enabled = isSearchOpen) {
        isSearchOpen = false
        searchQuery = ""
        matches = emptyList()
        activeMatchIndex = 0
        focusManager.clearFocus()
    }

    // Focus search input when toggled open
    LaunchedEffect(isSearchOpen) {
        if (isSearchOpen) {
            delay(80)
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    // Debounce zoom tier upgrades so pinching doesn't re-render bitmaps every frame
    LaunchedEffect(zoomScale) {
        delay(140)
        settledTier = when {
            zoomScale < 1.35f -> 1
            zoomScale < 2.35f -> 2
            else -> 3
        }
    }

    val currentVisiblePage by remember {
        derivedStateOf {
            val layout = listState.layoutInfo
            val visible = layout.visibleItemsInfo
            if (visible.isEmpty()) return@derivedStateOf 0
            val vpStart = layout.viewportStartOffset
            val vpEnd = layout.viewportEndOffset
            visible.maxByOrNull { item ->
                val top = maxOf(item.offset, vpStart)
                val bottom = minOf(item.offset + item.size, vpEnd)
                (bottom - top).coerceAtLeast(0)
            }?.index ?: visible.first().index
        }
    }

    val visiblePageIndices by remember {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo.map { it.index }.toSet()
        }
    }

    val matchesByPage by remember(matches) {
        derivedStateOf { matches.groupBy { it.pageIndex } }
    }

    val activeMatch = matches.getOrNull(activeMatchIndex)

    suspend fun jumpToPage(pageIndex: Int, resetPan: Boolean = true) {
        if (pageCount <= 0) return
        val target = pageIndex.coerceIn(0, pageCount - 1)
        if (resetPan && zoomScale > 1.01f) {
            offsetY = 0f
        }
        val dist = abs(target - listState.firstVisibleItemIndex)
        if (dist <= 6) {
            listState.animateScrollToItem(target)
        } else {
            listState.scrollToItem(target)
        }
    }

    fun navigateMatch(delta: Int) {
        if (matches.isEmpty()) return
        val next = (activeMatchIndex + delta + matches.size) % matches.size
        activeMatchIndex = next
        scope.launch { jumpToPage(matches[next].pageIndex) }
    }

    // Run search when query changes (API 35 PdfRenderer.Page.searchText with pure-Kotlin fallback)
    LaunchedEffect(searchQuery, isSearchOpen, holder, pageCount, pdfIsScanned, api35Unavailable) {
        val raw = searchQuery.trim()
        if (!isSearchOpen || raw.isEmpty()) {
            matches = emptyList()
            activeMatchIndex = 0
            isSearching = false
            scanProgress = null
            return@LaunchedEffect
        }
        if (pdfIsScanned) {
            matches = emptyList()
            isSearching = false
            scannedBannerDismissed = false
            return@LaunchedEffect
        }
        val h = holder ?: return@LaunchedEffect
        if (pageCount <= 0) return@LaunchedEffect

        delay(220)
        isSearching = true
        val normalizedQuery = normalizePdfSearchText(raw)
        if (normalizedQuery.isEmpty()) {
            isSearching = false
            return@LaunchedEffect
        }

        val useApi35 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && !api35Unavailable
        if (useApi35) {
            var failedApi35 = false
            var foundAnyText = fallbackTextIndex?.hasAnyText == true
            val collected = ArrayList<PdfSearchMatch>()
            for (p in 0 until pageCount) {
                if (h.isClosed) break
                scanProgress = Pair(p + 1, pageCount)
                val outcome = withContext(Dispatchers.IO) {
                    h.mutex.withLock {
                        if (h.isClosed) return@withLock null
                        try {
                            h.renderer.openPage(p).use { page ->
                                val pageMatches = page.searchText(normalizedQuery)
                                val mapped = pageMatches.mapIndexed { idx, pm ->
                                    PdfSearchMatch(
                                        pageIndex = p,
                                        matchIndexOnPage = idx,
                                        bounds = pm.bounds,
                                    )
                                }
                                val hasText = foundAnyText ||
                                    pageMatches.isNotEmpty() ||
                                    page.textContents.any { it.text.isNotBlank() }
                                Api35PageSearchOutcome.Ok(mapped, hasText)
                            }
                        } catch (_: UnsupportedOperationException) {
                            Api35PageSearchOutcome.Unavailable
                        } catch (_: NoSuchMethodError) {
                            Api35PageSearchOutcome.Unavailable
                        } catch (_: Exception) {
                            Api35PageSearchOutcome.Ok(emptyList(), foundAnyText)
                        }
                    }
                }
                when (outcome) {
                    null -> continue
                    Api35PageSearchOutcome.Unavailable -> {
                        failedApi35 = true
                        break
                    }
                    is Api35PageSearchOutcome.Ok -> {
                        if (outcome.hasText) foundAnyText = true
                        collected.addAll(outcome.matches)
                    }
                }
            }
            if (!failedApi35) {
                if (!foundAnyText) {
                    detectedScanned = true
                    scannedBannerDismissed = false
                }
                matches = collected
                if (collected.isNotEmpty()) {
                    val nearest = if (jumpToFirstAfterSearch) {
                        jumpToFirstAfterSearch = false
                        collected.indexOfFirst { it.pageIndex >= currentVisiblePage }.takeIf { it >= 0 } ?: 0
                    } else {
                        activeMatchIndex.coerceIn(0, collected.lastIndex)
                    }
                    activeMatchIndex = nearest
                    jumpToPage(collected[nearest].pageIndex)
                } else {
                    activeMatchIndex = 0
                }
                scanProgress = null
                isSearching = false
                return@LaunchedEffect
            } else {
                api35Unavailable = true
            }
        }

        // Pure-Kotlin fallback for API 26–34 (or if API 35 threw UnsupportedOperationException)
        val index = fallbackTextIndex ?: withContext(Dispatchers.IO) {
            PdfTextExtractor.extract(
                file = pdfFile,
                expectedPageCount = pageCount,
                shouldContinue = { !h.isClosed },
                onProgress = { done, total -> scanProgress = Pair(done, total) },
            )
        }.also { extracted ->
            if (extracted.pageTexts.isNotEmpty() || extracted.isEncrypted) {
                fallbackTextIndex = extracted
            }
            if (!extracted.hasAnyText && !extracted.isEncrypted) {
                detectedScanned = true
                scannedBannerDismissed = false
            }
        }

        val found = withContext(Dispatchers.Default) {
            searchInPdfTextIndex(index, normalizedQuery)
        }
        matches = found
        if (found.isNotEmpty()) {
            val nearest = if (jumpToFirstAfterSearch) {
                jumpToFirstAfterSearch = false
                found.indexOfFirst { it.pageIndex >= currentVisiblePage }.takeIf { it >= 0 } ?: 0
            } else {
                activeMatchIndex.coerceIn(0, found.lastIndex)
            }
            activeMatchIndex = nearest
            jumpToPage(found[nearest].pageIndex)
        } else {
            activeMatchIndex = 0
        }
        scanProgress = null
        isSearching = false
    }

    fun startSaveToDownloads() {
        if (isSaving) return
        isSaving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                savePdfToDownloads(context, pdfFile, title)
            }
            isSaving = false
            result.onSuccess { savedName ->
                Toast.makeText(
                    context,
                    "Saved to Downloads/$savedName",
                    Toast.LENGTH_SHORT,
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    err.message ?: "Could not save PDF to Downloads",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    val legacyStoragePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startSaveToDownloads()
        } else {
            Toast.makeText(
                context,
                "Storage permission needed to save to Downloads",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun onSaveClick() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return
            }
        }
        startSaveToDownloads()
    }

    fun openExternally() {
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pdfFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Open PDF with"))
        }.onFailure {
            Toast.makeText(context, "No external PDF viewer installed", Toast.LENGTH_SHORT).show()
        }
    }

    fun sharePdf() {
        runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pdfFile,
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share PDF"))
        }.onFailure {
            Toast.makeText(context, "Unable to share PDF", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
                TopAppBar(
                    title = {
                        if (isSearchOpen) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        text = "Search roll no. or name...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = {
                                        searchQuery = it
                                        jumpToFirstAfterSearch = true
                                    },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                                        color = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = {
                                            focusManager.clearFocus()
                                            if (matches.isNotEmpty()) navigateMatch(1)
                                        },
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(searchFocusRequester),
                                )
                            }
                        } else {
                            Text(
                                text = title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (isSearchOpen) {
                                    isSearchOpen = false
                                    searchQuery = ""
                                    matches = emptyList()
                                    activeMatchIndex = 0
                                    focusManager.clearFocus()
                                } else {
                                    onBack()
                                }
                            },
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = if (isSearchOpen) "Close search" else "Back",
                            )
                        }
                    },
                    actions = {
                        if (isSearchOpen) {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        searchQuery = ""
                                        matches = emptyList()
                                        activeMatchIndex = 0
                                    },
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Clear search",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    if (isEffectivelyScanned) {
                                        scannedBannerDismissed = false
                                        Toast.makeText(
                                            context,
                                            "This official PDF is a scanned image — text search isn't available",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    } else {
                                        isSearchOpen = true
                                    }
                                },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Search,
                                    contentDescription = "Search inside PDF",
                                    tint = if (isEffectivelyScanned) {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                            IconButton(
                                onClick = ::onSaveClick,
                                enabled = !isSaving,
                                modifier = Modifier.size(40.dp),
                            ) {
                                if (isSaving) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.Download,
                                        contentDescription = "Save to Downloads",
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = ::sharePdf,
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Share,
                                    contentDescription = "Share PDF",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            IconButton(
                                onClick = ::openExternally,
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = "Open externally",
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    windowInsets = TopAppBarDefaults.windowInsets
                        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Top)),
                )

                // Match controls bar when search is active
                AnimatedVisibility(visible = isSearchOpen) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val statusText = when {
                                isSearching -> {
                                    val p = scanProgress
                                    if (p != null) "Scanning page ${p.first} / ${p.second}..." else "Searching..."
                                }
                                searchQuery.isBlank() -> "Enter a roll number or name"
                                matches.isEmpty() -> "No matches found"
                                else -> {
                                    val pageLabel = activeMatch?.let { " • p.${it.pageIndex + 1}" } ?: ""
                                    "${activeMatchIndex + 1} / ${matches.size}$pageLabel"
                                }
                            }
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (matches.isEmpty() && searchQuery.isNotBlank() && !isSearching) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { navigateMatch(-1) },
                                    enabled = matches.isNotEmpty(),
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = "Previous match",
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { navigateMatch(1) },
                                    enabled = matches.isNotEmpty(),
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Next match",
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                        if (isSearching) {
                            val prog = scanProgress
                            if (prog != null && prog.second > 0) {
                                LinearProgressIndicator(
                                    progress = { prog.first.toFloat() / prog.second.toFloat() },
                                    modifier = Modifier.fillMaxWidth().height(2.dp),
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().height(2.dp),
                                )
                            }
                        }
                    }
                }

                // Subtle banner for scanned/image-only official PDFs
                AnimatedVisibility(visible = showScannedBanner) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Rounded.DocumentScanner,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "This official PDF is a scanned image, so text search isn't available.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { scannedBannerDismissed = true },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Dismiss notice",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        if (openError != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = openError!!, color = MaterialTheme.colorScheme.error)
            }
            return@Scaffold
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .clipToBounds(),
        ) {
            val containerWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
            val currentScale by rememberUpdatedState(zoomScale)
            val currentOffsetX by rememberUpdatedState(offsetX)
            val currentOffsetY by rememberUpdatedState(offsetY)

            fun clampOffsets(rawX: Float, rawY: Float, scale: Float): Offset {
                val maxX = (containerWidthPx * (scale - 1f)) / 2f
                val maxY = (containerHeightPx * (scale - 1f)) / 2f
                return Offset(
                    x = rawX.coerceIn(-maxX, maxX),
                    y = rawY.coerceIn(-maxY, maxY),
                )
            }

            // Gesture layer:
            // - At 1x zoom: single-finger vertical drag passes straight through to LazyColumn;
            //   two-finger pinch zooms smoothly around centroid.
            // - When zoomed (> 1.01x): single-finger pans X/Y and forwards vertical overflow
            //   past viewport edge directly to LazyColumn so students can browse continuously.
            // - Double-tap zooms to 2.5x centered on tap point or resets to 1x.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(containerWidthPx, containerHeightPx) {
                        detectTapGestures(
                            onDoubleTap = { tapOffset ->
                                val startScale = currentScale
                                val startX = currentOffsetX
                                val startY = currentOffsetY
                                val targetScale = if (startScale > 1.08f) MIN_ZOOM else DOUBLE_TAP_ZOOM
                                val targetOffset = if (targetScale == MIN_ZOOM) {
                                    Offset.Zero
                                } else {
                                    val cx = containerWidthPx / 2f
                                    val cy = containerHeightPx / 2f
                                    // Anchor the tapped location under the user's finger
                                    clampOffsets(
                                        rawX = (cx - tapOffset.x) * (targetScale - 1f),
                                        rawY = (cy - tapOffset.y) * (targetScale - 1f),
                                        scale = targetScale,
                                    )
                                }
                                scope.launch {
                                    val anim = Animatable(0f)
                                    anim.animateTo(1f, tween(durationMillis = 220)) {
                                        val t = value
                                        zoomScale = startScale + (targetScale - startScale) * t
                                        offsetX = startX + (targetOffset.x - startX) * t
                                        offsetY = startY + (targetOffset.y - startY) * t
                                    }
                                    if (targetScale <= 1.02f) {
                                        zoomScale = MIN_ZOOM
                                        offsetX = 0f
                                        offsetY = 0f
                                    }
                                }
                            },
                        )
                    }
                    .pointerInput(containerWidthPx, containerHeightPx) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                val isPinching = pressedCount >= 2
                                val isZoomed = currentScale > 1.01f

                                if (isPinching) {
                                    val zoomChange = event.calculateZoom()
                                    val panChange = event.calculatePan()
                                    val centroid = event.calculateCentroid(useCurrent = true)

                                    val oldScale = currentScale
                                    val newScale = (oldScale * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
                                    val scaleFactor = newScale / oldScale

                                    val cx = containerWidthPx / 2f
                                    val cy = containerHeightPx / 2f
                                    val rawX = if (centroid != Offset.Unspecified) {
                                        (currentOffsetX - (centroid.x - cx)) * scaleFactor + (centroid.x - cx) + panChange.x
                                    } else {
                                        currentOffsetX + panChange.x
                                    }
                                    val rawY = if (centroid != Offset.Unspecified) {
                                        (currentOffsetY - (centroid.y - cy)) * scaleFactor + (centroid.y - cy) + panChange.y
                                    } else {
                                        currentOffsetY + panChange.y
                                    }
                                    val clamped = clampOffsets(rawX, rawY, newScale)
                                    zoomScale = newScale
                                    offsetX = if (newScale <= 1.01f) 0f else clamped.x
                                    offsetY = if (newScale <= 1.01f) 0f else clamped.y

                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } else if (isZoomed && pressedCount == 1) {
                                    val panChange = event.calculatePan()
                                    if (panChange != Offset.Zero) {
                                        val maxX = (containerWidthPx * (currentScale - 1f)) / 2f
                                        val maxY = (containerHeightPx * (currentScale - 1f)) / 2f
                                        val targetY = currentOffsetY + panChange.y
                                        val clampedY = targetY.coerceIn(-maxY, maxY)
                                        val excessY = targetY - clampedY

                                        offsetX = (currentOffsetX + panChange.x).coerceIn(-maxX, maxX)
                                        offsetY = clampedY

                                        // Continuously scroll underlying LazyColumn past zoomed viewport edge
                                        if (abs(excessY) > 0.5f) {
                                            listState.dispatchRawDelta(-excessY / currentScale)
                                        }
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })

                            // Snap cleanly back to 1x if barely zoomed
                            if (currentScale < 1.05f && currentScale != MIN_ZOOM) {
                                zoomScale = MIN_ZOOM
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    },
            ) {
                LazyColumn(
                    state = listState,
                    userScrollEnabled = zoomScale <= 1.01f,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoomScale
                            scaleY = zoomScale
                            translationX = offsetX
                            translationY = offsetY
                        },
                    contentPadding = PaddingValues(
                        top = 8.dp,
                        bottom = innerPadding.calculateBottomPadding() + 68.dp,
                        start = 10.dp,
                        end = 10.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(count = pageCount, key = { it }) { pageIndex ->
                        val pageMatches = matchesByPage[pageIndex].orEmpty()
                        val isActivePage = activeMatch?.pageIndex == pageIndex
                        val desiredTier = if (pageIndex in visiblePageIndices) settledTier else 1
                        val baseWidthPx = (containerWidthPx - with(density) { 20.dp.toPx() }).roundToInt()

                        PdfPageCard(
                            holder = holder,
                            cache = bitmapCache,
                            pageIndex = pageIndex,
                            totalPages = pageCount,
                            baseWidthPx = baseWidthPx,
                            desiredTier = desiredTier,
                            cachedAspect = aspectRatios[pageIndex],
                            onAspectMeasured = { ratio -> aspectRatios[pageIndex] = ratio },
                            pageMatches = pageMatches,
                            activeMatchOnPage = if (isActivePage) activeMatch else null,
                        )
                    }
                }
            }

            // Bottom floating Page X / Y pill (tap to jump) + optional zoom badge
            if (pageCount > 0) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = innerPadding.calculateBottomPadding() + 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.88f),
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = pageCount > 1) { showJumpDialog = true },
                    ) {
                        val displayPage = if (isScrubbing) scrubPageIndex + 1 else currentVisiblePage + 1
                        Text(
                            text = "Page $displayPage / $pageCount",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }

                    AnimatedVisibility(
                        visible = zoomScale > 1.05f,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
                            shadowElevation = 4.dp,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    zoomScale = MIN_ZOOM
                                    offsetX = 0f
                                    offsetY = 0f
                                },
                        ) {
                            Text(
                                text = "${String.format(java.util.Locale.US, "%.1f", zoomScale)}×",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            // Draggable fast-scroll thumb scrubber for 10+ page PDFs (hidden while zoomed in)
            if (pageCount >= SCRUBBER_MIN_PAGES && zoomScale <= 1.01f) {
                FastPageScrubber(
                    pageCount = pageCount,
                    currentPageIndex = currentVisiblePage,
                    bottomInset = innerPadding.calculateBottomPadding() + 56.dp,
                    onScrubStart = { idx ->
                        isScrubbing = true
                        scrubPageIndex = idx
                    },
                    onScrubChange = { idx ->
                        scrubPageIndex = idx
                        scope.launch { listState.scrollToItem(idx) }
                    },
                    onScrubEnd = {
                        isScrubbing = false
                    },
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }

    if (showJumpDialog) {
        JumpToPageDialog(
            currentPage = currentVisiblePage + 1,
            pageCount = pageCount,
            onDismiss = { showJumpDialog = false },
            onJump = { oneBasedPage ->
                showJumpDialog = false
                scope.launch { jumpToPage(oneBasedPage - 1) }
            },
        )
    }
}

@Composable
private fun PdfPageCard(
    holder: PdfRendererHolder?,
    cache: PdfBitmapCache,
    pageIndex: Int,
    totalPages: Int,
    baseWidthPx: Int,
    desiredTier: Int,
    cachedAspect: Float?,
    onAspectMeasured: (Float) -> Unit,
    pageMatches: List<PdfSearchMatch>,
    activeMatchOnPage: PdfSearchMatch?,
) {
    var cachedPage by remember(pageIndex, holder) {
        mutableStateOf(cache.bestForPage(pageIndex, desiredTier))
    }
    val aspect = cachedPage?.aspectRatio ?: cachedAspect ?: 0.71f

    LaunchedEffect(pageIndex, holder, desiredTier, baseWidthPx) {
        val h = holder ?: return@LaunchedEffect
        val exactKey = PageCacheKey(pageIndex, desiredTier)
        val existingExact = cache.get(exactKey)
        if (existingExact != null) {
            cachedPage = existingExact
            onAspectMeasured(existingExact.aspectRatio)
            return@LaunchedEffect
        }
        // Keep displaying lower-tier bitmap while higher-tier renders
        if (cachedPage == null) {
            cache.bestForPage(pageIndex, desiredTier)?.let { cachedPage = it }
        }

        val rendered = withContext(Dispatchers.IO) {
            h.mutex.withLock {
                if (h.isClosed) return@withLock null
                runCatching {
                    h.renderer.openPage(pageIndex).use { page ->
                        val pageW = page.width.coerceAtLeast(1)
                        val pageH = page.height.coerceAtLeast(1)
                        val ratio = pageW.toFloat() / pageH.toFloat()
                        val targetWidth = when (desiredTier) {
                            1 -> baseWidthPx.coerceIn(720, 1280)
                            2 -> maxOf(baseWidthPx, 1920).coerceAtMost(1920)
                            else -> maxOf(baseWidthPx, 2400).coerceAtMost(2400)
                        }
                        var width = targetWidth
                        var height = (width / ratio).roundToInt().coerceAtLeast(1)
                        val pixels = width.toLong() * height.toLong()
                        if (pixels > MAX_BITMAP_PIXELS) {
                            val shrink = kotlin.math.sqrt(MAX_BITMAP_PIXELS.toDouble() / pixels.toDouble())
                            width = (width * shrink).roundToInt().coerceAtLeast(1)
                            height = (height * shrink).roundToInt().coerceAtLeast(1)
                        }
                        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(AndroidColor.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        CachedPdfPage(
                            image = bmp.asImageBitmap(),
                            aspectRatio = ratio,
                            pageWidthPt = pageW.toFloat(),
                            pageHeightPt = pageH.toFloat(),
                            byteCount = bmp.allocationByteCount,
                        )
                    }
                }.getOrNull()
            }
        }
        if (rendered != null) {
            cache.put(exactKey, rendered)
            cachedPage = rendered
            onAspectMeasured(rendered.aspectRatio)
        }
    }

    val hasMatches = pageMatches.isNotEmpty()
    val hasActiveMatch = activeMatchOnPage != null
    val borderColor = when {
        hasActiveMatch -> Color(0xFFFF9800)
        hasMatches -> Color(0xFFFFC107)
        else -> Color.Transparent
    }
    val hasBoundsHighlights = pageMatches.any { it.bounds.isNotEmpty() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspect)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White)
            .then(
                if (hasMatches) {
                    Modifier.border(
                        width = if (hasActiveMatch) 2.5.dp else 1.5.dp,
                        color = borderColor,
                        shape = RoundedCornerShape(12.dp),
                    )
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val pageData = cachedPage
        if (pageData != null) {
            Image(
                bitmap = pageData.image,
                contentDescription = "Page ${pageIndex + 1} of $totalPages",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxSize(),
            )

            // Exact highlight overlays when API 35 PdfRenderer returned match bounds
            if (hasBoundsHighlights) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val sx = size.width / pageData.pageWidthPt
                    val sy = size.height / pageData.pageHeightPt
                    for (match in pageMatches) {
                        val isActive = activeMatchOnPage?.matchIndexOnPage == match.matchIndexOnPage
                        val fill = if (isActive) {
                            Color(0xFFFF9800).copy(alpha = 0.42f)
                        } else {
                            Color(0xFFFFEB3B).copy(alpha = 0.30f)
                        }
                        val stroke = if (isActive) {
                            Color(0xFFE65100).copy(alpha = 0.9f)
                        } else {
                            Color(0xFFFBC02D).copy(alpha = 0.6f)
                        }
                        for (rect in match.bounds) {
                            val pad = 1.5f
                            val topLeft = Offset((rect.left - pad) * sx, (rect.top - pad) * sy)
                            val rectSize = Size(
                                (rect.width() + pad * 2f) * sx,
                                (rect.height() + pad * 2f) * sy,
                            )
                            drawRoundRect(
                                color = fill,
                                topLeft = topLeft,
                                size = rectSize,
                                cornerRadius = CornerRadius(3f, 3f),
                            )
                            drawRoundRect(
                                color = stroke,
                                topLeft = topLeft,
                                size = rectSize,
                                cornerRadius = CornerRadius(3f, 3f),
                                style = Stroke(width = if (isActive) 2.5f else 1.2f),
                            )
                        }
                    }
                }
            }

            // Subtle match pill when a page matches (especially helpful on API 26–34 fallback without bounds)
            if (hasMatches) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (hasActiveMatch) Color(0xFFE65100) else Color(0xFFF9A825),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp),
                ) {
                    val label = if (pageMatches.size == 1) "1 match" else "${pageMatches.size} matches"
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
        } else {
            CircularProgressIndicator(modifier = Modifier.padding(16.dp))
        }
    }
}

@Composable
private fun FastPageScrubber(
    pageCount: Int,
    currentPageIndex: Int,
    bottomInset: androidx.compose.ui.unit.Dp,
    onScrubStart: (Int) -> Unit,
    onScrubChange: (Int) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val fraction = if (isDragging) {
        dragFraction
    } else if (pageCount > 1) {
        currentPageIndex.toFloat() / (pageCount - 1).toFloat()
    } else {
        0f
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxHeight()
            .padding(top = 12.dp, bottom = bottomInset)
            .width(120.dp),
    ) {
        val density = LocalDensity.current
        val thumbHeightPx = with(density) { 48.dp.toPx() }
        val trackHeightPx = (constraints.maxHeight.toFloat() - thumbHeightPx).coerceAtLeast(1f)
        val thumbOffsetYPx = (fraction * trackHeightPx).roundToInt()

        // Floating page indicator bubble while dragging
        if (isDragging) {
            val activeIdx = (fraction * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(-with(density) { 40.dp.roundToPx() }, thumbOffsetYPx + with(density) { 8.dp.roundToPx() }) },
            ) {
                Text(
                    text = "p.${activeIdx + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
        }

        // Draggable pill handle flush against right edge
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp),
            color = if (isDragging) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f)
            },
            shadowElevation = if (isDragging) 6.dp else 2.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, thumbOffsetYPx) }
                .size(width = 30.dp, height = 48.dp)
                .pointerInput(pageCount, trackHeightPx) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            isDragging = true
                            val startFrac = if (pageCount > 1) {
                                currentPageIndex.toFloat() / (pageCount - 1).toFloat()
                            } else 0f
                            dragFraction = startFrac
                            onScrubStart(currentPageIndex)
                        },
                        onDragEnd = {
                            isDragging = false
                            onScrubEnd()
                        },
                        onDragCancel = {
                            isDragging = false
                            onScrubEnd()
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            dragFraction = (dragFraction + dragAmount / trackHeightPx).coerceIn(0f, 1f)
                            val targetIdx = (dragFraction * (pageCount - 1)).roundToInt().coerceIn(0, pageCount - 1)
                            onScrubChange(targetIdx)
                        },
                    )
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.UnfoldMore,
                    contentDescription = "Fast scroll pages",
                    tint = if (isDragging) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun JumpToPageDialog(
    currentPage: Int,
    pageCount: Int,
    onDismiss: () -> Unit,
    onJump: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(currentPage.toString()) }
    val parsed = text.trim().toIntOrNull()
    val isValid = parsed != null && parsed in 1..pageCount
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(80)
        runCatching { focusRequester.requestFocus() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jump to page", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter a page number between 1 and $pageCount.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { value ->
                        if (value.all { it.isDigit() } && value.length <= 5) {
                            text = value
                        }
                    },
                    singleLine = true,
                    isError = text.isNotEmpty() && !isValid,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(
                        onGo = { if (isValid) onJump(parsed!!) },
                    ),
                    placeholder = { Text("1 – $pageCount") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (isValid) onJump(parsed!!) },
                enabled = isValid,
            ) {
                Text("Go")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

private fun sanitizePdfFileName(title: String, fallback: File): String {
    val cleaned = title
        .replace(Regex("""[\\/:*?"<>|]+"""), " ")
        .replace(Regex("""\s+"""), "_")
        .trim('_', '.', ' ')
        .take(64)
    val base = if (cleaned.isNotEmpty()) "JKettilah_$cleaned" else fallback.nameWithoutExtension.ifEmpty { "JKettilah_Official_PDF" }
    return if (base.endsWith(".pdf", ignoreCase = true)) base else "$base.pdf"
}

private fun savePdfToDownloads(
    context: Context,
    sourceFile: File,
    title: String,
): Result<String> = runCatching {
    val desiredName = sanitizePdfFileName(title, sourceFile)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, desiredName)
            put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Could not create Downloads entry")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input -> input.copyTo(out) }
            } ?: throw IllegalStateException("Could not open Downloads stream")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            val actualName = runCatching {
                resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
            actualName ?: desiredName
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    } else {
        @Suppress("DEPRECATION")
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!downloadsDir.exists() && !downloadsDir.mkdirs()) {
            throw IllegalStateException("Downloads folder unavailable")
        }
        val baseName = desiredName.removeSuffix(".pdf")
        var target = File(downloadsDir, desiredName)
        var counter = 1
        while (target.exists() && counter < 100) {
            target = File(downloadsDir, "$baseName ($counter).pdf")
            counter++
        }
        FileInputStream(sourceFile).use { input ->
            FileOutputStream(target).use { out -> input.copyTo(out) }
        }
        MediaScannerConnection.scanFile(
            context,
            arrayOf(target.absolutePath),
            arrayOf("application/pdf"),
            null,
        )
        target.name
    }
}
