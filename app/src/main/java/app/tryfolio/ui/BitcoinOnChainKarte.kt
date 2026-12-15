package app.tryfolio.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.tryfolio.data.Lang
import app.tryfolio.i18n.I18n
import app.tryfolio.market.MempoolSpaceApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Bitcoin-On-Chain-Kennzahlen ueber die offene mempool.space API (Gebuehren, Mempool-Auslastung, Hashrate und
// Schwierigkeit). Erscheint auf der Bitcoin-Seite im Krypto-Hintergrund sowie im Bereich Krypto entdecken.
internal val MEMPOOL_QUELLE = QuelleLink(MempoolSpaceApi.QUELLE_NAME, MempoolSpaceApi.QUELLE_URL)

private fun btcText(de: String, en: String): String = if (I18n.lang == Lang.DE) de else en

private fun bitcoinOnChainModell(d: MempoolSpaceApi.BitcoinOnChain, gross: Boolean): ListenModell? {
    if (!d.vorhanden) return null
    val kernTeile = buildList {
        d.gebuehren?.let { g ->
            add(KernTeil(btcText("Schnell ${g.fastestFee} sat/vB", "Fast ${g.fastestFee} sat/vB")))
        }
        d.mining?.hashrateEhs?.let { h ->
            add(KernTeil("${Fmt.num(h, 0)} EH/s"))
        }
        if (isEmpty()) {
            d.mempool?.let { m ->
                add(KernTeil(btcText("${Fmt.num(m.count.toDouble(), 0)} Transaktionen", "${Fmt.num(m.count.toDouble(), 0)} transactions")))
            }
        }
    }
    val unten = d.mempool?.let { m ->
        KernTeil(btcText("Mempool ${Fmt.num(m.vsizeMb, 1)} vMB", "Mempool ${Fmt.num(m.vsizeMb, 1)} vMB"))
    }
    val zeilen = buildList {
        d.gebuehren?.let { g ->
            add(ZeilenDaten("fee-fast") {
                KeyValueRow(
                    btcText("Gebühr schnell (nächster Block)", "Fee fastest (next block)"),
                    "${g.fastestFee} sat/vB",
                )
            })
            add(ZeilenDaten("fee-half") {
                KeyValueRow(
                    btcText("Gebühr ca. 30 Min.", "Fee approx. 30 min"),
                    "${g.halfHourFee} sat/vB",
                )
            })
            add(ZeilenDaten("fee-hour") {
                KeyValueRow(
                    btcText("Gebühr ca. 60 Min.", "Fee approx. 60 min"),
                    "${g.hourFee} sat/vB",
                )
            })
            add(ZeilenDaten("fee-min") {
                KeyValueRow(
                    btcText("Mindestgebühr", "Minimum fee"),
                    "${g.minimumFee} sat/vB",
                )
            })
        }
        d.mempool?.let { m ->
            add(ZeilenDaten("mp-count") {
                KeyValueRow(
                    btcText("Unbestätigte Transaktionen", "Unconfirmed transactions"),
                    Fmt.num(m.count.toDouble(), 0),
                )
            })
            add(ZeilenDaten("mp-vsize") {
                KeyValueRow(
                    btcText("Mempool-Größe", "Mempool size"),
                    "${Fmt.num(m.vsizeMb, 1)} vMB",
                )
            })
            add(ZeilenDaten("mp-fees") {
                KeyValueRow(
                    btcText("Gebühren im Mempool", "Fees in mempool"),
                    "${Fmt.num(m.totalFeeBtc, 2)} BTC",
                )
            })
        }
        d.mining?.let { m ->
            m.hashrateEhs?.let { h ->
                add(ZeilenDaten("mine-hash") {
                    KeyValueRow(
                        btcText("Hashrate (Netzwerk)", "Network hashrate"),
                        "${Fmt.num(h, 1)} EH/s",
                    )
                })
            }
            m.difficultyTrillion?.let { diffT ->
                add(ZeilenDaten("mine-diff") {
                    KeyValueRow(
                        btcText("Schwierigkeit (Difficulty)", "Mining difficulty"),
                        "${Fmt.num(diffT, 2)} T",
                    )
                })
            }
        }
        add(ZeilenDaten("quelle") {
            KeyValueRow(
                btcText("Quelle", "Source"),
                MempoolSpaceApi.QUELLE_NAME,
            )
        })
    }
    return ListenModell(
        titel = btcText("Bitcoin On-Chain", "Bitcoin on-chain"),
        gross = gross,
        kern = KernZeile(kernTeile, unten),
        zeilen = zeilen,
        immerZu = true,
        info = btcText(
            "On-Chain-Daten des Bitcoin-Netzwerks von mempool.space.\n" +
                "• Gebühren in sat/vB zeigen, was für eine schnelle Bestätigung im nächsten Block gezahlt wird.\n" +
                "• Der Mempool enthält alle unbestätigten Transaktionen samt Größe in virtuellen Megabyte (vMB).\n" +
                "• Hashrate (EH/s) und Schwierigkeit (Difficulty) zeigen die Rechenleistung und Absicherung des Netzwerks.",
            "On-chain data of the Bitcoin network from mempool.space.\n" +
                "• Fees in sat/vB show the rate needed for fast confirmation in the next block.\n" +
                "• The mempool holds all unconfirmed transactions and their size in virtual megabytes (vMB).\n" +
                "• Hashrate (EH/s) and difficulty indicate the computing power securing the network.",
        ),
    )
}

// Auf der Bitcoin-Wertpapierseite im Abschnitt Hintergrund.
@Composable
internal fun BitcoinOnChainKarte(symbol: String, merker: SeitenMerker?) {
    if (!MempoolSpaceApi.istBitcoin(symbol)) return
    var daten by gemerkt<MempoolSpaceApi.BitcoinOnChain?>(merker, "kybtc/$symbol/daten") { null }
    var geladen by gemerkt(merker, "kybtc/$symbol/geladen") { false }
    LaunchedEffect(symbol) {
        if (geladen) return@LaunchedEffect
        daten = withContext(Dispatchers.IO) { MempoolSpaceApi.laden() }
        geladen = true
    }
    val d = daten
    if (d != null && d.vorhanden) QuellenMelden(MEMPOOL_QUELLE)
    val modell = remember(d, I18n.lang) { d?.let { bitcoinOnChainModell(it, gross = true) } }
    ModellAusgabe(merker, "kybtc", modell)
}

// Im Bereich Krypto entdecken neben Stablecoins und TVL.
@Composable
internal fun BitcoinOnChainMarktKarte(daten: MempoolSpaceApi.BitcoinOnChain) {
    val modell = remember(daten, I18n.lang) { bitcoinOnChainModell(daten, gross = false) }
    ModellSpalte(modell, "kybtc")
}
