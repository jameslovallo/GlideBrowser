package com.example.adblock

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * Loads the Bypass Paywalls Clean content-script runtime bundled with the app.
 *
 * The upstream scripts (MIT licensed, Copyright (c) 2020 magnolia1234) are kept in assets so the
 * app never executes JavaScript downloaded at update time. Only the declarative rule data is
 * updated from BPC's repositories.
 */
internal object BypassPaywallsScripts {
    private val cache = ConcurrentHashMap<String, String>()

    private val ES_PT_DOMAINS =
        setOf(
            "abcmais.com",
            "clarin.com",
            "cronista.com",
            "elespectador.com",
            "elmercurio.com",
            "eltiempo.com",
            "eltribuno.com",
            "eluniverso.com",
            "exame.com",
            "globo.com",
            "lasegunda.com",
            "latercera.com",
            "milenio.com",
            "nacion.com",
            "revistaoeste.com",
            "semana.com",
            "diariocordoba.com",
            "diariovasco.com",
            "elconfidencial.com",
            "elcorreo.com",
            "elespanol.com",
            "elpais.com",
            "elperiodico.com",
            "elperiodicodearagon.com",
            "elperiodicoextremadura.com",
            "elperiodicomediterraneo.com",
            "emporda.info",
            "expansion.com",
            "larioja.com",
            "lavanguardia.com",
            "levante-emv.com",
            "marca.com",
            "mundodeportivo.com",
            "politicaexterior.com",
        )

    private val DE_DOMAINS =
        setOf(
            "diepresse.com",
            "faz.net",
            "handelsblatt.com",
            "ostdeutscheallgemeine.com",
            "topagrar.com",
        )

    private val CH_ESH_DOMAINS =
        setOf("arcinfo.ch", "lacote.ch", "lenordvaudois.ch", "lenouvelliste.ch")

    private val FR_DOMAINS =
        setOf(
            "aoc.media",
            "bienpublic.com",
            "connaissancedesarts.com",
            "courrierinternational.com",
            "journaldunet.com",
            "la-croix.com",
            "lecho.be",
            "ledauphine.com",
            "legrandcontinent.eu",
            "lejsl.com",
            "lerevenu.com",
            "lesinrocks.com",
            "lesoir.be",
            "letemps.ch",
            "loeildelaphotographie.com",
            "macg.co",
            "parismatch.com",
            "philomag.com",
            "philonomist.com",
            "pourleco.com",
            "reforme.net",
            "science-et-vie.com",
            "sudinfo.be",
            "valeursactuelles.com",
            "dhnet.be",
            "lalibre.be",
            "lavenir.net",
            "moustique.be",
            "monacomatin.mc",
            "nicematin.com",
            "varmatin.com",
        ) + CH_ESH_DOMAINS

    private val IT_DOMAINS =
        setOf(
            "eastwest.eu",
            "ilsole24ore.com",
            "italian.tech",
            "quotidiano.net",
            "tuttosport.com",
        )

    private val NL_DOMAINS =
        setOf(
            "projectcargojournal.com",
            "railfreight.cn",
            "railfreight.com",
            "railtech.com",
        )

    private val PL_DOMAINS =
        setOf(
            "oko.press",
            "parkiet.com",
            "wyborcza.biz",
        )

    /** Mirrors background.js's locale selection for BPC's localized content scripts. */
    fun localeFor(pageUrl: String?): String {
        if (pageUrl.isNullOrBlank()) return "en"
        val host =
            runCatching { java.net.URI(pageUrl).host }.getOrNull()?.lowercase()
                ?.removePrefix("www.")
                .orEmpty()
        if (host.isEmpty()) return "en"
        fun matches(domains: Set<String>): Boolean =
            domains.any { host == it || host.endsWith(".$it") }
        return when {
            host.matches(Regex("""^thelocal\.\w{2}.*""")) -> "en"
            host.endsWith(".ar") ||
                host.endsWith(".br") ||
                host.endsWith(".cl") ||
                host.endsWith(".mx") ||
                host.endsWith(".pe") ||
                host.endsWith(".uy") ||
                matches(ES_PT_DOMAINS) -> "es.pt"
            ((host.endsWith(".de") || host.endsWith(".at") || host.endsWith(".ch")) &&
                !matches(CH_ESH_DOMAINS) &&
                host != "letemps.ch") ||
                matches(DE_DOMAINS) -> "de"
            host.endsWith(".dk") || host.endsWith(".fi") || host.endsWith(".se") -> "fi.se"
            host.endsWith(".es") || host.endsWith(".pt") || host.endsWith(".cat") -> "es.pt"
            host.endsWith(".fr") || matches(FR_DOMAINS) -> "fr"
            host.endsWith(".it") || matches(IT_DOMAINS) -> "it"
            host.endsWith(".nl") || host.endsWith(".be") || matches(NL_DOMAINS) -> "nl"
            host.endsWith(".bg") ||
                host.endsWith(".cz") ||
                host.endsWith(".hr") ||
                host.endsWith(".pl") ||
                host.endsWith(".ua") ||
                matches(PL_DOMAINS) -> "pl"
            else -> "en"
        }
    }

    fun runtime(context: Context, locale: String): String {
        val safeLocale = if (locale in SUPPORTED_LOCALES) locale else "en"
        return cache.getOrPut(safeLocale) {
            val assets = context.applicationContext.assets
            val purify = assets.open("bypass-paywalls/purify.min.js").bufferedReader().use { it.readText() }
            val content = assets.open("bypass-paywalls/contentScript.js").bufferedReader().use { it.readText() }
            val local =
                runCatching {
                        assets
                            .open("bypass-paywalls/cs_local/contentScript_$safeLocale.js")
                            .bufferedReader()
                            .use { it.readText() }
                    }
                    .getOrElse {
                        assets
                            .open("bypass-paywalls/cs_local/contentScript_en.js")
                            .bufferedReader()
                            .use { it.readText() }
                    }
            purify + "\n" + content + "\n" + local
        }
    }

    private val SUPPORTED_LOCALES = setOf("en", "de", "es.pt", "fi.se", "fr", "it", "nl", "pl")
}
