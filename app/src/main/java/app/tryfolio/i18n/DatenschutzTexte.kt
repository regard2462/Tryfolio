package app.tryfolio.i18n

// Texte der Datenschutzseite (ui/DatenschutzScreen.kt). Ein Schluessel je Text, Absaetze eines Textes mit | getrennt.
internal object DatenschutzTexte {

    fun text(deutsch: Boolean, key: String): String = (if (deutsch) DE else EN)[key] ?: ""

    fun schluessel(deutsch: Boolean): Set<String> = (if (deutsch) DE else EN).keys

    // Abschnitte in Reihenfolge der Seite
    val ABSCHNITTE = listOf("geraet", "abrufe", "personen", "recht")

    private val DE = mapOf(
        "titel" to "Datenschutz",
        "kern" to "Keine Konten, keine eigenen Server, keine Analyse, keine Werbung. Deine Daten bleiben auf dem Gerät.",

        "geraet.t" to "Auf dem Gerät",
        "geraet.k" to "Depot, Einstellungen und Schlüssel",
        "geraet.b" to "Depot und Einstellungen liegen nur auf dem Gerät.|Schlüssel und Passwörter sind verschlüsselt im Tresor des Geräts gespeichert.|Die App erhebt keine Nutzungsdaten.|Löschen: Alles, was die App lokal speichert, entfernst du über die Geräteeinstellungen (App-Speicher löschen) oder durch Deinstallieren. Positionen, Orders, Sparpläne, Kursalarme und Buchungen löscht „Depot zurücksetzen“ in der App.",

        "abrufe.t" to "Abrufe",
        "abrufe.k" to "Direkt vom Gerät an die Dienste",
        "abrufe.b" to "Dein Gerät lädt Kurse, Nachrichten und Daten direkt bei den jeweiligen Diensten, die dabei deine IP-Adresse sehen.|Quellen mit inoffizieller Schnittstelle (Yahoo Finance und weitere) bleiben aus, bis du sie einschaltest und den Hinweis bestätigst.|Wertpapier-Logos lädt das Gerät von Wikimedia Commons, Quellen-Symbole in der Nachrichtenliste von den jeweiligen Verlagsdomains (ausgenommen Quellen ohne Logo wie derStandard.at, SPIEGEL und FAZ).|Beim Broker-PDF-Import liest die App die Dateien lokal auf dem Gerät. Nur wenn eine WKN oder ISIN im Katalog fehlt, kann die App zur Zuordnung OpenFIGI und aktivierte Kursquellen abfragen.|Einmal täglich fragt die App bei GitHub nach einer neuen Version (abschaltbar unter Mitteilungen).|Der Erklärassistent sendet nur die Zahlen der offenen Seite ohne dein Depot an den KI-Anbieter, den du selbst einrichtest. Geladene Berichtsteile der Firma gehen als Ausschnitte mit.",
        "abrufe.link" to "Alle Dienste unter Datenquellen",

        "personen.t" to "Personendaten",
        "personen.k" to "Gesetzliche Pflichtmeldungen und Quellen",
        "personen.b" to "Insidermeldungen von Führungskräften lädt das Gerät direkt bei den Behörden und speichert sie nur lokal. Namen aus Insidermeldungen liefert die App nicht mit. Quellen: SEC (EDGAR), BaFin, Finansinspektionen (Schweden), AMF (Frankreich), AFM (Niederlande), SIX Exchange Regulation (Schweiz) und weitere Aufsichtsbehörden und Börsen|Leerverkaufspositionen stammen von AMF und Finansinspektionen, Investorenbestände (13F) von der SEC|Vermögens- und Wertpapiermeldungen von US-Abgeordneten, Senatoren und Regierungsmitgliedern liegen der App bei. Quellen: Clerk of the House, Senate eFD, Office of Government Ethics. Porträts: U.S. Government Publishing Office und Wikimedia Commons|Gezeigt werden Name, Funktion und Geschäft, keine Anschriften|Angehörige von Führungskräften erscheinen ohne Namen als „Nahestehende Person“, die App speichert sie nur unter einer Kennung ohne Rückschluss auf den Namen (zufälliges Salz, nur auf dem Gerät)|Speicherdauer: Abgerufene Meldungen bleiben lokal, bis du die App-Daten löschst. Die mitgelieferten Meldungen werden mit jeder neuen Version der App ersetzt|Zweck: öffentlich gemeldete Geschäfte nachvollziehen|Rechtsgrundlage: berechtigtes Interesse, Art. 6 Abs. 1 lit. f DSGVO",

        "recht.t" to "Widerspruch und Löschung",
        "recht.k" to "Über ein Issue im öffentlichen Repository",
        "recht.b" to "Verantwortlich: regard2462 (GitHub).|Auskunft, Berichtigung, Widerspruch oder Löschung einer Angabe beantragst du über ein Issue im öffentlichen Repository. Eine E-Mail oder ein Name ist nicht nötig.|Du kannst dich außerdem bei einer Datenschutzaufsichtsbehörde beschweren.",
        "recht.link" to "Issue im Repository öffnen",
    )

    private val EN = mapOf(
        "titel" to "Privacy",
        "kern" to "No accounts, no servers of its own, no analytics, no advertising. Your data stays on the device.",

        "geraet.t" to "On the device",
        "geraet.k" to "Portfolio, settings and keys",
        "geraet.b" to "Portfolio and settings are stored on the device only.|Keys and passwords are stored encrypted in the keystore of the device.|The app collects no usage data.|Deleting: Everything the app stores locally is removed through the device settings (clear app storage) or by uninstalling. “Reset portfolio” in the app deletes positions, orders, savings plans, price alerts and bookings.",

        "abrufe.t" to "Requests",
        "abrufe.k" to "From the device straight to the services",
        "abrufe.b" to "The device fetches prices, news and data directly from the respective services, which see your IP address.|Sources with an unofficial interface (Yahoo Finance and others) are off until you switch them on and confirm the notice.|Security logos are loaded from Wikimedia Commons, and publisher icons in the news list from the respective publisher domains (excluding sources without logos such as derStandard.at, SPIEGEL and FAZ).|When importing broker PDFs, the app reads the files locally on the device. Only if a WKN or ISIN is missing from the catalogue can the app query OpenFIGI and enabled price sources to match it.|Once a day the app asks GitHub for a new version. You can switch this off under Notifications.|The explain assistant sends the figures of the open page, without your portfolio, to the provider you set up yourself. Loaded report parts of the company go along as excerpts.",
        "abrufe.link" to "All services under Data sources",

        "personen.t" to "Personal data",
        "personen.k" to "Statutory filings and sources",
        "personen.b" to "Insider reports of managers are loaded by the device directly from the authorities and stored only locally. The app ships no names from insider reports. Sources: SEC (EDGAR), BaFin, Finansinspektionen (Sweden), AMF (France), AFM (Netherlands), SIX Exchange Regulation (Switzerland) and further regulators and exchanges|Short positions come from AMF and Finansinspektionen, investor holdings (13F) from the SEC|Financial and securities disclosures of US representatives, senators and members of the administration are included with the app. Sources: Clerk of the House, Senate eFD, Office of Government Ethics. Portraits: U.S. Government Publishing Office and Wikimedia Commons|Shown are name, role and transaction, no addresses|Relatives of managers appear without a name as “Closely associated person”, the app keeps them only under an identifier that does not reveal the name (random salt, on the device only)|Retention: Fetched reports stay on the device until you clear the app data. The included filings are replaced with every new version of the app|Purpose: following publicly reported transactions|Legal basis: legitimate interest, Art. 6(1)(f) GDPR",

        "recht.t" to "Objection and erasure",
        "recht.k" to "Through an issue in the public repository",
        "recht.b" to "Controller: regard2462 (GitHub).|To request access, correction, objection or erasure of an entry, open an issue in the public repository. No email or name is needed.|You can also lodge a complaint with a data protection authority.",
        "recht.link" to "Open an issue in the repository",
    )
}
