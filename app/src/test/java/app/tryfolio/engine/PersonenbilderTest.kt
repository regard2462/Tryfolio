package app.tryfolio.engine

import app.tryfolio.market.Personenbilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Assignment of profile pictures: constituency before state, first name in use, unique last name.
class PersonenbilderTest {

    private val b = Personenbilder(
        kongressFoto = "copytrading/kongress/{id}.jpg",
        haus = mapOf("XY03|muster" to "M000003", "XY|muster" to "M000003", "XY07|beispiel" to "B000007", "XY|beispiel" to "B000007"),
        senat = mapOf("probe|thomas" to "P000001", "probe|tom" to "P000001", "probe" to "P000001"),
        personen = mapOf("anleger" to Personenbilder.Foto(url = "https://bilder.example/a.jpg", autor = "Jemand", lizenz = "CC BY 2.0"), "leer" to Personenbilder.Foto()),
    )

    @Test fun representativesByDistrictAndLastName() {
        assertEquals("asset:copytrading/kongress/M000003.jpg", b.houseOf("Muster", "XY03")?.adresse)
        assertEquals("asset:copytrading/kongress/M000003.jpg", b.houseOf("Müster", "XY")?.adresse)
        assertEquals("asset:copytrading/kongress/B000007.jpg", b.houseOf("Beispiel", "XY7")?.adresse)
        assertNull(b.houseOf("Muster", "ZZ03"))
    }

    @Test fun senatorsAndPeople() {
        assertEquals("asset:copytrading/kongress/P000001.jpg", b.senator("Probe", "Tom H")?.adresse)
        assertEquals("asset:copytrading/kongress/P000001.jpg", b.senator("Probe", "Unbekannt")?.adresse)
        assertEquals("CC BY 2.0", b.personOf("anleger")?.lizenz)
        assertNull(b.personOf("leer"))
        assertEquals(true, b.houseOf("Muster", "XY03")?.kongress)
    }

    @Test fun bundledPhotosTakePrecedence() {
        val m = Personenbilder(personen = mapOf("anleger" to Personenbilder.Foto(url = "https://bilder.example/a.jpg", lokal = "copytrading/bilder/anleger.jpg", lizenz = "CC0")))
        assertEquals("asset:copytrading/bilder/anleger.jpg", m.personOf("anleger")?.adresse)
        assertEquals("https://bilder.example/a.jpg", b.personOf("anleger")?.adresse)
    }
}
