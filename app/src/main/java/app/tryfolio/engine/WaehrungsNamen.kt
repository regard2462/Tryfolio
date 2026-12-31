package app.tryfolio.engine

// Names of the national currencies according to ISO 4217 (code, German and English name), for all codes of the table
// LaenderMarkt.WAEHRUNG. The profile thus names the same currency as the tile in the country header.
object WaehrungsNamen {
    private const val TABELLE = """AED Dirham der Emirate|UAE dirham
AFN Afghani|Afghan afghani
ALL Albanischer Lek|Albanian lek
AMD Armenischer Dram|Armenian dram
ANG Antillen-Gulden|Netherlands Antillean guilder
AOA Angolanischer Kwanza|Angolan kwanza
ARS Argentinischer Peso|Argentine peso
AUD Australischer Dollar|Australian dollar
AWG Aruba-Florin|Aruban florin
AZN Aserbaidschan-Manat|Azerbaijani manat
BAM Konvertible Mark|Bosnia-Herzegovina convertible mark
BBD Barbados-Dollar|Barbadian dollar
BDT Bangladesch-Taka|Bangladeshi taka
BHD Bahrain-Dinar|Bahraini dinar
BIF Burundi-Franc|Burundian franc
BMD Bermuda-Dollar|Bermudian dollar
BND Brunei-Dollar|Brunei dollar
BOB Boliviano|Bolivian boliviano
BRL Brasilianischer Real|Brazilian real
BSD Bahama-Dollar|Bahamian dollar
BTN Ngultrum|Bhutanese ngultrum
BWP Pula|Botswana pula
BYN Belarussischer Rubel|Belarusian ruble
BZD Belize-Dollar|Belize dollar
CAD Kanadischer Dollar|Canadian dollar
CDF Kongo-Franc|Congolese franc
CHF Schweizer Franken|Swiss franc
CLP Chilenischer Peso|Chilean peso
CNY Renminbi Yuan|Chinese yuan
COP Kolumbianischer Peso|Colombian peso
CRC Costa-Rica-Colón|Costa Rican colón
CUP Kubanischer Peso|Cuban peso
CVE Kap-Verde-Escudo|Cape Verdean escudo
CZK Tschechische Krone|Czech koruna
DJF Dschibuti-Franc|Djiboutian franc
DKK Dänische Krone|Danish krone
DOP Dominikanischer Peso|Dominican peso
DZD Algerischer Dinar|Algerian dinar
EGP Ägyptisches Pfund|Egyptian pound
ERN Nakfa|Eritrean nakfa
ETB Birr|Ethiopian birr
EUR Euro|euro
FJD Fidschi-Dollar|Fijian dollar
FKP Falkland-Pfund|Falkland Islands pound
GBP Britisches Pfund|British pound
GEL Georgischer Lari|Georgian lari
GHS Ghanaischer Cedi|Ghanaian cedi
GIP Gibraltar-Pfund|Gibraltar pound
GMD Dalasi|Gambian dalasi
GNF Guinea-Franc|Guinean franc
GTQ Quetzal|Guatemalan quetzal
GYD Guyana-Dollar|Guyanese dollar
HKD Hongkong-Dollar|Hong Kong dollar
HNL Lempira|Honduran lempira
HTG Gourde|Haitian gourde
HUF Ungarischer Forint|Hungarian forint
IDR Indonesische Rupiah|Indonesian rupiah
ILS Israelischer Schekel|Israeli shekel
INR Indische Rupie|Indian rupee
IQD Irakischer Dinar|Iraqi dinar
IRR Iranischer Rial|Iranian rial
ISK Isländische Krone|Icelandic króna
JMD Jamaika-Dollar|Jamaican dollar
JOD Jordanischer Dinar|Jordanian dinar
JPY Japanischer Yen|Japanese yen
KES Kenia-Schilling|Kenyan shilling
KGS Kirgisischer Som|Kyrgyzstani som
KHR Kambodschanischer Riel|Cambodian riel
KMF Komoren-Franc|Comorian franc
KPW Nordkoreanischer Won|North Korean won
KRW Südkoreanischer Won|South Korean won
KWD Kuwait-Dinar|Kuwaiti dinar
KYD Kaiman-Dollar|Cayman Islands dollar
KZT Kasachischer Tenge|Kazakhstani tenge
LAK Laotischer Kip|Lao kip
LBP Libanesisches Pfund|Lebanese pound
LKR Sri-Lanka-Rupie|Sri Lankan rupee
LRD Liberianischer Dollar|Liberian dollar
LSL Loti|Lesotho loti
LYD Libyscher Dinar|Libyan dinar
MAD Marokkanischer Dirham|Moroccan dirham
MDL Moldau-Leu|Moldovan leu
MGA Ariary|Malagasy ariary
MKD Mazedonischer Denar|Macedonian denar
MMK Kyat|Myanmar kyat
MNT Tögrög|Mongolian tögrög
MOP Pataca|Macanese pataca
MRU Ouguiya|Mauritanian ouguiya
MUR Mauritius-Rupie|Mauritian rupee
MVR Rufiyaa|Maldivian rufiyaa
MWK Malawi-Kwacha|Malawian kwacha
MXN Mexikanischer Peso|Mexican peso
MYR Ringgit|Malaysian ringgit
MZN Metical|Mozambican metical
NAD Namibia-Dollar|Namibian dollar
NGN Naira|Nigerian naira
NIO Córdoba|Nicaraguan córdoba
NOK Norwegische Krone|Norwegian krone
NPR Nepalesische Rupie|Nepalese rupee
NZD Neuseeland-Dollar|New Zealand dollar
OMR Omanischer Rial|Omani rial
PEN Sol|Peruvian sol
PGK Kina|Papua New Guinean kina
PHP Philippinischer Peso|Philippine peso
PKR Pakistanische Rupie|Pakistani rupee
PLN Polnischer Złoty|Polish złoty
PYG Guaraní|Paraguayan guaraní
QAR Katar-Riyal|Qatari riyal
RON Rumänischer Leu|Romanian leu
RSD Serbischer Dinar|Serbian dinar
RUB Russischer Rubel|Russian ruble
RWF Ruanda-Franc|Rwandan franc
SAR Saudi-Riyal|Saudi riyal
SBD Salomonen-Dollar|Solomon Islands dollar
SCR Seychellen-Rupie|Seychellois rupee
SDG Sudanesisches Pfund|Sudanese pound
SEK Schwedische Krone|Swedish krona
SGD Singapur-Dollar|Singapore dollar
SHP St.-Helena-Pfund|Saint Helena pound
SLE Leone|Sierra Leonean leone
SOS Somalia-Schilling|Somali shilling
SRD Suriname-Dollar|Surinamese dollar
SSP Südsudanesisches Pfund|South Sudanese pound
STN Dobra|São Tomé and Príncipe dobra
SYP Syrisches Pfund|Syrian pound
SZL Lilangeni|Swazi lilangeni
THB Baht|Thai baht
TJS Somoni|Tajikistani somoni
TMT Turkmenistan-Manat|Turkmenistani manat
TND Tunesischer Dinar|Tunisian dinar
TOP Paʻanga|Tongan paʻanga
TRY Türkische Lira|Turkish lira
TTD Trinidad-und-Tobago-Dollar|Trinidad and Tobago dollar
TWD Neuer Taiwan-Dollar|New Taiwan dollar
TZS Tansania-Schilling|Tanzanian shilling
UAH Hrywnja|Ukrainian hryvnia
UGX Uganda-Schilling|Ugandan shilling
USD US-Dollar|US dollar
UYU Uruguayischer Peso|Uruguayan peso
UZS Usbekischer Som|Uzbekistani som
VES Bolívar Soberano|Venezuelan bolívar
VND Dong|Vietnamese dong
VUV Vatu|Vanuatu vatu
WST Tala|Samoan tala
XAF Zentralafrikanischer CFA-Franc|Central African CFA franc
XCD Ostkaribischer Dollar|East Caribbean dollar
XOF Westafrikanischer CFA-Franc|West African CFA franc
XPF CFP-Franc|CFP franc
YER Jemen-Rial|Yemeni rial
ZAR Südafrikanischer Rand|South African rand
ZMW Sambia-Kwacha|Zambian kwacha
ZWG Simbabwe-Gold|Zimbabwe Gold"""

    private val NAMEN: Map<String, Pair<String, String>> = TABELLE.lines().mapNotNull { z ->
        val code = z.substringBefore(' ')
        val rest = z.substringAfter(' ', "")
        if (code.length != 3 || '|' !in rest) null else code to (rest.substringBefore('|') to rest.substringAfter('|'))
    }.toMap()

    val codes: Set<String> get() = NAMEN.keys

    // Name of the currency of a country; null if the code is unknown
    fun name(code: String, deutsch: Boolean): String? = NAMEN[code]?.let { if (deutsch) it.first else it.second }

    // Display in the profile: "Namibia-Dollar (NAD)"; without a table entry the name from the source remains
    fun displayOf(a2: String, quelle: String?, deutsch: Boolean): String? {
        val code = LaenderMarkt.currencyCodeFor(a2) ?: return quelle
        val n = name(code, deutsch) ?: return quelle
        return if (code == "EUR") n else "$n ($code)"
    }
}
