package app.word.core.data.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream

class BackupPackerTest {
    @Test fun roundTripsText() {
        val json = """{"format":"word-backup","notes":[{"title":"Jesus wept — “quote” 🙏"}]}"""
        assertEquals(json, BackupPacker.unpack(BackupPacker.pack(json).chunks))
    }

    @Test fun roundTripsEmptyAndTiny() {
        assertEquals("", BackupPacker.unpack(BackupPacker.pack("").chunks))
        assertEquals("{}", BackupPacker.unpack(BackupPacker.pack("{}").chunks))
    }

    @Test fun repetitiveJsonShrinksALot() {
        val json = (1..20_000).joinToString(",") { """{"start":$it,"end":${it + 60},"kind":"READ","seconds":60}""" }
        val packed = BackupPacker.pack(json)
        assertTrue("${packed.packedBytes} of ${packed.rawBytes}", packed.packedBytes < packed.rawBytes / 4)
        assertEquals(json, BackupPacker.unpack(packed.chunks))
    }

    @Test fun largeDataIsSplitIntoPiecesThatFitADocument() {
        // Random text does not compress, so this really does need several pieces.
        val rnd = java.util.Random(11)
        val json = buildString { repeat(1_500_000) { append(('a' + rnd.nextInt(26))) } }
        val packed = BackupPacker.pack(json)
        assertTrue("several pieces, got ${packed.chunks.size}", packed.chunks.size >= 2)
        assertTrue(packed.chunks.all { it.length <= BackupPacker.CHUNK_CHARS })
        assertEquals(json, BackupPacker.unpack(packed.chunks))
    }

    @Test fun missingOrDamagedPiecesAreRefusedNotGuessed() {
        assertNull(BackupPacker.unpack(emptyList()))
        assertNull(BackupPacker.unpack(listOf("not base64 !!")))
        assertNull(BackupPacker.unpack(listOf(Base64.getEncoder().encodeToString("plain text, not gzip".toByteArray()))))
        val good = BackupPacker.pack("""{"a":1}""").chunks
        assertNull("a piece missing from the end", BackupPacker.unpack(listOf(good[0].dropLast(12))))
    }

    @Test fun aSmallUploadThatInflatesHugelyIsRefused() {
        val bomb = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(ByteArray(80 * 1024 * 1024)) } }.toByteArray()
        val chunks = Base64.getEncoder().encodeToString(bomb).chunked(BackupPacker.CHUNK_CHARS)
        assertNull(BackupPacker.unpack(chunks))
    }

    @Test fun automaticBackupIsDueOnlyWhenWantedAndADayOld() {
        val day = BackupSchedule.INTERVAL_MS
        assertTrue(BackupSchedule.isDue(enabled = true, lastBackupAt = 0, now = day))
        assertTrue("never backed up", BackupSchedule.isDue(true, 0, 1_000_000_000_000L))
        assertEquals(false, BackupSchedule.isDue(true, lastBackupAt = 1_000, now = 1_000 + day - 1))
        assertTrue(BackupSchedule.isDue(true, 1_000, 1_000 + day))
        assertEquals("turned off", false, BackupSchedule.isDue(false, 0, 10 * day))
    }
}
