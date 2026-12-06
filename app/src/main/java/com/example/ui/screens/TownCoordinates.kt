package com.example.ui.screens

import android.content.Context
import com.example.data.geo.GeoapifyGeocodingService
import com.example.data.geo.PhotonGeocodingService
import com.example.data.geo.PlaceCandidate
import com.example.data.geo.PlaceSearchOutcome
import com.example.data.geo.ProviderSearchResult
import com.example.data.geo.ProviderStatus
import com.example.data.model.GpxPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.util.Locale
import kotlin.math.*

object TownCoordinates {
    private val COORDINATES = mapOf(
        "saint-jean-pied-de-port" to Pair(43.1636, -1.2378),
        "saint jean pied de port" to Pair(43.1636, -1.2378),
        "st jean" to Pair(43.1636, -1.2378),
        "roncesvalles" to Pair(42.9897, -1.3197),
        "orregaga" to Pair(42.9897, -1.3197),
        "zubiri" to Pair(42.9308, -1.5039),
        "pamplona" to Pair(42.8125, -1.6458),
        "iruña" to Pair(42.8125, -1.6458),
        "puente la reina" to Pair(42.6738, -1.8152),
        "estella" to Pair(42.6713, -2.0305),
        "lizarra" to Pair(42.6713, -2.0305),
        "los arcos" to Pair(42.5694, -2.1932),
        "viana" to Pair(42.5167, -2.3719),
        "logroño" to Pair(42.4627, -2.4449),
        "logrono" to Pair(42.4627, -2.4449),
        "navarrete" to Pair(42.4289, -2.5608),
        "nájera" to Pair(42.4162, -2.7346),
        "najera" to Pair(42.4162, -2.7346),
        "santo domingo de la calzada" to Pair(42.4410, -2.9536),
        "santo domingo" to Pair(42.4410, -2.9536),
        "grañón" to Pair(42.4500, -3.0278),
        "belorado" to Pair(42.4194, -3.1906),
        "tosantos" to Pair(42.4139, -3.2417),
        "villafranca montes de oca" to Pair(42.3889, -3.3083),
        "san juan de ortega" to Pair(42.3789, -3.4356),
        "atapuerca" to Pair(42.3769, -3.5078),
        "burgos" to Pair(42.3440, -3.6969),
        "tardajos" to Pair(42.3486, -3.8189),
        "rabé de las calzadas" to Pair(42.3397, -3.8361),
        "hornillos del camino" to Pair(42.3392, -3.9248),
        "hornillos" to Pair(42.3392, -3.9248),
        "hontanas" to Pair(42.3125, -4.0458),
        "castrojeriz" to Pair(42.2886, -4.1394),
        "itero de la vega" to Pair(42.2847, -4.2583),
        "boadilla del camino" to Pair(42.2589, -4.3472),
        "frómista" to Pair(42.2683, -4.4042),
        "fromista" to Pair(42.2683, -4.4042),
        "población de campos" to Pair(42.2667, -4.4489),
        "villalcázar de sirga" to Pair(42.3167, -4.5428),
        "carrión de los condes" to Pair(42.3397, -4.6033),
        "carrion de los condes" to Pair(42.3397, -4.6033),
        "carrion" to Pair(42.3397, -4.6033),
        "calzadilla de la cueza" to Pair(42.3683, -4.7861),
        "ledigos" to Pair(42.3551, -4.8647),
        "terradillos de los templarios" to Pair(42.3625, -4.8967),
        "moratinos" to Pair(42.3606, -4.9242),
        "sahagún" to Pair(42.3712, -5.0298),
        "sahagun" to Pair(42.3712, -5.0298),
        "bercianos del real camino" to Pair(42.3861, -5.1472),
        "el burgo ranero" to Pair(42.4239, -5.2217),
        "reliegos" to Pair(42.4764, -5.3375),
        "mansilla de las mulas" to Pair(42.4975, -5.4169),
        "león" to Pair(42.5987, -5.5671),
        "leon" to Pair(42.5987, -5.5671),
        "la virgen del camino" to Pair(42.5786, -5.6444),
        "villadangos del páramo" to Pair(42.5181, -5.7656),
        "san martín del camino" to Pair(42.4925, -5.8058),
        "san martin del camino" to Pair(42.4925, -5.8058),
        "hospital de órbigo" to Pair(42.4633, -5.9189),
        "hospital de orbigo" to Pair(42.4633, -5.9189),
        "astorga" to Pair(42.4578, -6.0560),
        "santa catalina de somoza" to Pair(42.4578, -6.1583),
        "el ganso" to Pair(42.4639, -6.2083),
        "rabanal del camino" to Pair(42.4820, -6.2842),
        "foncebadón" to Pair(42.4989, -6.3425),
        "cruz de ferro" to Pair(42.4908, -6.3689),
        "manjarín" to Pair(42.4939, -6.3889),
        "el acebo" to Pair(42.5089, -6.4172),
        "riego de ambrós" to Pair(42.5208, -6.4633),
        "molinaseca" to Pair(42.5381, -6.5202),
        "ponferrada" to Pair(42.5466, -6.5909),
        "camponaraya" to Pair(42.5800, -6.6700),
        "cacabelos" to Pair(42.5994, -6.7264),
        "villafranca del bierzo" to Pair(42.6074, -6.8106),
        "villafranca" to Pair(42.6074, -6.8106),
        "pereje" to Pair(42.6167, -6.8833),
        "trabadelo" to Pair(42.6458, -6.8833),
        "vega de valcarce" to Pair(42.6644, -6.9483),
        "amasmestas" to Pair(42.6750, -6.9667),
        "las herrerías" to Pair(42.6847, -7.0042),
        "o cebreiro" to Pair(42.7077, -7.0425),
        "cebreiro" to Pair(42.7077, -7.0425),
        "liñares" to Pair(42.7158, -7.0864),
        "hospital da condesa" to Pair(42.7172, -7.0989),
        "alto do poio" to Pair(42.7214, -7.1158),
        "fonfría" to Pair(42.7250, -7.1361),
        "triacastela" to Pair(42.7561, -7.1952),
        "san xil" to Pair(42.7667, -7.2667),
        "samos" to Pair(42.7314, -7.3278),
        "sarria" to Pair(42.7766, -7.4144),
        "barbadelo" to Pair(42.7667, -7.4667),
        "ferreiros" to Pair(42.7722, -7.5389),
        "portomarín" to Pair(42.8075, -7.6186),
        "portomarin" to Pair(42.8075, -7.6186),
        "gonzar" to Pair(42.8458, -7.6833),
        "castromaior" to Pair(42.8542, -7.7083),
        "hospital da cruz" to Pair(42.8611, -7.7333),
        "ventas de narón" to Pair(42.8667, -7.7556),
        "ligonde" to Pair(42.8750, -7.7778),
        "airexe" to Pair(42.8792, -7.7944),
        "palas de rei" to Pair(42.8736, -7.8689),
        "palas" to Pair(42.8736, -7.8689),
        "san xulián do camiño" to Pair(42.8833, -7.9000),
        "casanova" to Pair(42.8917, -7.9417),
        "coto" to Pair(42.9000, -7.9667),
        "leboreiro" to Pair(42.9083, -7.9833),
        "furelos" to Pair(42.9125, -8.0042),
        "melide" to Pair(42.9150, -8.0164),
        "boente" to Pair(42.9167, -8.0778),
        "castañeda" to Pair(42.9222, -8.1111),
        "ribadiso" to Pair(42.9250, -8.1400),
        "arzúa" to Pair(42.9269, -8.1639),
        "arzua" to Pair(42.9269, -8.1639),
        "calzada" to Pair(42.9200, -8.2167),
        "salceda" to Pair(42.9111, -8.2833),
        "santa irene" to Pair(42.9125, -8.3278),
        "a rúa" to Pair(42.9083, -8.3500),
        "o pedrouzo" to Pair(42.9064, -8.3614),
        "pedrouzo" to Pair(42.9064, -8.3614),
        "arca do pino" to Pair(42.9064, -8.3614),
        "amenal" to Pair(42.9028, -8.4111),
        "san paio" to Pair(42.8972, -8.4389),
        "lavacolla" to Pair(42.8989, -8.4489),
        "vilamaior" to Pair(42.8944, -8.4694),
        "san marcos" to Pair(42.8889, -8.4889),
        "monte do gozo" to Pair(42.8894, -8.4947),
        "santiago de compostela" to Pair(42.8782, -8.5448),
        "santiago" to Pair(42.8782, -8.5448),

        // Camino Portugués
        "tui" to Pair(42.0461, -8.6444),
        "valença do minho" to Pair(42.0319, -8.6444),
        "o porriño" to Pair(42.1611, -8.6200),
        "o porrino" to Pair(42.1611, -8.6200),
        "porriño" to Pair(42.1611, -8.6200),
        "mos" to Pair(42.1969, -8.6203),
        "redondela" to Pair(42.2831, -8.6094),
        "cesantes" to Pair(42.3014, -8.6075),
        "arcade" to Pair(42.3392, -8.6111),
        "ponte sampaio" to Pair(42.3486, -8.6083),
        "pontevedra" to Pair(42.4310, -8.6444),
        "alba" to Pair(42.4667, -8.6417),
        "barro" to Pair(42.5222, -8.6389),
        "briallos" to Pair(42.5444, -8.6444),
        "caldas de reis" to Pair(42.6047, -8.6425),
        "caldas" to Pair(42.6047, -8.6425),
        "valga" to Pair(42.6889, -8.6489),
        "pontecesures" to Pair(42.7208, -8.6536),
        "padrón" to Pair(42.7383, -8.6608),
        "padron" to Pair(42.7383, -8.6608),
        "iria flavia" to Pair(42.7472, -8.6583),
        "a esfarrapada" to Pair(42.7667, -8.6389),
        "rúa" to Pair(42.7778, -8.6250),
        "esclavitud" to Pair(42.8000, -8.6083),
        "teo" to Pair(42.7933, -8.5833),
        "o milladoiro" to Pair(42.8483, -8.5772),
        "milladoiro" to Pair(42.8483, -8.5772),

        // Camino del Norte
        "ribadeo" to Pair(43.5369, -7.0408),
        "lourenzá" to Pair(43.4717, -7.2978),
        "lourenza" to Pair(43.4717, -7.2978),
        "mondoñedo" to Pair(43.4286, -7.3622),
        "mondonedo" to Pair(43.4286, -7.3622),
        "abadín" to Pair(43.3644, -7.4764),
        "abadin" to Pair(43.3644, -7.4764),
        "vilalba" to Pair(43.2981, -7.6811),
        "baamonde" to Pair(43.1764, -7.7533),
        "sobrado dos monxes" to Pair(43.0403, -8.0228),
        "sobrado" to Pair(43.0403, -8.0228),
        "boimorto" to Pair(43.0078, -8.1264),

        // Camino Primitivo
        "oviedo" to Pair(43.3619, -5.8494),
        "grado" to Pair(43.3892, -6.0744),
        "cornellana" to Pair(43.4111, -6.1556),
        "salas" to Pair(43.4119, -6.2592),
        "la espina" to Pair(43.3917, -6.3472),
        "tineo" to Pair(43.3364, -6.4117),
        "borres" to Pair(43.2917, -6.5333),
        "pola de allande" to Pair(43.2731, -6.6111),
        "la mesa" to Pair(43.2208, -6.8208),
        "grandas de salime" to Pair(43.2167, -6.8744),
        "grandas" to Pair(43.2167, -6.8744),
        "a fonsagrada" to Pair(43.1256, -7.0694),
        "fonsagrada" to Pair(43.1256, -7.0694),
        "o cádavo" to Pair(43.0189, -7.2622),
        "o cadavo" to Pair(43.0189, -7.2622),
        "cadavo" to Pair(43.0189, -7.2622),
        "castroverde" to Pair(43.0300, -7.3250),
        "lugo" to Pair(43.0097, -7.5567),
        "san romao da retorta" to Pair(42.9697, -7.7022),
        "san romao" to Pair(42.9697, -7.7022),
        "ferreira" to Pair(42.9367, -7.8683),

        // Finisterre y Muxía
        "negreira" to Pair(42.9094, -8.7358),
        "olveiroa" to Pair(42.9772, -9.0433),
        "cee" to Pair(42.9558, -9.1894),
        "corcubión" to Pair(42.9439, -9.1947),
        "corcubion" to Pair(42.9439, -9.1947),
        "fisterra" to Pair(42.9078, -9.2628),
        "finisterre" to Pair(42.9078, -9.2628),
        "lires" to Pair(43.0039, -9.2458),
        "muxía" to Pair(43.1056, -9.2181),
        "muxia" to Pair(43.1056, -9.2181),

        // Camino Inglés
        "ferrol" to Pair(43.4832, -8.2369),
        "neda" to Pair(43.4986, -8.1569),
        "pontedeume" to Pair(43.4072, -8.1706),
        "miño" to Pair(43.3481, -8.2047),
        "betanzos" to Pair(43.2808, -8.2114),
        "hospital de bruma" to Pair(43.1583, -8.3267),
        "bruma" to Pair(43.1583, -8.3267),
        "sigüeiro" to Pair(42.9678, -8.4431),
        "sigueiro" to Pair(42.9678, -8.4431),

        // Ciudades Principales
        "madrid" to Pair(40.4168, -3.7038),
        "barcelona" to Pair(41.3879, 2.1699),
        "valencia" to Pair(39.4699, -0.3763),
        "sevilla" to Pair(37.3891, -5.9845),
        "zaragoza" to Pair(41.6488, -0.8891),
        "málaga" to Pair(36.7213, -4.4214),
        "malaga" to Pair(36.7213, -4.4214),
        "bilbao" to Pair(43.2630, -2.9350),
        "santander" to Pair(43.4623, -3.8099),
        "san sebastián" to Pair(43.3183, -1.9812),
        "san sebastian" to Pair(43.3183, -1.9812),
        "donostia" to Pair(43.3183, -1.9812),
        "irún" to Pair(43.3390, -1.7894),
        "irun" to Pair(43.3390, -1.7894),
        "gijón" to Pair(43.5322, -5.6611),
        "gijon" to Pair(43.5322, -5.6611),
        "a coruña" to Pair(43.3623, -8.4115),
        "la coruña" to Pair(43.3623, -8.4115),
        "vigo" to Pair(42.2406, -8.7207),
        "ourense" to Pair(42.3364, -7.8639),
        "orense" to Pair(42.3364, -7.8639),
        "zamora" to Pair(41.5036, -5.7467),
        "salamanca" to Pair(40.9701, -5.6635),
        "mérida" to Pair(38.9161, -6.3437),
        "merida" to Pair(38.9161, -6.3437),
        "cáceres" to Pair(39.4753, -6.3722),
        "caceres" to Pair(39.4753, -6.3722),
        "granada" to Pair(37.1773, -3.5986),
        "córdoba" to Pair(37.8882, -4.7794),
        "cordoba" to Pair(37.8882, -4.7794),
        "toledo" to Pair(39.8628, -4.0273),
        "segovia" to Pair(40.9429, -4.1088),
        "ávila" to Pair(40.6565, -4.6818),
        "avila" to Pair(40.6565, -4.6818),
        "huesca" to Pair(42.1362, -0.4087),
        "jaca" to Pair(42.5707, -0.5500),
        "canfranc" to Pair(42.7167, -0.5167),
        "somport" to Pair(42.7972, -0.5283),

        // Camino de San Salvador
        "la robla" to Pair(42.8025, -5.6286),
        "poladura de la tercia" to Pair(42.9806, -5.7486),
        "poladura" to Pair(42.9806, -5.7486),
        "pajares" to Pair(43.0039, -5.7867),
        "pola de lena" to Pair(43.1611, -5.8286),

        // Camino del Baztán
        "bayona" to Pair(43.4929, -1.4748),
        "ustaritz" to Pair(43.3986, -1.4558),
        "ainhoa" to Pair(43.3067, -1.4986),
        "dantxarinea" to Pair(43.2986, -1.5033),
        "urdazubi" to Pair(43.2667, -1.5039),
        "urdax" to Pair(43.2667, -1.5039),
        "elizondo" to Pair(43.1469, -1.5208),
        "berroeta" to Pair(43.0767, -1.5750),
        "olagüe" to Pair(42.9667, -1.6033),
        "olague" to Pair(42.9667, -1.6033),
        "trinidad de arre" to Pair(42.8333, -1.6167),

        // Camino Vasco del Interior
        "hernani" to Pair(43.2667, -1.9750),
        "tolosa" to Pair(43.1367, -2.0739),
        "zerain" to Pair(43.0119, -2.2711),
        "beasain" to Pair(43.0486, -2.2039),
        "zegama" to Pair(42.9750, -2.2906),
        "salvatierra" to Pair(42.8517, -2.3906),
        "agurain" to Pair(42.8517, -2.3906),
        "vitoria" to Pair(42.8467, -2.6717),
        "vitoria-gasteiz" to Pair(42.8467, -2.6717),
        "gasteiz" to Pair(42.8467, -2.6717),
        "la puebla de arganzón" to Pair(42.7667, -2.8306),
        "arganzón" to Pair(42.7667, -2.8306),
        "arganzon" to Pair(42.7667, -2.8306),
        "haro" to Pair(42.5767, -2.8472),

        // Camino Sanabrés
        "granja de moreruela" to Pair(41.8106, -5.7578),
        "tábara" to Pair(41.8242, -5.9622),
        "tabara" to Pair(41.8242, -5.9622),
        "santa croya de tera" to Pair(41.9897, -5.9722),
        "santa croya" to Pair(41.9897, -5.9722),
        "rionegro del puente" to Pair(42.0069, -6.2269),
        "rionegro" to Pair(42.0069, -6.2269),
        "mombuey" to Pair(42.0236, -6.3681),
        "puebla de sanabria" to Pair(42.0550, -6.6339),
        "lubián" to Pair(42.0361, -6.9083),
        "lubian" to Pair(42.0361, -6.9083),
        "a gudiña" to Pair(42.0611, -7.1389),
        "a gudina" to Pair(42.0611, -7.1389),
        "laza" to Pair(42.0611, -7.4611),
        "xunqueira de ambía" to Pair(42.2044, -7.7347),
        "xunqueira" to Pair(42.2044, -7.7347),
        "cea" to Pair(42.4639, -8.0125),
        "a laxe" to Pair(42.6167, -8.1500),
        "laxe" to Pair(42.6167, -8.1500),
        "silleda" to Pair(42.6972, -8.2472),
        "bandeira" to Pair(42.7486, -8.2833),
        "outeiro" to Pair(42.7847, -8.3847),

        // Vía de la Plata
        "guillena" to Pair(37.5283, -6.0528),
        "castilblanco de los arroyos" to Pair(37.6719, -5.9892),
        "almadén de la plata" to Pair(37.8736, -6.0825),
        "monesterio" to Pair(38.0872, -6.2750),
        "fuente de cantos" to Pair(38.2467, -6.3117),
        "zafra" to Pair(38.4258, -6.4175),
        "los santos de maimona" to Pair(38.4500, -6.3833),
        "villafranca de los barros" to Pair(38.5611, -6.3389),
        "almendralejo" to Pair(38.6833, -6.4069),
        "torremejía" to Pair(38.7897, -6.3769),
        "torremejia" to Pair(38.7897, -6.3769),
        "alcuéscar" to Pair(39.1806, -6.2306),
        "alcuescar" to Pair(39.1806, -6.2306),
        "cañaveral" to Pair(39.7917, -6.4939),
        "canaveral" to Pair(39.7917, -6.4939),
        "galisteo" to Pair(39.9767, -6.2694),
        "cáparra" to Pair(40.1667, -6.1000),
        "caparra" to Pair(40.1667, -6.1000),
        "oliva de plasencia" to Pair(40.1117, -6.0875),
        "baños de montemayor" to Pair(40.3183, -5.8569),
        "banos de montemayor" to Pair(40.3183, -5.8569),
        "calzada de béjar" to Pair(40.4139, -5.8167),
        "calzada de bejar" to Pair(40.4139, -5.8167),
        "el cubo de la tierra del vino" to Pair(41.2536, -5.7083),
        "el cubo" to Pair(41.2536, -5.7083),
        "riego del camino" to Pair(41.8222, -5.6944),
        "benavente" to Pair(42.0033, -5.6783),
        "alija del infantado" to Pair(42.1361, -5.8306),
        "la bañeza" to Pair(42.2986, -5.8986),
        "la baneza" to Pair(42.2986, -5.8986)
    )

    val geocodedCache = java.util.concurrent.ConcurrentHashMap<String, Pair<Double, Double>>()

    private fun normalizeSearchText(text: String): String {
        val decomposed = java.text.Normalizer.normalize(text.trim().lowercase(), java.text.Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = i - 1
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = temp
            }
        }
        return dp[b.length]
    }

    suspend fun searchPlacesAsync(
        query: String,
        context: Context? = null,
        biasLat: Double? = null,
        biasLon: Double? = null
    ): PlaceSearchOutcome {
        val qNorm = normalizeSearchText(query)
        if (qNorm.length < 2) return PlaceSearchOutcome(emptyList())

        val lang = Locale.getDefault().language.ifBlank { "es" }
        val geoKey = com.example.data.ai.AiSecurityManager.getEmbeddedGeoapifyApiKey().orEmpty()

        // Lanzar Geoapify y Photon en paralelo
        val (geoRes, photonRes) = coroutineScope {
            val geoDeferred = async(Dispatchers.IO) {
                GeoapifyGeocodingService.searchPlaces(
                    query = query,
                    apiKey = geoKey,
                    lang = lang,
                    limit = 8,
                    biasLat = biasLat,
                    biasLon = biasLon
                )
            }
            val photonDeferred = async(Dispatchers.IO) {
                PhotonGeocodingService.searchPlaces(
                    query = query,
                    lang = lang,
                    limit = 8,
                    biasLat = biasLat,
                    biasLon = biasLon
                )
            }
            geoDeferred.await() to photonDeferred.await()
        }

        val combined = mutableListOf<PlaceCandidate>()
        combined.addAll(geoRes.places)
        combined.addAll(photonRes.places)

        val bothRemoteFailed = (geoRes.status != ProviderStatus.OK && geoRes.status != ProviderStatus.NO_RESULTS) &&
            (photonRes.status != ProviderStatus.OK && photonRes.status != ProviderStatus.NO_RESULTS)

        // Respaldo con diccionario local + Geocoder de Android si hay pocos resultados o fallaron los proveedores remotos
        if (combined.size < 3 || bothRemoteFailed) {
            val queryTokens = qNorm.split(" ").filter { it.isNotBlank() }
            for ((k, coord) in COORDINATES) {
                val kNorm = normalizeSearchText(k)
                val kTokens = kNorm.split(" ").filter { it.isNotBlank() }
                val allTokensMatch = queryTokens.isNotEmpty() && queryTokens.all { qt ->
                    kTokens.any { kt ->
                        kt.contains(qt) ||
                            (qt.length >= 4 && levenshtein(qt, kt) <= 1) ||
                            (qt.length >= 7 && levenshtein(qt, kt) <= 2)
                    }
                }
                if (kNorm.contains(qNorm) || allTokensMatch) {
                    val formatted = k.split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
                    combined.add(
                        PlaceCandidate(
                            displayName = formatted,
                            placeType = "Localidad del Camino",
                            locality = "Diccionario local",
                            lat = coord.first,
                            lon = coord.second,
                            source = "Local"
                        )
                    )
                }
            }

            if (context != null && combined.size < 4) {
                try {
                    if (android.location.Geocoder.isPresent()) {
                        val geocoder = android.location.Geocoder(context, Locale.getDefault())
                        @Suppress("DEPRECATION")
                        val list = geocoder.getFromLocationName(query, 5)
                        if (!list.isNullOrEmpty()) {
                            for (addr in list) {
                                val name = addr.featureName
                                    ?: addr.locality
                                    ?: addr.subAdminArea
                                    ?: addr.adminArea
                                if (!name.isNullOrBlank()) {
                                    val loc = listOfNotNull(addr.locality, addr.adminArea, addr.countryName)
                                        .filter { it.isNotBlank() && !it.equals(name, ignoreCase = true) }
                                        .distinct()
                                        .joinToString(", ")
                                    combined.add(
                                        PlaceCandidate(
                                            displayName = name,
                                            placeType = "Android Geocoder",
                                            locality = loc,
                                            lat = addr.latitude,
                                            lon = addr.longitude,
                                            source = "Android"
                                        )
                                    )
                                }
                            }
                        }
                    }
                } catch (_: Exception) {}
            }
        }

        // Quitar duplicados (nombre normalizado igual o muy cercano geográficamente) y calcular distancia
        val deduped = mutableListOf<PlaceCandidate>()
        for (cand in combined) {
            val candNorm = normalizeSearchText(cand.displayName)
            val alreadyExists = deduped.any { existing ->
                val exNorm = normalizeSearchText(existing.displayName)
                val sameName = candNorm == exNorm ||
                    (candNorm.length >= 5 && exNorm.length >= 5 && (candNorm.contains(exNorm) || exNorm.contains(candNorm)))
                val distMeters = approxDistKm(cand.lat, cand.lon, existing.lat, existing.lon) * 1000.0
                sameName && distMeters < 350.0
            }
            if (!alreadyExists) {
                val distKm = if (biasLat != null && biasLon != null) {
                    approxDistKm(biasLat, biasLon, cand.lat, cand.lon)
                } else null
                val withDist = cand.copy(distanceKm = distKm)
                deduped.add(withDist)

                // Guardar en caché confirmada
                val fullLabel = if (cand.locality.isNotBlank() && cand.locality != "Diccionario local") {
                    "${cand.displayName}, ${cand.locality}"
                } else {
                    cand.displayName
                }
                geocodedCache.putIfAbsent(candNorm, Pair(cand.lat, cand.lon))
                geocodedCache.putIfAbsent(cand.displayName.lowercase(), Pair(cand.lat, cand.lon))
                geocodedCache.putIfAbsent(fullLabel.lowercase(), Pair(cand.lat, cand.lon))
                geocodedCache.putIfAbsent(normalizeSearchText(fullLabel), Pair(cand.lat, cand.lon))
            }
        }

        // Ordenar por parecido del nombre, relevancia de tipo (localidad/POI sobre calle) y cercanía
        val qTokens = qNorm.split(" ").filter { it.isNotBlank() }
        val knownCaminoCoord = COORDINATES.entries.firstOrNull { (k, _) ->
            val kNorm = normalizeSearchText(k)
            kNorm == qNorm || (qNorm.length >= 5 && levenshtein(qNorm, kNorm) <= 1) ||
                qTokens.all { qt -> kNorm.split(" ").any { kt -> kt == qt || (qt.length >= 5 && levenshtein(qt, kt) <= 1) } }
        }?.value

        val sorted = deduped.sortedWith(
            compareBy<PlaceCandidate>(
                { cand ->
                    val cNorm = normalizeSearchText(cand.displayName)
                    val fullNorm = normalizeSearchText("${cand.displayName} ${cand.locality}")
                    val nearKnownCamino = knownCaminoCoord != null &&
                        approxDistKm(knownCaminoCoord.first, knownCaminoCoord.second, cand.lat, cand.lon) <= 15.0
                    val baseScore = when {
                        cNorm == qNorm -> 0
                        cNorm.startsWith(qNorm) -> 1
                        qTokens.all { fullNorm.contains(it) } -> 2
                        qTokens.any { cNorm.contains(it) } -> 3
                        else -> 4
                    }
                    baseScore - (if (nearKnownCamino) 1 else 0)
                },
                { cand -> cand.distanceKm ?: 99999.0 }
            )
        ).take(10)

        val statusMessage = when {
            bothRemoteFailed -> {
                val statuses = listOf(geoRes.status, photonRes.status)
                when {
                    statuses.all { it == ProviderStatus.NO_CONNECTION } ->
                        "Sin conexión a Internet. Mostrando búsqueda de respaldo local."
                    statuses.any { it == ProviderStatus.QUOTA_EXCEEDED } ->
                        "Cuota de búsqueda agotada en proveedores. Mostrando respaldo local."
                    else ->
                        "Proveedores de búsqueda temporalmente caídos. Mostrando respaldo local."
                }
            }
            sorted.isEmpty() -> "Sin resultados para \"$query\"."
            else -> null
        }

        return PlaceSearchOutcome(
            places = sorted,
            statusMessage = statusMessage,
            isError = bothRemoteFailed || sorted.isEmpty()
        )
    }

    private fun approxDistKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = (lat2 - lat1) * 111.0
        val dLon = (lon2 - lon1) * 111.0 * cos(Math.toRadians((lat1 + lat2) / 2.0))
        return sqrt(dLat * dLat + dLon * dLon)
    }

    fun searchTowns(query: String, context: Context? = null): List<String> {
        val outcome = runBlocking { searchPlacesAsync(query, context) }
        return outcome.places.map { place ->
            if (place.locality.isNotBlank() && place.locality != "Diccionario local") {
                "${place.displayName}, ${place.locality}"
            } else {
                place.displayName
            }
        }
    }

    @Volatile
    private var persistentCacheLoaded = false

    private fun ensureCacheLoaded(context: Context?) {
        if (persistentCacheLoaded || context == null) return
        synchronized(this) {
            if (persistentCacheLoaded) return
            try {
                val prefs = context.applicationContext.getSharedPreferences("ultreia_geocache", Context.MODE_PRIVATE)
                for ((k, v) in prefs.all) {
                    val str = v as? String ?: continue
                    val parts = str.split(",")
                    if (parts.size == 2) {
                        val lat = parts[0].toDoubleOrNull()
                        val lon = parts[1].toDoubleOrNull()
                        if (lat != null && lon != null) {
                            geocodedCache.putIfAbsent(k, Pair(lat, lon))
                        }
                    }
                }
            } catch (_: Exception) {}
            persistentCacheLoaded = true
        }
    }

    fun rememberPlaceCoordinates(name: String, lat: Double, lon: Double, context: Context? = null) {
        val clean = normalizeSearchText(name)
        val rawLower = name.trim().lowercase()
        val pair = Pair(lat, lon)
        if (clean.isNotBlank()) geocodedCache[clean] = pair
        if (rawLower.isNotBlank()) geocodedCache[rawLower] = pair
        if (context != null) {
            try {
                val prefs = context.applicationContext.getSharedPreferences("ultreia_geocache", Context.MODE_PRIVATE)
                prefs.edit().apply {
                    if (clean.isNotBlank()) putString(clean, "$lat,$lon")
                    if (rawLower.isNotBlank()) putString(rawLower, "$lat,$lon")
                }.apply()
            } catch (_: Exception) {}
        }
    }

    /**
     * Sustituye las coincidencias parciales ambiguas por coincidencia exacta o confirmada en caché/Geocoder.
     */
    fun findCoordinates(name: String, context: Context? = null): Pair<Double, Double>? {
        ensureCacheLoaded(context)
        val clean = normalizeSearchText(name)
        if (clean.isBlank()) return null
        if (COORDINATES.containsKey(clean)) return COORDINATES[clean]
        for ((k, v) in COORDINATES) {
            val kNorm = normalizeSearchText(k)
            if (clean == kNorm) return v
        }
        if (geocodedCache.containsKey(clean)) return geocodedCache[clean]
        if (geocodedCache.containsKey(name.trim().lowercase())) return geocodedCache[name.trim().lowercase()]

        val primaryPart = name.substringBefore(",").trim()
        val primaryClean = normalizeSearchText(primaryPart)
        if (primaryClean.isNotBlank() && primaryClean != clean) {
            if (COORDINATES.containsKey(primaryClean)) return COORDINATES[primaryClean]
            if (geocodedCache.containsKey(primaryClean)) return geocodedCache[primaryClean]
        }

        if (context != null) {
            try {
                if (android.location.Geocoder.isPresent()) {
                    val geocoder = android.location.Geocoder(context, Locale.getDefault())
                    @Suppress("DEPRECATION")
                    val list = geocoder.getFromLocationName(name, 1)
                    if (!list.isNullOrEmpty()) {
                        val addr = list[0]
                        rememberPlaceCoordinates(name, addr.latitude, addr.longitude, context)
                        return Pair(addr.latitude, addr.longitude)
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }

    fun findTownsNearPoints(
        points: List<GpxPoint>,
        maxDistKm: Double = 2.5,
        maxCount: Int = 4
    ): List<Pair<String, Pair<Double, Double>>> {
        if (points.isEmpty()) return emptyList()
        val result = mutableListOf<Pair<String, Pair<Double, Double>>>()
        val seenCoords = mutableSetOf<Pair<Double, Double>>()

        val minLat = points.minOf { it.lat } - 0.03
        val maxLat = points.maxOf { it.lat } + 0.03
        val minLon = points.minOf { it.lon } - 0.04
        val maxLon = points.maxOf { it.lon } + 0.04

        val step = maxOf(1, points.size / 80)
        val sampled = points.filterIndexed { index, _ -> index % step == 0 }

        for ((name, coord) in COORDINATES) {
            val cLat = coord.first
            val cLon = coord.second
            if (cLat in minLat..maxLat && cLon in minLon..maxLon) {
                val coordKey = Pair((cLat * 1000).toInt() / 1000.0, (cLon * 1000).toInt() / 1000.0)
                if (seenCoords.contains(coordKey)) continue

                var minDist = Double.MAX_VALUE
                for (pt in sampled) {
                    val dLat = (pt.lat - cLat) * 111.0
                    val dLon = (pt.lon - cLon) * 111.0 * Math.cos(Math.toRadians(cLat))
                    val d = Math.sqrt(dLat * dLat + dLon * dLon)
                    if (d < minDist) {
                        minDist = d
                        if (d <= maxDistKm) break
                    }
                }

                if (minDist <= maxDistKm) {
                    seenCoords.add(coordKey)
                    val formattedName = name.split(" ")
                        .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
                    result.add(Pair(formattedName, coord))
                    if (result.size >= maxCount) break
                }
            }
        }
        return result
    }

    /**
     * Devuelve localidades y ciudades conocidas dentro del rectángulo visible del mapa.
     */
    fun findTownsInBounds(
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        maxCount: Int = 35
    ): List<Pair<String, Pair<Double, Double>>> {
        val result = mutableListOf<Pair<String, Pair<Double, Double>>>()
        val seenCoords = mutableSetOf<Pair<Double, Double>>()
        for ((name, coord) in COORDINATES) {
            val cLat = coord.first
            val cLon = coord.second
            if (cLat in minLat..maxLat && cLon in minLon..maxLon) {
                val coordKey = Pair((cLat * 1000).toInt() / 1000.0, (cLon * 1000).toInt() / 1000.0)
                if (!seenCoords.add(coordKey)) continue
                val formattedName = name.split(" ")
                    .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
                result.add(Pair(formattedName, coord))
                if (result.size >= maxCount) break
            }
        }
        return result
    }
}

/**
 * Capas de mapa disponibles mediante OnlineTileSourceBase
 */
