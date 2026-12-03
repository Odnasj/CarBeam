package dev.caraalink.car

import dev.caraalink.ui.car3d.CarPaintColor
import org.junit.Assert.assertEquals
import org.junit.Test

class Geely360RepositoryTest {

    @Test
    fun buildFrameUrlMatchesGeelyOfficialCdnFormat() {
        val heroUrl = Geely360Repository.buildFrameUrl(
            modelSlug = "emgrand",
            colorSlug = "azul-oscuro",
            frameIndex = 21,
            zeroBased = false,
            zeroPadTwo = true,
        )
        assertEquals(
            "https://geely.sfo2.digitaloceanspaces.com/storage/360/exterior/emgrand/azul-oscuro/geely-emgrand-exterior-360-azul-oscuro-22.webp",
            heroUrl,
        )

        assertEquals(
            "https://geely.sfo2.digitaloceanspaces.com/storage/360/exterior/emgrand/plata/geely-emgrand-exterior-360-plata-01.webp",
            Geely360Repository.buildFrameUrl("emgrand", "plata", 0, zeroBased = false, zeroPadTwo = true),
        )
        assertEquals(
            "https://geely.sfo2.digitaloceanspaces.com/storage/360/exterior/coolray/rojo/geely-coolray-exterior-360-rojo-1.webp",
            Geely360Repository.buildFrameUrl("coolray", "rojo", 0, zeroBased = false, zeroPadTwo = false),
        )
        assertEquals(
            "https://geely.sfo2.digitaloceanspaces.com/storage/360/exterior/starray/blanco/geely-starray-exterior-360-blanco-00.webp",
            Geely360Repository.buildFrameUrl("starray", "blanco", 0, zeroBased = true, zeroPadTwo = true),
        )
        assertEquals(
            "https://geely.sfo2.digitaloceanspaces.com/storage/360/exterior/ex5/negro/geely-ex5-exterior-360-negro-0.webp",
            Geely360Repository.buildFrameUrl("ex5", "negro", 0, zeroBased = true, zeroPadTwo = false),
        )
    }

    @Test
    fun allEightPaintColorsMapToOfficialGeelySlugs() {
        assertEquals(
            listOf(
                "plata",
                "gris-claro",
                "azul-oscuro",
                "blanco",
                "gris-oscuro",
                "negro",
                "rojo",
                "gris-azulado",
            ),
            CarPaintColor.entries.map { it.cdnSlug },
        )
    }

    @Test
    fun modelResolverMatchesDetectedGeelyVariantsAndExplicitOverrides() {
        fun info(name: String? = null, model: String? = null, headUnit: String? = null) = DetectedCarInfo(
            displayName = name,
            brand = "Geely",
            model = model,
            headUnitName = headUnit,
            suggestedStyle = CarBodyStyle.SUV,
            source = DetectionSource.USB_PROTOCOL,
        )

        assertEquals(GeelyOfficialModel.COOLRAY, GeelyOfficialModel.resolve(info(headUnit = "GEELY SX11"), "auto"))
        assertEquals(GeelyOfficialModel.COOLRAY_LITE, GeelyOfficialModel.resolve(info(name = "Geely Coolray Lite"), "auto"))
        assertEquals(GeelyOfficialModel.CITYRAY, GeelyOfficialModel.resolve(info(name = "Geely Cityray"), "auto"))
        assertEquals(GeelyOfficialModel.MONJARO, GeelyOfficialModel.resolve(info(name = "Geely Monjaro"), "auto"))
        assertEquals(GeelyOfficialModel.STARRAY, GeelyOfficialModel.resolve(info(name = "Geely Starray"), "auto"))
        assertEquals(GeelyOfficialModel.EMGRAND, GeelyOfficialModel.resolve(info(name = "Geely Emgrand"), "auto"))
        assertEquals(GeelyOfficialModel.GX3_PRO, GeelyOfficialModel.resolve(info(model = "GX3 Pro"), "auto"))
        assertEquals(GeelyOfficialModel.EX5, GeelyOfficialModel.resolve(info(name = "Geely EX5"), "auto"))
        assertEquals(GeelyOfficialModel.OKAVANGO, GeelyOfficialModel.resolve(info(name = "Okavango"), "auto"))
        assertEquals(GeelyOfficialModel.EMGRAND, GeelyOfficialModel.resolve(info(name = "Unknown Vehicle"), "auto"))

        // Explicit manual override wins over detected head unit
        assertEquals(GeelyOfficialModel.STARRAY, GeelyOfficialModel.resolve(info(headUnit = "GEELY SX11"), "starray"))
        assertEquals(GeelyOfficialModel.COOLRAY_LITE, GeelyOfficialModel.resolve(info(headUnit = "GEELY SX11"), "coolray-lite"))
        assertEquals(GeelyOfficialModel.GX3_PRO, GeelyOfficialModel.resolve(info(), "gx3"))
    }

    @Test
    fun progressiveOrderCoversEveryFrameWithHeroFirst() {
        val order = Geely360Repository.buildProgressiveOrder(totalFrames = 36, heroIndex = 21)
        assertEquals(36, order.size)
        assertEquals(21, order.first())
        assertEquals(12, order[1])
        assertEquals((0 until 36).toSet(), order.toSet())
    }
}
