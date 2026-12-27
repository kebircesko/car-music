package al.car.music

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

internal val LocalAppLanguage = staticCompositionLocalOf { "sq" }

private val pluralIds =
    mapOf(
        "%1\$d këngë në pajisje" to (R.plurals.ui_090 to 0),
        "%1\$d këngë offline" to (R.plurals.ui_091 to 0),
        "%1\$d këngë · %2\$d në pajisje" to (R.plurals.ui_092 to 0),
        "%1\$d këngë · %2\$s" to (R.plurals.ui_095 to 0),
        "%1\$d / %2\$d këngë" to (R.plurals.ui_096 to 1),
        "%1\$s nga %2\$s · %3\$d mbeten" to (R.plurals.ui_097 to 2),
    )

private val stringIds =
    mapOf(
        "Hyr përsëri në llogari për sinkronizim" to R.string.ui_128,
        "Ballina" to R.string.ui_001,
        "Tani luhet" to R.string.ui_002,
        "Këngët" to R.string.ui_003,
        "Listat" to R.string.ui_004,
        "Të preferuarat" to R.string.ui_005,
        "Shkarkimet" to R.string.ui_006,
        "Sinkronizimi" to R.string.ui_007,
        "Cilësimet" to R.string.ui_008,
        "Preferuar" to R.string.ui_009,
        "BIBLIOTEKA JOTE" to R.string.ui_010,
        "HAPËSIRA JOTE MUZIKORE" to R.string.ui_011,
        "Për çdo udhëtim." to R.string.ui_012,
        "Hap menynë" to R.string.ui_013,
        "Biblioteka pret muzikën" to R.string.ui_014,
        "Rruga jote.\nMuzika jote." to R.string.ui_015,
        "Merr ritmin me vete." to R.string.ui_016,
        "Lidhe bibliotekën" to R.string.ui_017,
        "Luaj muzikën" to R.string.ui_018,
        "Këngë offline" to R.string.ui_019,
        "Listat e tua" to R.string.ui_020,
        "Vazhdo dëgjimin" to R.string.ui_021,
        "Fresko bibliotekën" to R.string.ui_022,
        "Shkarko këngët e reja nga serveri" to R.string.ui_023,
        "Zgjidh një këngë" to R.string.ui_024,
        "Muzika jote, gjithmonë me ty" to R.string.ui_025,
        "Pauzë" to R.string.ui_026,
        "Luaj" to R.string.ui_027,
        "Kënga tjetër" to R.string.ui_028,
        "Kopertina" to R.string.ui_029,
        "Nga biblioteka në pajisje" to R.string.ui_030,
        "Zgjidh muzikën tënde" to R.string.ui_031,
        "Hape bibliotekën për të filluar" to R.string.ui_032,
        "Renditje rastësore" to R.string.ui_033,
        "Mëparshme" to R.string.ui_034,
        "Tjetra" to R.string.ui_035,
        "Ul zërin" to R.string.ui_036,
        "Rrit zërin" to R.string.ui_037,
        "Zëri" to R.string.ui_038,
        "Kërko titull ose artist…" to R.string.ui_039,
        "Nuk ka këngë për të shfaqur." to R.string.ui_040,
        "Hequr nga serveri · kopja lokale ruhet" to R.string.ui_041,
        "Veprime" to R.string.ui_042,
        "Hiq nga lista" to R.string.ui_043,
        "Fshi kopjen lokale" to R.string.ui_044,
        "Krijo një listë lokale te Listat" to R.string.ui_045,
        "Fshi kopjen lokale?" to R.string.ui_046,
        "Fshi" to R.string.ui_047,
        "Anulo" to R.string.ui_048,
        "← Listat" to R.string.ui_049,
        "Krijo listë" to R.string.ui_050,
        " Fshi listën" to R.string.ui_051,
        "Nga serveri" to R.string.ui_052,
        "Në pajisje" to R.string.ui_053,
        "Krijo një listë dhe shto këngët përmes menysë ⋮ në bibliotekë." to R.string.ui_054,
        "Listë e re" to R.string.ui_055,
        "Emri" to R.string.ui_056,
        "Krijo" to R.string.ui_057,
        "Në pauzë" to R.string.ui_058,
        "Duke shkarkuar" to R.string.ui_059,
        "Në pritje të rrjetit" to R.string.ui_060,
        "Biblioteka është gati" to R.string.ui_061,
        "Gati për sinkronizim" to R.string.ui_062,
        "Vazhdo" to R.string.ui_063,
        "Sinkronizo tani" to R.string.ui_064,
        " Ndalo" to R.string.ui_065,
        "Hapësira në pajisje" to R.string.ui_066,
        "Muzika e ruajtur" to R.string.ui_067,
        "Shkarkime në vazhdim" to R.string.ui_068,
        "Hapësirë e lirë" to R.string.ui_069,
        "Shkarkimet e ndërprera vazhdojnë automatikisht kur rrjeti është i disponueshëm. Këngët e ruajtura luhen edhe pa internet." to
            R.string.ui_070,
        "Këngët e bibliotekës" to R.string.ui_071,
        "Nëse serveri është në laptop, mbaje laptopin ndezur deri në përfundimin e shkarkimit." to
            R.string.ui_072,
        "Hyr me llogarinë e adminpanelit për t'i marrë këngët në pajisje." to R.string.ui_073,
        "Adresa e serverit" to R.string.ui_074,
        "Përdoruesi" to R.string.ui_075,
        "Fjalëkalimi" to R.string.ui_076,
        "Fshih fjalëkalimin" to R.string.ui_077,
        "Shfaq fjalëkalimin" to R.string.ui_078,
        "  Duke u lidhur…" to R.string.ui_079,
        "  Lidhu dhe sinkronizo" to R.string.ui_080,
        "Shkarkim përmes hotspotit" to R.string.ui_081,
        "Lejo edhe rrjetet që Android i shënon me pagesë." to R.string.ui_082,
        "Muzika ruhet në pajisje dhe luhet offline. Çinstalimi ose pastrimi i të dhënave i fshin këngët e shkarkuara." to
            R.string.ui_083,
        "  Dil nga llogaria" to R.string.ui_084,
        "Pamja" to R.string.ui_085,
        "E errët" to R.string.ui_086,
        "E çelët" to R.string.ui_087,
        "Gjuha" to R.string.ui_088,
        "Zgjedhjet ruhen automatikisht." to R.string.ui_089,
        "Shto te %1\$s" to R.string.ui_093,
        "%1\$s do të hiqet nga memorja e pajisjes." to R.string.ui_094,
        "Në pajisje · %1\$s" to R.string.ui_098,
        "%1\$s · %2\$s / %3\$s" to R.string.ui_099,
        "Përsëritje e fikur" to R.string.ui_100,
        "Përsërit këngën" to R.string.ui_101,
        "Përsërit të gjitha" to R.string.ui_102,
        "Luajtja dështoi: %1\$s" to R.string.ui_103,
        "Lidhja me luajtësin dështoi: %1\$s" to R.string.ui_104,
        "Shkarko këngën fillimisht" to R.string.ui_105,
        "Luajtësi po lidhet; provo përsëri" to R.string.ui_106,
        "Konfiguro serverin dhe hyr në llogari te Cilësimet" to R.string.ui_107,
        "Përdor URL bazë HTTPS, p.sh. https://music.example.com" to R.string.ui_108,
        "Lidhja u krye. Po fillon sinkronizimi." to R.string.ui_109,
        "Lidhja dështoi: %1\$s" to R.string.ui_110,
        "Dole nga llogaria. Muzika lokale mbetet e disponueshme." to R.string.ui_111,
        "Listat e serverit ndryshohen në panel" to R.string.ui_112,
        "Shkarkimet e muzikës" to R.string.ui_113,
        "Car Music · Sinkronizim" to R.string.ui_114,
        "Po shkarkohen këngët për përdorim offline" to R.string.ui_115,
        "Manifest bosh" to R.string.ui_116,
        "Nuk ka hapësirë të mjaftueshme" to R.string.ui_117,
        "Sinkronizimi u ndal" to R.string.ui_118,
        "Audio pa kohëzgjatje" to R.string.ui_119,
        "Gabim sinkronizimi" to R.string.ui_120,
        "Skedari lokal është dëmtuar; sinkronizo përsëri" to R.string.ui_121,
        "Unknown artist" to R.string.ui_122,
        "Artist i panjohur" to R.string.ui_123,
        "Në pritje" to R.string.ui_124,
        "Duke shkarkuar këngën" to R.string.ui_125,
        "Gati" to R.string.ui_126,
        "Gabim" to R.string.ui_127,
    )

internal fun localizedContext(context: Context, language: String): Context {
    val configuration = Configuration(context.resources.configuration)
    configuration.setLocale(Locale.forLanguageTag(if (language == "en") "en" else "sq"))
    return context.createConfigurationContext(configuration)
}

private fun renderText(resources: Resources, source: String, arguments: Array<out Any>): String {
    pluralIds[source]?.let { (id, index) ->
        val quantity = (arguments.getOrNull(index) as? Number)?.toInt() ?: 0
        return resources.getQuantityString(id, quantity, *arguments)
    }
    val id = stringIds[source] ?: extraStringIds[source] ?: return source
    return resources.getString(id, *arguments)
}

internal fun localizedText(
    context: Context,
    language: String,
    source: String,
    vararg arguments: Any,
): String = renderText(localizedContext(context, language).resources, source, arguments)

@Composable
internal fun tr(source: String, vararg arguments: Any): String {
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val localized = remember(context, language) { localizedContext(context, language) }
    return renderText(localized.resources, source, arguments)
}

@Composable
internal fun artistName(value: String): String =
    if (value.equals("Unknown artist", ignoreCase = true)) tr("Artist i panjohur") else value

@Composable
internal fun downloadState(value: String): String =
    tr(
        when (value) {
            "pending" -> "Në pritje"
            "downloading" -> "Duke shkarkuar"
            "paused" -> "Në pauzë"
            "ready" -> "Gati"
            "error" -> "Gabim"
            else -> value
        }
    )
