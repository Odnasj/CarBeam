package dev.caraalink.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import dev.caraalink.ui.car3d.CarPaintColor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class GeelyOfficialModel(
    val slug: String,
    val displayName: String,
    val preferredBodyStyle: CarBodyStyle,
    val alternateSlugs: List<String> = emptyList(),
) {
    EMGRAND("emgrand", "Geely Emgrand", CarBodyStyle.SEDAN),
    COOLRAY("coolray", "Geely Coolray", CarBodyStyle.SUV),
    COOLRAY_LITE("coolray-lite", "Geely Coolray Lite", CarBodyStyle.SUV, alternateSlugs = listOf("coolraylite", "coolray")),
    GX3_PRO("gx3-pro", "Geely GX3 Pro", CarBodyStyle.SUV, alternateSlugs = listOf("gx3", "gx3pro")),
    CITYRAY("cityray", "Geely Cityray", CarBodyStyle.SUV, alternateSlugs = listOf("nueva-cityray", "coolray")),
    STARRAY("starray", "Geely Starray", CarBodyStyle.SUV),
    OKAVANGO("okavango", "Geely Okavango", CarBodyStyle.SUV),
    MONJARO("monjaro", "Geely Monjaro", CarBodyStyle.SUV, alternateSlugs = listOf("tugella", "starray")),
    EX5("ex5", "Geely EX5", CarBodyStyle.SUV),
    ;

    companion object {
        fun fromSlug(slug: String?): GeelyOfficialModel? {
            if (slug.isNullOrBlank()) return null
            return entries.firstOrNull { model ->
                model.slug.equals(slug, ignoreCase = true) ||
                    model.alternateSlugs.any { it.equals(slug, ignoreCase = true) }
            }
        }

        fun resolve(detected: DetectedCarInfo, selectedKey: String?): GeelyOfficialModel {
            if (!selectedKey.isNullOrBlank() && !selectedKey.equals("auto", ignoreCase = true)) {
                fromSlug(selectedKey)?.let { return it }
            }
            val text = listOfNotNull(detected.displayName, detected.model, detected.headUnitName)
                .joinToString(" ")
                .lowercase(Locale.ROOT)
            return when {
                "coolray lite" in text || "coolray-lite" in text || "coolraylite" in text -> COOLRAY_LITE
                "coolray" in text || "sx11" in text -> COOLRAY
                "cityray" in text -> CITYRAY
                "starray" in text -> STARRAY
                "gx3" in text -> GX3_PRO
                "okavango" in text -> OKAVANGO
                "monjaro" in text || "tugella" in text -> MONJARO
                "ex5" in text -> EX5
                "emgrand" in text -> EMGRAND
                else -> EMGRAND
            }
        }
    }
}

enum class Geely360Status {
    IDLE,
    LOADING,
    READY,
    UNAVAILABLE,
}

data class Geely360Spec(
    val effectiveSlug: String,
    val colorSlug: String,
    val totalFrames: Int,
    val zeroBased: Boolean,
    val zeroPadTwo: Boolean,
    val sourceBasePaintKey: String? = null,
    val recolorVersion: Int = 0,
) {
    val isGenerated: Boolean get() = !sourceBasePaintKey.isNullOrBlank()
}

data class Geely360GalleryState(
    val key: String = "",
    val model: GeelyOfficialModel = GeelyOfficialModel.EMGRAND,
    val paint: CarPaintColor = CarPaintColor.DARK_BLUE,
    val status: Geely360Status = Geely360Status.IDLE,
    val totalFrames: Int = 36,
    val loadedFramesCount: Int = 0,
    val defaultHeroFrameIndex: Int = 21,
    val frameVersion: Int = 0,
    val isGeneratedColor: Boolean = false,
    val sourceBasePaint: CarPaintColor? = null,
)

/**
 * Fetches, probes, disk-caches, and serves the official 360° exterior WebP sequences
 * from Geely's official CDN (`geely.sfo2.digitaloceanspaces.com/storage/360/exterior/...`)
 * with progressive frame loading.
 *
 * When a requested paint color is not hosted on Geely's CDN for a specific model,
 * automatically discovers an available official gallery of the same model and generates
 * studio-recolored WebP 360° frames so every color stays available.
 */
object Geely360Repository {

    private const val CDN_BASE = "https://geely.sfo2.digitaloceanspaces.com/storage/360/exterior"
    private const val PREFS_SPECS = "geely_360_specs"
    private const val MAX_BITMAP_DIM_PX = 840
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 7_000
    private const val PROBE_CONNECT_TIMEOUT_MS = 2_800
    private const val PROBE_READ_TIMEOUT_MS = 3_500

    private enum class ProbeOutcome { FOUND, NOT_FOUND, NETWORK_ERROR }

    private data class SequenceProbeResult(
        val spec: Geely360Spec? = null,
        val networkError: Boolean = false,
    )

    private val BASE_FALLBACK_ORDER = listOf(
        CarPaintColor.LIGHT_GRAY,
        CarPaintColor.SILVER,
        CarPaintColor.WHITE,
        CarPaintColor.BLUE_GRAY,
        CarPaintColor.DARK_GRAY,
        CarPaintColor.DARK_BLUE,
        CarPaintColor.RED,
        CarPaintColor.BLACK,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(Geely360GalleryState())
    val state: StateFlow<Geely360GalleryState> = _state.asStateFlow()

    private val maxCacheKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 6L)
        .toInt()
        .coerceIn(16 * 1024, 52 * 1024)

    private val bitmapCache: LruCache<String, Bitmap> by lazy {
        object : LruCache<String, Bitmap>(maxCacheKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    private val loadedIndicesByKey = ConcurrentHashMap<String, MutableSet<Int>>()
    private val cacheRootRef = ConcurrentHashMap<String, File>()

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var activeKey: String? = null

    fun galleryKey(model: GeelyOfficialModel, paint: CarPaintColor): String =
        "${model.slug}:${paint.cdnSlug}"

    fun buildFrameUrl(
        modelSlug: String,
        colorSlug: String,
        frameIndex: Int,
        zeroBased: Boolean,
        zeroPadTwo: Boolean,
    ): String {
        val num = if (zeroBased) frameIndex else frameIndex + 1
        val token = if (zeroPadTwo) String.format(Locale.US, "%02d", num) else num.toString()
        return "$CDN_BASE/$modelSlug/$colorSlug/geely-$modelSlug-exterior-360-$colorSlug-$token.webp"
    }

    fun requestGallery(context: Context, model: GeelyOfficialModel, paint: CarPaintColor) {
        val appCtx = context.applicationContext
        val key = galleryKey(model, paint)
        val current = _state.value
        if (current.key == key && (current.status == Geely360Status.READY || activeJob?.isActive == true)) {
            return
        }

        activeJob?.cancel()
        activeKey = key
        val dir = File(appCtx.cacheDir, "geely_360/${model.slug}/${paint.cdnSlug}").apply { mkdirs() }
        cacheRootRef[key] = dir

        val rawCachedSpec = readSavedSpec(appCtx, key)
        val cachedSpec = if (
            rawCachedSpec != null &&
            rawCachedSpec.isGenerated &&
            rawCachedSpec.recolorVersion != GeelyPaintRecolorizer.ENGINE_VERSION
        ) {
            dir.listFiles()?.forEach { runCatching { it.delete() } }
            clearMemoryCacheForKey(key)
            null
        } else {
            rawCachedSpec
        }

        val initialTotal = cachedSpec?.totalFrames ?: 36
        val initialHero = if (initialTotal >= 22) 21 else 0
        val cachedSourceBase = cachedSpec?.sourceBasePaintKey?.let { CarPaintColor.fromKey(it) }

        _state.value = Geely360GalleryState(
            key = key,
            model = model,
            paint = paint,
            status = Geely360Status.LOADING,
            totalFrames = initialTotal,
            loadedFramesCount = 0,
            defaultHeroFrameIndex = initialHero,
            frameVersion = current.frameVersion + 1,
            isGeneratedColor = cachedSpec?.isGenerated == true,
            sourceBasePaint = cachedSourceBase,
        )

        activeJob = scope.launch {
            val loadedSet = loadedIndicesByKey.getOrPut(key) { ConcurrentHashMap.newKeySet() }
            loadedSet.clear()

            // 1. Hydrate from local disk cache first for instant zero-network display
            if (cachedSpec != null) {
                val diskHits = hydrateFromDisk(key, dir, cachedSpec.totalFrames, loadedSet)
                if (diskHits >= cachedSpec.totalFrames && cachedSpec.totalFrames > 0) {
                    if (activeKey == key) {
                        _state.value = _state.value.copy(
                            status = Geely360Status.READY,
                            totalFrames = cachedSpec.totalFrames,
                            loadedFramesCount = diskHits,
                            defaultHeroFrameIndex = if (cachedSpec.totalFrames >= 22) 21 else 0,
                            frameVersion = _state.value.frameVersion + 1,
                            isGeneratedColor = cachedSpec.isGenerated,
                            sourceBasePaint = cachedSourceBase,
                        )
                    }
                    return@launch
                } else if (diskHits > 0 && activeKey == key) {
                    _state.value = _state.value.copy(
                        loadedFramesCount = diskHits,
                        frameVersion = _state.value.frameVersion + 1,
                    )
                }
            }

            // 2. Discover or verify exact Geely CDN sequence spec, or fall back to generating from
            //    an available official color of this model when this color does not exist on the CDN.
            val directProbe = if (cachedSpec == null) probeSequenceSpec(model, paint.cdnSlug) else SequenceProbeResult(cachedSpec)
            val spec = cachedSpec ?: (
                directProbe.spec
                    ?: if (!directProbe.networkError) findOrProbeFallbackBaseSpec(appCtx, model, paint) else null
                )?.also {
                    saveSpec(appCtx, key, it)
                }

            if (spec == null || activeKey != key) {
                if (activeKey == key && loadedSet.isEmpty()) {
                    _state.value = _state.value.copy(
                        status = Geely360Status.UNAVAILABLE,
                        frameVersion = _state.value.frameVersion + 1,
                    )
                }
                return@launch
            }

            val isGenerated = spec.isGenerated
            val basePaint = spec.sourceBasePaintKey?.let { CarPaintColor.fromKey(it) }
            val baseKey = basePaint?.let { galleryKey(model, it) }
            val baseDir = basePaint?.let { bp ->
                File(appCtx.cacheDir, "geely_360/${model.slug}/${bp.cdnSlug}").apply { mkdirs() }
            }
            if (baseKey != null && baseDir != null) {
                cacheRootRef[baseKey] = baseDir
            }

            val total = spec.totalFrames
            val heroIndex = if (total >= 22) 21 else 0
            if (activeKey == key) {
                _state.value = _state.value.copy(
                    totalFrames = total,
                    defaultHeroFrameIndex = heroIndex,
                    frameVersion = _state.value.frameVersion + 1,
                    isGeneratedColor = isGenerated,
                    sourceBasePaint = basePaint,
                )
            }

            // Re-hydrate if we didn't have cachedSpec earlier
            if (cachedSpec == null) {
                val hits = hydrateFromDisk(key, dir, total, loadedSet)
                if (hits > 0 && activeKey == key) {
                    _state.value = _state.value.copy(
                        loadedFramesCount = hits,
                        frameVersion = _state.value.frameVersion + 1,
                    )
                }
            }

            // 3. Download/generate hero angle first so car appears immediately, then progressive ring
            val orderedIndices = buildProgressiveOrder(total, heroIndex).filter { it !in loadedSet }
            if (orderedIndices.isEmpty()) {
                if (activeKey == key) {
                    _state.value = _state.value.copy(
                        status = Geely360Status.READY,
                        loadedFramesCount = loadedSet.size,
                        frameVersion = _state.value.frameVersion + 1,
                        isGeneratedColor = isGenerated,
                        sourceBasePaint = basePaint,
                    )
                }
                return@launch
            }

            val ensureFrame: (Int) -> Boolean = { idx ->
                if (isGenerated && basePaint != null && baseKey != null && baseDir != null) {
                    ensureGeneratedFrame(
                        targetKey = key,
                        targetDir = dir,
                        baseKey = baseKey,
                        baseDir = baseDir,
                        basePaint = basePaint,
                        targetPaint = paint,
                        spec = spec,
                        index = idx,
                        loadedSet = loadedSet,
                    )
                } else {
                    fetchAndStoreFrame(key, dir, spec, idx, loadedSet)
                }
            }

            // Priority fetch/generation for hero frame
            val firstIdx = orderedIndices.first()
            ensureFrame(firstIdx)
            if (activeKey != key) return@launch
            if (loadedSet.isEmpty()) {
                _state.value = _state.value.copy(
                    status = Geely360Status.UNAVAILABLE,
                    frameVersion = _state.value.frameVersion + 1,
                )
                return@launch
            }
            _state.value = _state.value.copy(
                loadedFramesCount = loadedSet.size,
                frameVersion = _state.value.frameVersion + 1,
            )

            // Fetch/generate remaining frames in parallel (bounded concurrency 4)
            val semaphore = Semaphore(4)
            val completedSinceEmit = AtomicInteger(0)
            coroutineScope {
                orderedIndices.drop(1).map { idx ->
                    async {
                        if (activeKey != key) return@async
                        semaphore.withPermit {
                            if (activeKey != key) return@withPermit
                            if (ensureFrame(idx)) {
                                val count = completedSinceEmit.incrementAndGet()
                                if ((count <= 2 || count % 3 == 0) && activeKey == key) {
                                    _state.value = _state.value.copy(
                                        loadedFramesCount = loadedSet.size,
                                        frameVersion = _state.value.frameVersion + 1,
                                    )
                                }
                            }
                        }
                    }
                }.awaitAll()
            }

            if (activeKey == key) {
                val finalStatus = if (loadedSet.isNotEmpty()) Geely360Status.READY else Geely360Status.UNAVAILABLE
                _state.value = _state.value.copy(
                    status = finalStatus,
                    loadedFramesCount = loadedSet.size,
                    frameVersion = _state.value.frameVersion + 1,
                    isGeneratedColor = isGenerated,
                    sourceBasePaint = basePaint,
                )
            }
        }
    }

    /**
     * Returns the exact frame Bitmap if loaded, or the circularly nearest loaded frame
     * so touch spinning works fluidly while remaining angles finish downloading.
     */
    fun getNearestFrameBitmap(key: String, targetIndex: Int, totalFrames: Int): Bitmap? {
        if (totalFrames <= 0) return null
        val normalized = ((targetIndex % totalFrames) + totalFrames) % totalFrames
        loadBitmap(key, normalized)?.let { return it }

        val loaded = loadedIndicesByKey[key] ?: return null
        if (loaded.isEmpty()) return null

        var bestIdx = -1
        var bestDist = Int.MAX_VALUE
        for (idx in loaded) {
            val direct = kotlin.math.abs(idx - normalized)
            val dist = minOf(direct, totalFrames - direct)
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = idx
            }
        }
        return if (bestIdx >= 0) loadBitmap(key, bestIdx) else null
    }

    private fun loadBitmap(key: String, index: Int): Bitmap? {
        val memKey = "$key#$index"
        bitmapCache.get(memKey)?.let { if (!it.isRecycled) return it }
        val dir = cacheRootRef[key] ?: return null
        val file = File(dir, "$index.webp")
        if (!file.exists()) return null
        val decoded = decodeSampledBitmap(file) ?: return null
        bitmapCache.put(memKey, decoded)
        return decoded
    }

    private fun hydrateFromDisk(
        key: String,
        dir: File,
        totalFrames: Int,
        loadedSet: MutableSet<Int>,
    ): Int {
        var count = 0
        for (i in 0 until totalFrames) {
            val f = File(dir, "$i.webp")
            if (f.exists() && f.length() > 256L) {
                loadedSet.add(i)
                count++
            }
        }
        if (count > 0) {
            val hero = if (totalFrames >= 22) 21 else 0
            val chase = ((hero - (totalFrames / 4)) % totalFrames + totalFrames) % totalFrames
            loadBitmap(key, hero)
            loadBitmap(key, chase)
        }
        return count
    }

    private fun ensureGeneratedFrame(
        targetKey: String,
        targetDir: File,
        baseKey: String,
        baseDir: File,
        basePaint: CarPaintColor,
        targetPaint: CarPaintColor,
        spec: Geely360Spec,
        index: Int,
        loadedSet: MutableSet<Int>,
    ): Boolean {
        val baseLoaded = loadedIndicesByKey.getOrPut(baseKey) { ConcurrentHashMap.newKeySet() }
        var baseBitmap = loadBitmap(baseKey, index)
        if (baseBitmap == null) {
            if (fetchAndStoreFrame(baseKey, baseDir, spec, index, baseLoaded)) {
                baseBitmap = loadBitmap(baseKey, index)
            }
        }
        val source = baseBitmap ?: return false
        val recolored = GeelyPaintRecolorizer.recolorBitmap(
            source = source,
            basePaint = basePaint,
            targetPaint = targetPaint,
        )
        val outFile = File(targetDir, "$index.webp")
        val tmp = File(targetDir, "$index.webp.tmp")
        val written = runCatching {
            FileOutputStream(tmp).use { out ->
                @Suppress("DEPRECATION")
                val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    Bitmap.CompressFormat.WEBP
                }
                recolored.compress(fmt, 92, out)
            }
        }.getOrDefault(false)
        if (written && tmp.length() > 256L) {
            tmp.renameTo(outFile)
        } else {
            runCatching { tmp.delete() }
        }
        bitmapCache.put("$targetKey#$index", recolored)
        loadedSet.add(index)
        return true
    }

    private fun clearMemoryCacheForKey(key: String) {
        val prefix = "$key#"
        for (k in bitmapCache.snapshot().keys) {
            if (k.startsWith(prefix)) bitmapCache.remove(k)
        }
    }

    internal fun fallbackCandidatesFor(target: CarPaintColor): List<CarPaintColor> =
        BASE_FALLBACK_ORDER.filter { it != target }

    private fun findOrProbeFallbackBaseSpec(
        appCtx: Context,
        model: GeelyOfficialModel,
        targetPaint: CarPaintColor,
    ): Geely360Spec? {
        val candidates = fallbackCandidatesFor(targetPaint)

        // 1. Prefer any already-cached official gallery for this model (works even offline!)
        for (candidate in candidates) {
            val candKey = galleryKey(model, candidate)
            val saved = readSavedSpec(appCtx, candKey)
            if (saved != null && !saved.isGenerated) {
                val candDir = File(appCtx.cacheDir, "geely_360/${model.slug}/${candidate.cdnSlug}")
                val hasFrames = candDir.exists() && (candDir.listFiles()?.any { it.name.endsWith(".webp") } == true)
                if (hasFrames) {
                    return saved.copy(
                        sourceBasePaintKey = candidate.key,
                        recolorVersion = GeelyPaintRecolorizer.ENGINE_VERSION,
                    )
                }
            }
        }

        // 2. Otherwise probe the official CDN for an available color of the same model
        for (candidate in candidates) {
            val probe = probeSequenceSpec(model, candidate.cdnSlug)
            if (probe.networkError) {
                return null
            }
            val baseSpec = probe.spec
            if (baseSpec != null) {
                saveSpec(appCtx, galleryKey(model, candidate), baseSpec)
                return baseSpec.copy(
                    sourceBasePaintKey = candidate.key,
                    recolorVersion = GeelyPaintRecolorizer.ENGINE_VERSION,
                )
            }
        }

        return null
    }

    private fun fetchAndStoreFrame(
        key: String,
        dir: File,
        spec: Geely360Spec,
        index: Int,
        loadedSet: MutableSet<Int>,
    ): Boolean {
        val url = buildFrameUrl(spec.effectiveSlug, spec.colorSlug, index, spec.zeroBased, spec.zeroPadTwo)
        val outFile = File(dir, "$index.webp")
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", "CarBeam/1.3 Android")
            }
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val bytes = conn.inputStream.use { it.readBytes() }
                if (bytes.size > 256) {
                    val tmp = File(dir, "$index.webp.tmp")
                    FileOutputStream(tmp).use { it.write(bytes) }
                    tmp.renameTo(outFile)
                    val decoded = decodeSampledBitmap(outFile)
                    if (decoded != null) {
                        bitmapCache.put("$key#$index", decoded)
                        loadedSet.add(index)
                        true
                    } else {
                        outFile.delete()
                        false
                    }
                } else {
                    false
                }
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun probeSequenceSpec(model: GeelyOfficialModel, colorSlug: String): SequenceProbeResult {
        val slugCandidates = listOf(model.slug) + model.alternateSlugs
        val formatCandidates = listOf(
            false to true,   // 01, 02 .. 36
            false to false,  // 1, 2 .. 36
            true to true,    // 00, 01 .. 35
            true to false,   // 0, 1 .. 35
        )
        // Check format candidates with the primary format first across slugs so common galleries resolve in 1 request
        for ((zeroBased, zeroPadTwo) in formatCandidates) {
            for (slug in slugCandidates) {
                val probeUrl = buildFrameUrl(slug, colorSlug, 0, zeroBased, zeroPadTwo)
                when (probeUrl(probeUrl)) {
                    ProbeOutcome.FOUND -> {
                        val count = discoverFrameCount(slug, colorSlug, zeroBased, zeroPadTwo)
                        if (count >= 8) {
                            return SequenceProbeResult(
                                spec = Geely360Spec(
                                    effectiveSlug = slug,
                                    colorSlug = colorSlug,
                                    totalFrames = count,
                                    zeroBased = zeroBased,
                                    zeroPadTwo = zeroPadTwo,
                                ),
                            )
                        }
                    }
                    ProbeOutcome.NETWORK_ERROR -> return SequenceProbeResult(networkError = true)
                    ProbeOutcome.NOT_FOUND -> Unit
                }
            }
        }
        return SequenceProbeResult()
    }

    private fun discoverFrameCount(
        slug: String,
        colorSlug: String,
        zeroBased: Boolean,
        zeroPadTwo: Boolean,
    ): Int {
        // Common 360° gallery sizes: 36, 24, 30, 72
        if (probeUrl(buildFrameUrl(slug, colorSlug, 35, zeroBased, zeroPadTwo)) == ProbeOutcome.FOUND) {
            if (probeUrl(buildFrameUrl(slug, colorSlug, 36, zeroBased, zeroPadTwo)) != ProbeOutcome.FOUND) {
                return 36
            }
            if (probeUrl(buildFrameUrl(slug, colorSlug, 71, zeroBased, zeroPadTwo)) == ProbeOutcome.FOUND &&
                probeUrl(buildFrameUrl(slug, colorSlug, 72, zeroBased, zeroPadTwo)) != ProbeOutcome.FOUND
            ) {
                return 72
            }
            return binarySearchMaxFrame(slug, colorSlug, zeroBased, zeroPadTwo, low = 36, high = 72)
        }
        return binarySearchMaxFrame(slug, colorSlug, zeroBased, zeroPadTwo, low = 0, high = 35)
    }

    private fun binarySearchMaxFrame(
        slug: String,
        colorSlug: String,
        zeroBased: Boolean,
        zeroPadTwo: Boolean,
        low: Int,
        high: Int,
    ): Int {
        var lo = low
        var hi = high
        var best = low
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (probeUrl(buildFrameUrl(slug, colorSlug, mid, zeroBased, zeroPadTwo)) == ProbeOutcome.FOUND) {
                best = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return best + 1
    }

    private fun probeUrl(url: String): ProbeOutcome {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = PROBE_CONNECT_TIMEOUT_MS
                readTimeout = PROBE_READ_TIMEOUT_MS
                requestMethod = "HEAD"
                setRequestProperty("User-Agent", "CarBeam/1.3 Android")
            }
            val code = conn.responseCode
            when {
                code == HttpURLConnection.HTTP_OK -> ProbeOutcome.FOUND
                code in 400..499 -> ProbeOutcome.NOT_FOUND
                else -> ProbeOutcome.NETWORK_ERROR
            }
        } catch (_: Throwable) {
            ProbeOutcome.NETWORK_ERROR
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    internal fun buildProgressiveOrder(totalFrames: Int, heroIndex: Int): List<Int> {
        if (totalFrames <= 0) return emptyList()
        val seen = LinkedHashSet<Int>(totalFrames)
        val clampedHero = heroIndex.coerceIn(0, totalFrames - 1)
        seen.add(clampedHero)
        // Prioritize the rear-chase angle (~120° / -90° from hero) right after studio hero so Inicio renders immediately
        val chaseIndex = ((clampedHero - (totalFrames / 4)) % totalFrames + totalFrames) % totalFrames
        seen.add(chaseIndex)
        for (step in listOf(6, 3, 2, 1)) {
            var i = 0
            while (i < totalFrames) {
                seen.add(i)
                i += step
            }
        }
        return seen.toList()
    }

    private fun decodeSampledBitmap(file: File): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        while (maxOf(w, h) > MAX_BITMAP_DIM_PX * 2) {
            sample *= 2
            w /= 2
            h /= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()

    private fun readSavedSpec(context: Context, key: String): Geely360Spec? {
        val raw = context.getSharedPreferences(PREFS_SPECS, Context.MODE_PRIVATE).getString(key, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            val sourceKey = json.optString("sourceBasePaintKey", "").takeIf { it.isNotBlank() }
            Geely360Spec(
                effectiveSlug = json.getString("slug"),
                colorSlug = json.getString("color"),
                totalFrames = json.getInt("total"),
                zeroBased = json.getBoolean("zeroBased"),
                zeroPadTwo = json.getBoolean("zeroPadTwo"),
                sourceBasePaintKey = sourceKey,
                recolorVersion = json.optInt("recolorVersion", 0),
            )
        }.getOrNull()
    }

    private fun saveSpec(context: Context, key: String, spec: Geely360Spec) {
        val json = JSONObject()
            .put("slug", spec.effectiveSlug)
            .put("color", spec.colorSlug)
            .put("total", spec.totalFrames)
            .put("zeroBased", spec.zeroBased)
            .put("zeroPadTwo", spec.zeroPadTwo)
            .put("recolorVersion", spec.recolorVersion)
        if (!spec.sourceBasePaintKey.isNullOrBlank()) {
            json.put("sourceBasePaintKey", spec.sourceBasePaintKey)
        }
        context.getSharedPreferences(PREFS_SPECS, Context.MODE_PRIVATE)
            .edit()
            .putString(key, json.toString())
            .apply()
    }
}
