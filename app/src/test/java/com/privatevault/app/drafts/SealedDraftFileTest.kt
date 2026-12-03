package com.privatevault.app.drafts

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SealedDraftFileTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun aDraftIsWrittenReadReplacedAndDeleted() {
        val directory = File(folder.root, "no_backup")
        val file = SealedDraftFile(directory)
        assertNull(file.read())
        file.write(byteArrayOf(1, 2, 3))
        assertArrayEquals(byteArrayOf(1, 2, 3), file.read())
        file.write(byteArrayOf(4, 5))
        assertArrayEquals(byteArrayOf(4, 5), file.read())
        assertFalse(File(directory, "editor-draft.sealed.partial").exists())
        file.delete()
        assertNull(file.read())
        assertTrue(directory.listFiles().isNullOrEmpty())
    }

    @Test fun aFileTooLargeOrEmptyIsNotRead() {
        val file = SealedDraftFile(folder.root)
        assertTrue(runCatching { file.write(ByteArray(DraftCipher.MAX_SEALED_BYTES + 1)) }.isFailure)
        assertNull(file.read())
        File(folder.root, "editor-draft.sealed").writeBytes(ByteArray(0))
        assertNull(file.read())
    }
}
