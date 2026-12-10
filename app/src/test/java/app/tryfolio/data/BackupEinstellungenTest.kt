package app.tryfolio.data

import app.tryfolio.engine.KostenbasisMethode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupEinstellungenTest {

    @Test fun exportUndImportBehaltenSpracheKostenbasisWaehrungUndWiederanlage() {
        val s = Settings(
            language = Lang.EN, kostenbasis = KostenbasisMethode.HIFO.name, waehrung = "USD", divWiederanlage = true,
        )
        val p = (Backup.parse(Backup.export(Account(), s, 1L)) as Backup.Outcome.Ok).payload.settings
        assertEquals(Lang.EN.name, p.language)
        assertEquals(KostenbasisMethode.HIFO.name, p.kostenbasis)
        assertEquals("USD", p.waehrung)
        assertEquals(true, p.divWiederanlage)
    }

    @Test fun aelterDateiOhneDieFelderLaesstSieLeer() {
        val alt = "{\"app\":\"tryfolio\",\"format\":2,\"account\":{\"cash\":5.0},\"settings\":{\"land\":\"AT\"}}"
        val p = (Backup.parse(alt) as Backup.Outcome.Ok).payload.settings
        assertEquals("", p.language)
        assertEquals("", p.kostenbasis)
        assertEquals("", p.waehrung)
        assertNull(p.divWiederanlage)
        assertTrue(runCatching { Lang.valueOf(p.language) }.isFailure)
    }
}
