package fr.kobrax.remote

/**
 * Valeurs issues des fiches constructeur Anycubic. Les champs inconnus restent vides :
 * aucune caractéristique n'est extrapolée d'un modèle voisin.
 */
data class ManufacturerPrinterSpecs(
    val x: String = "", val y: String = "", val z: String = "",
    val nozzle: String = "", val nozzleTemp: String = "", val bedTemp: String = "",
    val speed: String = "", val materials: String = "", val resolution: String = "",
    val layerHeight: String = "", val source: String
)

object AnycubicTechnicalSpecs {
    private const val STORE = "https://store.anycubic.com/products/"
    private fun fdm(x: Int, y: Int, z: Int, nozzleTemp: Int, bedTemp: Int, speed: Int,
                    materials: String, slug: String, nozzle: String = "0,4") =
        ManufacturerPrinterSpecs(x=x.toString(), y=y.toString(), z=z.toString(), nozzle=nozzle,
            nozzleTemp=nozzleTemp.toString(), bedTemp=bedTemp.toString(), speed=speed.toString(),
            materials=materials, source=STORE+slug)
    private fun resin(x: Int, y: Int, z: Int, resolution: String, layer: String, speed: String,
                      slug: String) =
        ManufacturerPrinterSpecs(x=x.toString(), y=y.toString(), z=z.toString(),
            resolution=resolution, layerHeight=layer, speed=speed, materials="Résines UV 405 nm compatibles",
            source=STORE+slug)

    private val pla = "PLA / PETG / TPU"
    private val modern = "PLA / PETG / TPU (selon configuration ACE)"
    private val specs: Map<String, ManufacturerPrinterSpecs> = buildMap {
        val kx = fdm(260,260,260,300,100,600,"PLA / PETG / TPU / PVA / PLA-CF / PETG-CF / ASA","products/kobra-x")
        put("kobra_x", kx); put("kobra_x_combo", kx)
        val k4 = fdm(260,260,260,300,100,600,pla,"products/kobra-4-3d-printer")
        put("kobra_4",k4); put("kobra_4_combo",k4)
        val s1 = fdm(250,250,250,320,120,600,modern,"products/kobra-s1-ace-2-pro-combo-3d-printer")
        listOf("kobra_s1","kobra_s1_combo","kobra_s1_ace_2_pro_combo").forEach { put(it,s1) }
        val s1max = ManufacturerPrinterSpecs(x="350",y="350",z="350",nozzle="0,4",nozzleTemp="350",bedTemp="120",source="https://store.anycubic.com/collections/3d-printers")
        put("kobra_s1_max",s1max); put("kobra_s1_max_combo",s1max)
        val k3 = fdm(250,250,260,300,110,600,pla,"products/anycubic-kobra-3")
        put("kobra_3",k3); put("kobra_3_combo",k3)
        val k3v2 = fdm(255,255,260,300,110,600,pla,"products/kobra-x")
        put("kobra_3_v2_combo",k3v2)
        val k3max = fdm(420,420,500,300,90,600,pla,"products/kobra-3-max-v2-3d-printer")
        listOf("kobra_3_max_v2","kobra_3_max_v2_combo").forEach { put(it,k3max) }
        val k2 = fdm(250,220,220,260,110,300,"PLA / ABS / PETG / TPU","products/kobra-2")
        put("kobra_2",k2)
        val k2neo = fdm(250,220,220,260,110,250,"PLA / ABS / PETG / TPU","products/kobra-2-neo")
        put("kobra_2_neo",k2neo)
        val k2pro = fdm(250,220,220,260,110,500,"PLA / ABS / PETG / TPU","products/kobra-2-pro")
        put("kobra_2_pro",k2pro)
        val k2plus = fdm(320,320,400,260,90,500,"PLA / ABS / PETG / TPU","products/kobra-2-plus")
        put("kobra_2_plus",k2plus)
        val k2max = fdm(420,420,500,260,90,500,"PLA / ABS / PETG / TPU","products/kobra-2-max")
        put("kobra_2_max",k2max)
        val neo = fdm(220,220,250,260,110,100,"PLA / ABS / PETG / TPU","products/kobra-neo")
        put("kobra_neo",neo)
        val plus = fdm(300,300,350,260,90,180,"PLA / ABS / PETG / TPU","products/kobra-plus")
        put("kobra_plus",plus)
        val vyper = fdm(245,245,260,260,110,180,"PLA / ABS / PETG / TPU / Wood","products/anycubic-vyper")
        put("vyper",vyper)
        put("kobra_go",fdm(220,220,250,260,110,100,"PLA / ABS / PETG / TPU","products/kobra-go"))
        put("kobra_original",fdm(220,220,250,260,110,100,"PLA / ABS / PETG / TPU","products/kobra"))
        put("kobra_max",fdm(400,400,450,260,90,180,"PLA / ABS / PETG / TPU","products/kobra-max"))

        val m7 = resin(223,126,230,"16,8 × 24,8 µm","0,01–0,15 mm","90 mm/h (150 mm/h résine rapide)","products/photon-mono-m7")
        put("photon_mono_m7",m7)
        val m7pro = resin(223,126,230,"16,8 × 24,8 µm","0,01–0,15 mm","130 mm/h (170 mm/h résine rapide)","products/photon-mono-m7-pro")
        put("photon_mono_m7_pro",m7pro)
        val m7max = resin(298,164,300,"46 × 46 µm","0,01–0,15 mm","63 mm/h (86 mm/h résine rapide)","products/photon-mono-m7-max")
        put("photon_mono_m7_max",m7max)
        val mono4 = resin(153,87,165,"17 × 17 µm","0,03–0,15 mm","50 mm/h (70 mm/h résine rapide)","products/photon-mono-4")
        put("photon_mono_4",mono4)
        val mono4u = resin(153,87,165,"17 × 17 µm","0,02–0,15 mm","80 mm/h (120 mm/h résine rapide)","products/photon-mono-4-ultra")
        put("photon_mono_4_ultra",mono4u)
        put("photon_mono_2",resin(89,143,165,"35 µm","—","50 mm/h","products/photon-mono-2-3d-printer"))
        put("photon_mono_x2",resin(196,122,200,"48 µm","—","60 mm/h","products/photon-mono-x2-sla-3d-printer"))
        put("photon_mono_m5s",resin(218,123,200,"19 µm","0,01–0,15 mm","105 mm/h (résine rapide)","products/photon-mono-m5s"))
        put("photon_mono_m5s_pro",resin(223.78.toInt(),126,200,"16,8 × 24,8 µm","—","105 mm/h","products/photon-mono-m5s-pro"))
        put("photon_p1",resin(223,126,230,"16,8 × 24,8 µm","—","25–35 mm/h à 0,05 mm","collections/3d-printers"))
        put("photon_p1_max",resin(285,214,300,"24,8 × 24,8 µm","—","15–25 mm/h à 0,05 mm","collections/3d-printers"))
        put("photon_mono_x",resin(192,120,245,"50 µm","—","60 mm/h","products/photon-mono-x"))
        put("photon_mono_x_6ks",resin(197,122,245,"34 µm","—","80 mm/h","products/photon-mono-x-6k"))
        put("photon_mono_4k",resin(132,80,165,"35 µm","—","50 mm/h","products/photon-mono-4k"))
        put("photon_m3_plus",resin(197,122,245,"34 µm","—","100 mm/h","products/photon-m3-plus"))
        put("photon_m3_max",resin(298,164,300,"46 µm","—","60 mm/h","products/photon-m3-max"))
        put("photon_m3_premium",resin(123,219,250,"28,5 µm","—","95 mm/h","products/photon-m3-premium-3d-printer"))
    }

    fun forModel(id: String?): ManufacturerPrinterSpecs? = id?.let { specs[it] }
}
