package fr.kobrax.remote

/**
 * Modèles Anycubic disponibles dans l'assistant d'ajout.
 *
 * Chaque modèle embarque une illustration locale détourée sur fond transparent
 * (ressources `res/drawable-nodpi/printer_*.webp`) afin de fonctionner hors ligne,
 * sans dépendre d'un CDN externe ni de bannières commerciales.
 * La liste peut être étendue sans modifier le système de tuiles.
 */
data class AnycubicPrinterModel(
    val id: String,
    val name: String,
    /** "fdm" or "resin" */
    val technology: String,
    val imageUrl: String,
    val drawableRes: Int
)

object AnycubicPrinterCatalog {
    private const val CDN = "https://fr.anycubic3d.com/cdn/shop/files/"

    val models: List<AnycubicPrinterModel> = listOf(
        // FDM — Kobra X / S1 / 4 / 3
        AnycubicPrinterModel("kobra_x", "Anycubic Kobra X", "fdm",
            "https://eu.anycubic3d.com/cdn/shop/files/KX_ef8170a3-5ee4-456d-b475-b8e9bc15363a.jpg?v=1788763162&width=900",
            R.drawable.printer_kobra_x),
        AnycubicPrinterModel("kobra_x_combo", "Anycubic Kobra X Combo", "fdm",
            CDN + "KobraXCombo.jpg?v=1796350267&width=640",
            R.drawable.printer_kobra_x_combo),
        AnycubicPrinterModel("kobra_s1", "Anycubic Kobra S1", "fdm",
            CDN + "kobra-s1_c5de4400-2730-45b6-8070-1f3ef4365839.jpg?v=1788427476&width=640",
            R.drawable.printer_kobra_s1),

        AnycubicPrinterModel("kobra_s1_combo", "Anycubic Kobra S1 Combo", "fdm",
            "https://store.anycubic.com/cdn/shop/files/S1CV2_ACE_2_Pro_3f3a6f16-b408-4518-af80-55d7a8997eba.jpg?v=1779332982&width=1500",
            R.drawable.printer_kobra_s1_combo),
        AnycubicPrinterModel("kobra_s1_ace_2_pro_combo", "Anycubic Kobra S1 ACE 2 Pro Combo", "fdm",
            "https://de.anycubic.com/cdn/shop/files/S1_ACE2Pro_8693245d-2241-4176-86a5-5cf4d8ed324f.jpg?v=1777446934&width=1500",
            R.drawable.printer_kobra_s1_ace_2_pro_combo),
        AnycubicPrinterModel("kobra_s1_max", "Anycubic Kobra S1 Max", "fdm",
            CDN + "S1Max.jpg?v=1796350249&width=640",
            R.drawable.printer_kobra_s1_max),
        AnycubicPrinterModel("kobra_s1_max_combo", "Anycubic Kobra S1 Max Combo", "fdm",
            "https://de.anycubic.com/cdn/shop/files/S1MC_ee51867a-ad44-48d4-8afb-897beeade38b.jpg?v=1773224671&width=1946",
            R.drawable.printer_kobra_s1_max_combo),
        AnycubicPrinterModel("kobra_3_max_v2", "Anycubic Kobra 3 Max V2", "fdm",
            CDN + "K3MaxV2.jpg?v=1796350370&width=640",
            R.drawable.printer_kobra_3_max_v2),
        AnycubicPrinterModel("kobra_3_max_v2_combo", "Anycubic Kobra 3 Max V2 Combo", "fdm",
            "https://store.anycubic.com/cdn/shop/files/K3MaxV2C-4_Colors_8KG_Filament.jpg?v=1787835165",
            R.drawable.printer_kobra_3_max_v2_combo),
        AnycubicPrinterModel("kobra_4", "Anycubic Kobra 4", "fdm",
            CDN + "K4_2b020b46-6536-4966-a4a1-4301b97be0d4.jpg?v=1788427780&width=640",
            R.drawable.printer_kobra_4),

        AnycubicPrinterModel("kobra_4_combo", "Anycubic Kobra 4 Combo", "fdm",
            "https://eu.anycubic.com/cdn/shop/files/K4C.jpg?v=1780457521",
            R.drawable.printer_kobra_4_combo),
        AnycubicPrinterModel("kobra_3", "Anycubic Kobra 3", "fdm",
            CDN + "1_a69195eb-55c5-4b4d-8f0c-a7d569b5b730.png?v=1788416039&width=640",
            R.drawable.printer_kobra_3),

        AnycubicPrinterModel("kobra_3_combo", "Anycubic Kobra 3 Combo", "fdm",
            "https://store.anycubic.com/cdn/shop/files/K3C-Graybackground2.png?v=1746012088&width=1946",
            R.drawable.printer_kobra_3_combo),
        AnycubicPrinterModel("kobra_3_v2_combo", "Anycubic Kobra 3 V2 Combo", "fdm",
            "https://store.anycubic.com/cdn/shop/files/Kobra3V2-8colors_f756a550-c33f-492f-bd34-2b9af6073535.jpg?v=1757078798&width=1500",
            R.drawable.printer_kobra_3_v2_combo),
        AnycubicPrinterModel("kobra_3_max_combo", "Anycubic Kobra 3 Max Combo", "fdm",
            "https://de.anycubic.com/cdn/shop/files/Kobra3Max4colorswithpla.png?v=1766731825&width=1000",
            R.drawable.printer_kobra_3_max_combo),
        AnycubicPrinterModel("kobra_2_neo", "Anycubic Kobra 2 Neo", "fdm",
            CDN + "Kobra2Neo.png?v=1788415305&width=640",
            R.drawable.printer_kobra_2_neo),
        AnycubicPrinterModel("kobra_2_pro", "Anycubic Kobra 2 Pro", "fdm",
            CDN + "Kobra2Pro.png?v=1788415303&width=640",
            R.drawable.printer_kobra_2_pro),
        AnycubicPrinterModel("kobra_2", "Anycubic Kobra 2", "fdm",
            "https://store.anycubic.com/cdn/shop/files/Kobra2_7b374dfc-1c70-4ec0-ba4d-dc207cdb1842.png?v=1725243648&width=640",
            R.drawable.printer_kobra_2),
        AnycubicPrinterModel("kobra_2_plus", "Anycubic Kobra 2 Plus", "fdm",
            "https://store.anycubic.com/cdn/shop/files/Kobra2Plus_2.jpg?v=1748419225&width=640",
            R.drawable.printer_kobra_2_plus),
        AnycubicPrinterModel("kobra_2_max", "Anycubic Kobra 2 Max", "fdm",
            "https://uk.anycubic.com/cdn/shop/files/Kobra2Max_6.jpg?v=1741159621&width=640",
            R.drawable.printer_kobra_2_max),
        AnycubicPrinterModel("kobra_go", "Anycubic Kobra Go", "fdm",
            "https://fr.anycubic.com/cdn/shop/files/Kobra2Neo_1_a5043bbe-d0a7-4b89-a461-bfd4e156f9d9.jpg?v=1701236480&width=640",
            R.drawable.printer_kobra_go),
        AnycubicPrinterModel("kobra_original", "Anycubic Kobra", "fdm",
            "https://fr.anycubic.com/cdn/shop/files/Kobra2_5_2a56a447-c841-4e94-8a35-f053abcd6180.jpg?v=1701226239&width=640",
            R.drawable.printer_kobra_original),
        AnycubicPrinterModel("kobra_neo", "Anycubic Kobra Neo", "fdm",
            "https://store.anycubic.com/cdn/shop/files/Kobra2Neo_1_5f0bab06-36dd-4fb1-ba8c-6369d990c606.jpg?v=1699869521&width=640",
            R.drawable.printer_kobra_neo),
        AnycubicPrinterModel("kobra_plus", "Anycubic Kobra Plus", "fdm",
            "https://store.anycubic.com/cdn/shop/products/KobraPlus_5.jpg?v=1712649424&width=1000",
            R.drawable.printer_kobra_plus),
        AnycubicPrinterModel("kobra_max", "Anycubic Kobra Max", "fdm",
            "https://store.anycubic.com/cdn/shop/products/KobraMax_1.jpg?v=1770002251&width=640",
            R.drawable.printer_kobra_max),
        AnycubicPrinterModel("vyper", "Anycubic Vyper", "fdm",
            "https://store.anycubic.com/cdn/shop/products/Vyper_9.jpg?v=1712649635&width=640",
            R.drawable.printer_vyper),

        // Résine — Photon
        AnycubicPrinterModel("photon_p1", "Anycubic Photon P1", "resin",
            CDN + "74b96dbb2d19db9758ba306fc55ad040.jpg?v=1788427783&width=640",
            R.drawable.printer_photon_p1),
        AnycubicPrinterModel("photon_p1_max", "Anycubic Photon P1 Max", "resin",
            CDN + "P1M_8bd4d344-b751-4497-a535-4e647ecef572.jpg?v=1788427785&width=640",
            R.drawable.printer_photon_p1_max),
        AnycubicPrinterModel("photon_mono_m7_pro", "Anycubic Photon Mono M7 Pro", "resin",
            CDN + "Photon_Mono_M7_Pro_4_56cf97de-2106-4532-8d9e-ea9737c68459.jpg?v=1788427468&width=640",
            R.drawable.printer_photon_mono_m7_pro),
        AnycubicPrinterModel("photon_mono_m7_max", "Anycubic Photon Mono M7 Max", "resin",
            CDN + "PhotonM7Max_4e1ad8a6-3c1f-48b4-acd4-f7df9ab4a870.jpg?v=1796367695&width=640",
            R.drawable.printer_photon_mono_m7_max),
        AnycubicPrinterModel("photon_mono_m7", "Anycubic Photon Mono M7", "resin",
            CDN + "Photon_Mono_M7_8_f85406fe-b809-403b-a902-c082876f1725.jpg?v=1788427467&width=640",
            R.drawable.printer_photon_mono_m7),
        AnycubicPrinterModel("photon_mono_4", "Anycubic Photon Mono 4", "resin",
            CDN + "PhotonMono4_7b54e678-d2bc-4129-8553-7b8608f9551d.jpg?v=1796367709&width=640",
            R.drawable.printer_photon_mono_4),
        AnycubicPrinterModel("photon_mono_4_ultra", "Anycubic Photon Mono 4 Ultra", "resin",
            CDN + "PhotonMono4ultra_391af61f-0437-4907-9951-ec80cdc62e93.jpg?v=1796367729&width=640",
            R.drawable.printer_photon_mono_4_ultra),
        AnycubicPrinterModel("photon_mono_x", "Anycubic Photon Mono X", "resin",
            "https://store.anycubic.com/cdn/shop/products/PhotonMonoX_1.jpg?v=1682043040&width=1000",
            R.drawable.printer_photon_mono_x),
        AnycubicPrinterModel("photon_mono_x2", "Anycubic Photon Mono X2", "resin",
            "https://fr.anycubic.com/cdn/shop/files/PhotonMonoX2.png?v=1723012593&width=640",
            R.drawable.printer_photon_mono_x2),
        AnycubicPrinterModel("photon_mono_2", "Anycubic Photon Mono 2", "resin",
            "https://eu.anycubic3d.com/cdn/shop/files/Mono2_fd88fc1b-921b-428b-9c10-75b1c1d16bd6.png?v=1788762668",
            R.drawable.printer_photon_mono_2),
        AnycubicPrinterModel("photon_mono_m5s", "Anycubic Photon Mono M5s", "resin",
            "https://uk.anycubic.com/cdn/shop/files/M5s_a717748d-3466-416c-830b-2db7e5a789ad.png?v=1725759030&width=640",
            R.drawable.printer_photon_mono_m5s),
        AnycubicPrinterModel("photon_mono_m5s_pro", "Anycubic Photon Mono M5s Pro", "resin",
            "https://uk.anycubic.com/cdn/shop/files/1_2d5a9820-2ff4-4a59-8aa3-5ae4f13df6b4.jpg?v=1725243532&width=640",
            R.drawable.printer_photon_mono_m5s_pro),
        AnycubicPrinterModel("photon_m3_plus", "Anycubic Photon M3 Plus", "resin",
            "https://us.anycubic3d.com/cdn/shop/files/AnycubicPhotonM3Plus_3.jpg?v=1778487987&width=640",
            R.drawable.printer_photon_m3_plus),
        AnycubicPrinterModel("photon_m3_max", "Anycubic Photon M3 Max", "resin",
            "https://d3mk240zzrnosz.cloudfront.net/assets/TL4640_anycubic-photon-m3-max-7k-resin-3d-printer_121661.jpg",
            R.drawable.printer_photon_m3_max),
        AnycubicPrinterModel("photon_mono_x_6ks", "Anycubic Photon Mono X 6Ks", "resin",
            "https://eu.anycubic.com/cdn/shop/files/AnycubicPhotonMonoX6Ks_6_0b84f76b-e20b-4d86-8ad9-fccf6cc45d76.jpg?v=1741254262&width=640",
            R.drawable.printer_photon_mono_x_6ks),
        AnycubicPrinterModel("photon_mono_4k", "Anycubic Photon Mono 4K", "resin",
            "https://fr.anycubic3d.com/cdn/shop/files/PhotonMono4K_1.jpg?v=1788405193",
            R.drawable.printer_photon_mono_4k),
        AnycubicPrinterModel("photon_m3_premium", "Anycubic Photon M3 Premium", "resin",
            "https://store.anycubic.com/cdn/shop/products/PhotonM3Premium_2.jpg?v=1682831424",
            R.drawable.printer_photon_m3_premium)
    )

    fun fallbackDrawableRes(technology: String?): Int =
        if (technology.equals("resin", ignoreCase = true)) {
            R.drawable.ic_printer_fallback_resin
        } else {
            R.drawable.ic_printer_fallback_fdm
        }

    fun find(id: String): AnycubicPrinterModel? =
        models.firstOrNull { it.id.equals(id.trim(), ignoreCase = true) }

    fun infer(profileName: String): AnycubicPrinterModel? {
        val value = profileName.lowercase()
        return when {
            "kobra x combo" in value -> find("kobra_x_combo")
            "kobra x" in value -> find("kobra_x")
            "kobra s1 ace 2 pro combo" in value -> find("kobra_s1_ace_2_pro_combo")
            "kobra s1 max combo" in value -> find("kobra_s1_max_combo")
            "kobra s1 combo" in value -> find("kobra_s1_combo")
            "kobra s1 max" in value -> find("kobra_s1_max")
            "kobra s1" in value -> find("kobra_s1")
            "kobra 4 combo" in value -> find("kobra_4_combo")
            "kobra 4" in value -> find("kobra_4")
            "kobra 3 max v2 combo" in value -> find("kobra_3_max_v2_combo")
            "kobra 3 max v2" in value -> find("kobra_3_max_v2")
            "kobra 3 max combo" in value -> find("kobra_3_max_combo")
            "kobra 3 v2 combo" in value -> find("kobra_3_v2_combo")
            "kobra 3 combo" in value -> find("kobra_3_combo")
            "kobra 3 max" in value -> find("kobra_3_max_v2")
            "kobra 3" in value -> find("kobra_3")
            "kobra 2 neo" in value -> find("kobra_2_neo")
            "kobra 2 pro" in value -> find("kobra_2_pro")
            "kobra 2 plus" in value -> find("kobra_2_plus")
            "kobra 2 max" in value -> find("kobra_2_max")
            "kobra 2" in value -> find("kobra_2")
            "kobra max" in value -> find("kobra_max")
            "kobra plus" in value -> find("kobra_plus")
            "kobra go" in value -> find("kobra_go")
            "kobra neo" in value -> find("kobra_neo")
            "vyper" in value -> find("vyper")
            value.contains("kobra") -> find("kobra_original")
            "photon p1 max" in value -> find("photon_p1_max")
            "photon p1" in value -> find("photon_p1")
            "mono m7 pro" in value -> find("photon_mono_m7_pro")
            "mono m7 max" in value -> find("photon_mono_m7_max")
            "mono m7" in value -> find("photon_mono_m7")
            "mono m5s pro" in value -> find("photon_mono_m5s_pro")
            "mono m5s" in value -> find("photon_mono_m5s")
            "mono 4 ultra" in value -> find("photon_mono_4_ultra")
            "mono 4k" in value -> find("photon_mono_4k")
            "mono x 6ks" in value -> find("photon_mono_x_6ks")
            "mono x2" in value -> find("photon_mono_x2")
            "mono x" in value -> find("photon_mono_x")
            "mono 2" in value -> find("photon_mono_2")
            "m3 premium" in value -> find("photon_m3_premium")
            "m3 plus" in value -> find("photon_m3_plus")
            "m3 max" in value -> find("photon_m3_max")
            "mono 4" in value -> find("photon_mono_4")
            else -> null
        }
    }
}
