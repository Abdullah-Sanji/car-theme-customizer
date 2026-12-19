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

    @Test fun concurrentRecordsFromManyThreadsLoseNothing() {
        val log = SafetyLog(File(tmp.root, "safety.json"))
        val threads = (0 until 8).map { t ->
            Thread { for (i in 0 until 2) log.record(SafetyEvent(EventKind.CRASH, (t * 10 + i).toLong())) }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        val got = log.events().map { it.atMillis }.toSet()
        val want = (0 until 8).flatMap { t -> (0 until 2).map { i -> (t * 10 + i).toLong() } }.toSet()
        assertEquals(16, log.events().size)
        assertEquals(want, got)
    }

    @Test fun failedWriteLeavesNoTempFile() {
        val dir = tmp.newFolder("d")
        // target is a non-empty directory, so the final move fails
        val target = File(dir, "safety.json").apply { mkdirs() }
        File(target, "child").writeText("x")
        SafetyLog(target).record(SafetyEvent(EventKind.CRASH, 1))
        assertEquals(emptyList<String>(), dir.list()!!.filter { it.endsWith(".tmp") })
    }
}
