package app.songhome.launcher.safety

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SafetyLogTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun recordAndRead() {
        val log = SafetyLog(File(tmp.root, "safety.json"))
        log.record(SafetyEvent(EventKind.FREEZE, 5))
        assertEquals(listOf(SafetyEvent(EventKind.FREEZE, 5)), log.events())
    }

    @Test fun keepsLast20() {
        val log = SafetyLog(File(tmp.root, "safety.json"))
        for (i in 1..25) log.record(SafetyEvent(EventKind.CRASH, i.toLong()))
        val ev = log.events()
        assertEquals(20, ev.size)
        assertEquals(6L, ev.first().atMillis)
        assertEquals(25L, ev.last().atMillis)
    }

    @Test fun corruptFileIsEmpty() {
        val f = File(tmp.root, "safety.json").apply { writeText("{not json") }
        assertEquals(emptyList<SafetyEvent>(), SafetyLog(f).events())
    }

    @Test fun recordOverCorruptFileRecovers() {
        val f = File(tmp.root, "safety.json").apply { writeText("garbage") }
        val log = SafetyLog(f)
        log.record(SafetyEvent(EventKind.CRASH, 1))
        assertEquals(1, log.events().size)
    }

    @Test fun clearEmpties() {
        val log = SafetyLog(File(tmp.root, "safety.json"))
        log.record(SafetyEvent(EventKind.CRASH, 1))
        log.clear()
        assertTrue(log.events().isEmpty())
        log.clear() // idempotent
    }

    @Test fun recordIntoUnwritableDirDoesNotThrow() {
        val blocker = File(tmp.root, "blocker").apply { writeText("x") }
        // parent "directory" is a regular file, so mkdirs/write must fail
        val log = SafetyLog(File(blocker, "safety.json"))
        log.record(SafetyEvent(EventKind.CRASH, 1))
        assertTrue(log.events().isEmpty())
    }
}
