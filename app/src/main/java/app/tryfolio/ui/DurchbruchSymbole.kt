package app.tryfolio.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Biotech
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CellTower
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.CurrencyBitcoin
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.ElectricCar
import androidx.compose.material.icons.outlined.ElectricalServices
import androidx.compose.material.icons.outlined.Factory
import androidx.compose.material.icons.outlined.Flare
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Hardware
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MonetizationOn
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.MonitorWeight
import androidx.compose.material.icons.outlined.OilBarrel
import androidx.compose.material.icons.outlined.PrecisionManufacturing
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SolarPower
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

// Weisses Liniensymbol je Durchbruchthema (Kennung aus Durchbrueche.THEMEN); unbekannte Themen bekommen die Gluehbirne
internal fun durchbruchSymbol(id: String): ImageVector = when (id) {
    "krebs" -> Icons.Outlined.Biotech
    "genetik" -> Icons.Outlined.Science
    "medizin" -> Icons.Outlined.MedicalServices
    "ki" -> Icons.Outlined.Psychology
    "quanten" -> Icons.Outlined.Hub
    "halbleiter" -> Icons.Outlined.Memory
    "batterie" -> Icons.Outlined.BatteryChargingFull
    "energie" -> Icons.Outlined.Bolt
    "fusion" -> Icons.Outlined.Flare
    "raumfahrt" -> Icons.Outlined.RocketLaunch
    "robotik" -> Icons.Outlined.PrecisionManufacturing
    "materialien" -> Icons.Outlined.Layers
    "klima" -> Icons.Outlined.Eco
    "kommunikation" -> Icons.Outlined.CellTower
    "software" -> Icons.Outlined.Code
    "cyber" -> Icons.Outlined.Security
    "spiele" -> Icons.Outlined.SportsEsports
    "konsum" -> Icons.Outlined.ElectricCar
    "basiskonsum" -> Icons.Outlined.Restaurant
    "abnehmen" -> Icons.Outlined.MonitorWeight
    "medizintechnik" -> Icons.Outlined.MonitorHeart
    "banken" -> Icons.Outlined.AccountBalance
    "versicherungen" -> Icons.Outlined.Shield
    "krypto" -> Icons.Outlined.CurrencyBitcoin
    "oel" -> Icons.Outlined.OilBarrel
    "solar" -> Icons.Outlined.SolarPower
    "wasserstoff" -> Icons.Outlined.WaterDrop
    "versorger" -> Icons.Outlined.ElectricalServices
    "industrie" -> Icons.Outlined.Factory
    "ruestung" -> Icons.Outlined.Flight
    "metalle" -> Icons.Outlined.Hardware
    "goldminen" -> Icons.Outlined.MonetizationOn
    "immobilien" -> Icons.Outlined.Apartment
    else -> Icons.Outlined.Lightbulb
}

// Gedaempfte Farben fuer Balken je Thema: unterscheidbar, aber nicht bunt
internal val DURCHBRUCH_FARBEN = listOf(
    Color(0xFF7E9DB9), Color(0xFF7FAF9F), Color(0xFFA197BC), Color(0xFFC2A47C),
    Color(0xFFB98FA2), Color(0xFF93AD86), Color(0xFF86A9B8), Color(0xFFB8AC80),
)
