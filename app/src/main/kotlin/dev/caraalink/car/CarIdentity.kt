package dev.caraalink.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import dev.caraalink.R
import dev.caraalink.connection.ConnectionSnapshot
import dev.caraalink.settings.AppSettings
import dev.caraalink.settings.CarProfiles
import dev.caraalink.wireless.RememberedCar
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

enum class CarBodyStyle(
    val key: String,
    val drawableRes: Int,
    val labelRes: Int,
) {
    SEDAN("sedan", R.drawable.img_car_sedan_3d, R.string.car_style_sedan),
    SUV("suv", R.drawable.img_car_suv_3d, R.string.car_style_suv),
    HATCHBACK("hatchback", R.drawable.img_car_hatchback_3d, R.string.car_style_hatchback),
    PICKUP("pickup", R.drawable.img_car_pickup_3d, R.string.car_style_pickup),
    SPORT("sport", R.drawable.img_car_sport_3d, R.string.car_style_sport),
    ;

    companion object {
        fun fromKey(key: String?): CarBodyStyle? =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
    }
}

enum class DetectionSource {
    NONE,
    USB_PROTOCOL,
    CAR_PROTOCOL,
    WIRELESS,
}

data class DetectedCarInfo(
    val displayName: String?,
    val brand: String?,
    val model: String?,
    val headUnitName: String?,
    val suggestedStyle: CarBodyStyle,
    val source: DetectionSource,
)

data class ResolvedCarVisual(
    val detected: DetectedCarInfo,
    val style: CarBodyStyle,
    val customImagePath: String?,
    val modeKey: String,
) {
    val isAutoMode: Boolean get() = modeKey == MODE_AUTO
    val hasCustomPhoto: Boolean get() = modeKey == MODE_CUSTOM && !customImagePath.isNullOrBlank()

    companion object {
        const val MODE_AUTO = "auto"
        const val MODE_CUSTOM = "custom"
    }
}

/**
 * Pure Kotlin vehicle detection from CarbitLink/QDLink protocol metadata and Wi-Fi Direct names.
 */
object CarDetector {

    private data class BrandRule(val canonical: String, val tokens: List<String>)

    private val BRAND_RULES = listOf(
        BrandRule("Toyota", listOf("toyota")),
        BrandRule("Honda", listOf("honda")),
        BrandRule("Mazda", listOf("mazda")),
        BrandRule("Hyundai", listOf("hyundai")),
        BrandRule("Kia", listOf("kia")),
        BrandRule("Volkswagen", listOf("volkswagen", "vw")),
        BrandRule("Ford", listOf("ford")),
        BrandRule("Chevrolet", listOf("chevrolet", "chevy")),
        BrandRule("Nissan", listOf("nissan")),
        BrandRule("BMW", listOf("bmw")),
        BrandRule("Mercedes-Benz", listOf("mercedes", "benz")),
        BrandRule("Audi", listOf("audi")),
        BrandRule("BYD", listOf("byd")),
        BrandRule("Chery", listOf("chery")),
        BrandRule("MG", listOf("mg", "morris garages")),
        BrandRule("Geely", listOf("geely")),
        BrandRule("Changan", listOf("changan")),
        BrandRule("Suzuki", listOf("suzuki")),
        BrandRule("Subaru", listOf("subaru")),
        BrandRule("Mitsubishi", listOf("mitsubishi")),
        BrandRule("Renault", listOf("renault")),
        BrandRule("Peugeot", listOf("peugeot")),
        BrandRule("Citroën", listOf("citroen", "citroën")),
        BrandRule("Fiat", listOf("fiat")),
        BrandRule("Jeep", listOf("jeep")),
        BrandRule("Ram", listOf("ram")),
        BrandRule("Dodge", listOf("dodge")),
        BrandRule("Tesla", listOf("tesla")),
        BrandRule("Volvo", listOf("volvo")),
        BrandRule("SEAT", listOf("seat")),
        BrandRule("Cupra", listOf("cupra")),
        BrandRule("Škoda", listOf("skoda", "škoda")),
        BrandRule("Haval", listOf("haval")),
        BrandRule("Great Wall", listOf("great wall", "gwm")),
        BrandRule("JAC", listOf("jac")),
        BrandRule("Omoda", listOf("omoda")),
        BrandRule("Jaecoo", listOf("jaecoo")),
        BrandRule("Jetour", listOf("jetour")),
        BrandRule("Lexus", listOf("lexus")),
        BrandRule("Porsche", listOf("porsche")),
    )

    private val PICKUP_KEYWORDS = listOf(
        "hilux", "ranger", "f-150", "f150", "tacoma", "tundra", "amarok", "frontier",
        "navara", "l200", "triton", "colorado", "silverado", "s10", "d-max", "dmax",
        "np300", "pickup", "pick-up", "truck", "poer", "ridgeline", "maverick",
    )

    private val SUV_KEYWORDS = listOf(
        "rav4", "cr-v", "crv", "hr-v", "hrv", "tucson", "santa fe", "sportage", "sorento",
        "seltos", "tiguan", "touareg", "t-cross", "tcross", "taos", "cx-5", "cx5",
        "cx-30", "cx30", "cx-9", "cx9", "fortuner", "rush", "corolla cross", "kicks",
        "x-trail", "xtrail", "qashqai", "rogue", "escape", "explorer", "bronco",
        "territory", "tracker", "equinox", "captiva", "tiggo", "atto", "song", "yuan",
        "jolion", "h6", "duster", "koleos", "3008", "5008", "forester", "outback",
        "crosstrek", "vitara", "jimny", "compass", "wrangler", "cherokee", "suv",
        "crossover", "4runner", "prado", "land cruiser", "creta", "venue", "kona",
        "t-roc", "troc", "kodiaq", "karoq", "x1", "x3", "x5", "glc", "gle", "q3", "q5",
        "sx11", "coolray", "coolray-lite", "coolray lite", "coolraylite", "cityray",
        "starray", "okavango", "tugella", "monjaro", "gx3", "gx3-pro", "azkarra", "ex5",
    )

    private val HATCHBACK_KEYWORDS = listOf(
        "golf", "polo", "yaris", "fit", "jazz", "swift", "baleno", "ignis", "mazda2",
        "mazda 2", "fiesta", "focus", "rio", "picanto", "morning", "i10", "i20", "i30",
        "onix", "hb20", "sandero", "clio", "208", "c3", "march", "micra", "spark",
        "kwid", "dolphin", "seagull", "hatch", "hatchback", "ibiza", "leon", "fabia",
        "a1", "a3", "118i", "120i", "a180", "a200",
    )

    private val SPORT_KEYWORDS = listOf(
        "mustang", "camaro", "supra", "gt86", "gr86", "brz", "mx-5", "mx5", "miata",
        "911", "cayman", "boxster", "corvette", "challenger", "charger", "gtr", "gt-r",
        "370z", "z4", "coupe", "coupé", "sport", "gti", "type r", "type-r", "cupra",
        "rs3", "rs5", "amg", "m3", "m4",
    )

    private val SEDAN_KEYWORDS = listOf(
        "corolla", "camry", "accord", "civic", "city", "elantra", "accent", "forte",
        "cerato", "k3", "k5", "optima", "jetta", "virtus", "passat", "vento", "sentra",
        "altima", "versa", "mazda3", "mazda 3", "mazda6", "mazda 6", "cruze", "aveo",
        "sail", "seal", "arrizo", "sedan", "sedán", "sonata", "a4", "a6", "320i", "330i",
        "c200", "c300", "emgrand", "preface", "binray",
    )

    private val GENERIC_PREFIXES = listOf(
        "android_", "android ", "carbit", "neusoft", "qdrivelink", "easyconn",
        "easy_conn", "carlink", "headunit", "head unit", "unknown", "generic",
    )

    fun isGenericIdentifier(raw: String?): Boolean {
        val clean = raw?.trim()?.lowercase(Locale.ROOT) ?: return true
        if (clean.isEmpty()) return true
        return GENERIC_PREFIXES.any { prefix ->
            clean == prefix || clean.startsWith(prefix)
        }
    }

    fun detect(
        carBrand: String? = null,
        carModel: String? = null,
        headUnitName: String? = null,
        btName: String? = null,
        wirelessName: String? = null,
        accessoryManufacturer: String? = null,
        accessoryModel: String? = null,
    ): DetectedCarInfo {
        val cleanBrand = carBrand?.trim()?.takeIf { !isGenericIdentifier(it) }
        val cleanModel = carModel?.trim()?.takeIf { !isGenericIdentifier(it) }?.let(::dedupeTokens)
        val cleanWireless = wirelessName?.trim()?.takeIf { !isGenericIdentifier(it) }?.let(::dedupeTokens)
        val cleanBt = btName?.trim()?.takeIf { !isGenericIdentifier(it) }?.let(::dedupeTokens)
        val cleanHu = headUnitName?.trim()?.takeIf { !isGenericIdentifier(it) }?.let(::dedupeTokens)

        val candidates = listOfNotNull(cleanBrand, cleanModel, cleanWireless, cleanBt, cleanHu)
        val combined = candidates.joinToString(" ").lowercase(Locale.ROOT)

        val matchedBrand = cleanBrand?.let { detectBrand(it.lowercase(Locale.ROOT)) ?: dedupeTokens(it) }
            ?: detectBrand(combined)
        val displayName = buildDisplayName(matchedBrand, cleanBrand, cleanModel, cleanWireless, cleanBt, cleanHu)
        val style = inferBodyStyle(combined)

        val source = when {
            cleanBrand != null || cleanModel != null -> DetectionSource.CAR_PROTOCOL
            cleanWireless != null -> DetectionSource.WIRELESS
            cleanBt != null || cleanHu != null -> DetectionSource.CAR_PROTOCOL
            !accessoryManufacturer.isNullOrBlank() || !accessoryModel.isNullOrBlank() -> DetectionSource.USB_PROTOCOL
            else -> DetectionSource.NONE
        }

        return DetectedCarInfo(
            displayName = displayName,
            brand = matchedBrand,
            model = cleanModel,
            headUnitName = headUnitName?.trim()?.takeIf { it.isNotEmpty() },
            suggestedStyle = style,
            source = source,
        )
    }

    fun detect(snapshot: ConnectionSnapshot, rememberedCar: RememberedCar? = null): DetectedCarInfo =
        detect(
            carBrand = snapshot.carName,
            carModel = snapshot.carModel,
            headUnitName = snapshot.headUnitName,
            btName = snapshot.btName,
            wirelessName = snapshot.target?.name ?: rememberedCar?.name,
            accessoryManufacturer = snapshot.accessoryManufacturer,
            accessoryModel = snapshot.accessoryModel,
        )

    private fun detectBrand(text: String): String? {
        if (text.isBlank()) return null
        val words = Regex("[a-z0-9\\-áéíóúñ]+").findAll(text).map { it.value }.toSet()
        for (rule in BRAND_RULES) {
            for (token in rule.tokens) {
                if (token.contains(' ')) {
                    if (text.contains(token)) return rule.canonical
                } else if (token in words) {
                    return rule.canonical
                }
            }
        }
        return null
    }

    private fun buildDisplayName(
        matchedBrand: String?,
        cleanBrand: String?,
        cleanModel: String?,
        cleanWireless: String?,
        cleanBt: String?,
        cleanHu: String?,
    ): String? {
        val normalizedBrand = matchedBrand ?: cleanBrand?.let(::dedupeTokens)
        if (normalizedBrand != null && cleanModel != null) {
            return dedupeTokens("$normalizedBrand $cleanModel")
        }
        if (cleanModel != null) {
            return cleanModel
        }
        val fallback = cleanWireless ?: cleanBt ?: cleanHu
        if (normalizedBrand != null && fallback != null) {
            return if (fallback.contains(normalizedBrand, ignoreCase = true)) {
                dedupeTokens(fallback)
            } else {
                dedupeTokens("$normalizedBrand $fallback")
            }
        }
        return normalizedBrand ?: fallback
    }

    private fun dedupeTokens(raw: String): String {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<String>()
        for (token in raw.trim().split(Regex("\\s+"))) {
            if (token.isEmpty()) continue
            val key = token.lowercase(Locale.ROOT)
            if (seen.add(key)) {
                result.add(token)
            }
        }
        return result.joinToString(" ")
    }

    fun inferBodyStyle(textRaw: String): CarBodyStyle {
        val text = textRaw.lowercase(Locale.ROOT)
        if (text.isBlank()) return CarBodyStyle.SEDAN
        if (PICKUP_KEYWORDS.any { containsKeyword(text, it) }) return CarBodyStyle.PICKUP
        if (SUV_KEYWORDS.any { containsKeyword(text, it) }) return CarBodyStyle.SUV
        if (SPORT_KEYWORDS.any { containsKeyword(text, it) }) return CarBodyStyle.SPORT
        if (HATCHBACK_KEYWORDS.any { containsKeyword(text, it) }) return CarBodyStyle.HATCHBACK
        if (SEDAN_KEYWORDS.any { containsKeyword(text, it) }) return CarBodyStyle.SEDAN
        return CarBodyStyle.SEDAN
    }

    private fun containsKeyword(text: String, keyword: String): Boolean {
        val escaped = Regex.escape(keyword)
        return Regex("(^|[^a-z0-9])$escaped([^a-z0-9]|$)").containsMatchIn(text)
    }
}

object CarImageStore {

    private const val DIR_NAME = "car_images"
    private const val MAX_DIM_PX = 960

    fun resolve(
        context: Context,
        activeProfileName: String,
        snapshot: ConnectionSnapshot,
        rememberedCar: RememberedCar? = AppSettings.wirelessCar(context),
    ): ResolvedCarVisual {
        val detected = CarDetector.detect(snapshot, rememberedCar)
        val profileMeta = activeProfileName.takeIf { it.isNotBlank() }?.let {
            CarProfiles.describeProfile(context, it)
        }
        val modeKey = profileMeta?.imageMode ?: AppSettings.defaultCarImageMode(context)
        val rawPath = profileMeta?.imagePath ?: AppSettings.defaultCarImagePath(context)
        val validCustomPath = rawPath.takeIf { it.isNotBlank() && File(it).exists() }

        val effectiveMode = if (modeKey == ResolvedCarVisual.MODE_CUSTOM && validCustomPath == null) {
            ResolvedCarVisual.MODE_AUTO
        } else {
            modeKey
        }

        val resolvedStyle = when (effectiveMode) {
            ResolvedCarVisual.MODE_AUTO, ResolvedCarVisual.MODE_CUSTOM -> detected.suggestedStyle
            else -> CarBodyStyle.fromKey(effectiveMode) ?: detected.suggestedStyle
        }

        return ResolvedCarVisual(
            detected = detected,
            style = resolvedStyle,
            customImagePath = validCustomPath,
            modeKey = effectiveMode,
        )
    }

    fun saveSelection(
        context: Context,
        activeProfileName: String,
        modeKey: String,
        customImagePath: String? = null,
    ) {
        if (activeProfileName.isNotBlank()) {
            CarProfiles.setProfileImage(context, activeProfileName, modeKey, customImagePath)
        } else {
            AppSettings.setDefaultCarImageMode(context, modeKey)
            AppSettings.setDefaultCarImagePath(context, customImagePath ?: "")
        }
    }

    /** Copies the user-picked gallery photo/3D render into app-private PNG storage so permissions and alpha transparency are preserved. */
    fun importPhotoFromUri(context: Context, uri: Uri, keyHint: String): String? = runCatching {
        val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val maxSide = maxOf(info.size.width, info.size.height)
                if (maxSide > MAX_DIM_PX) {
                    val scale = MAX_DIM_PX.toFloat() / maxSide.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                }
            }
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        } ?: return null

        val dir = File(context.filesDir, DIR_NAME).apply { mkdirs() }
        val safeName = keyHint.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9_-]"), "_")
            .ifBlank { "default" }
        val outFile = File(dir, "car_${safeName}_${System.currentTimeMillis()}.png")
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        outFile.absolutePath
    }.getOrNull()
}
