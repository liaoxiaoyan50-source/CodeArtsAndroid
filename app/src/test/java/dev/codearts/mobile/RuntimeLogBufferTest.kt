package dev.codearts.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class RuntimeLogBufferTest {
    @Test fun keepsOnlyTheMostRecentLines() {
        val buffer = RuntimeLogBuffer(maxLines = 3)
        buffer.append("step 1")
        buffer.append("step 2")
        buffer.append("step 3")
        buffer.append("step 4")

        assertEquals("step 2\nstep 3\nstep 4", buffer.snapshot())
    }

    @Test fun appendsMultilineProcessOutputInOrder() {
        val buffer = RuntimeLogBuffer(maxLines = 10)
        buffer.append("apt update")
        buffer.append("Get:1 Ubuntu Packages")
        buffer.append("Reading package lists...")

        assertEquals(
            "apt update\nGet:1 Ubuntu Packages\nReading package lists...",
            buffer.snapshot(),
        )
    }

    @Test fun canReplaceBufferWithPreviouslySavedLog() {
        val buffer = RuntimeLogBuffer(maxLines = 3)
        buffer.append("old output")
        buffer.replace("line 1\nline 2\nline 3\nline 4")

        assertEquals("line 2\nline 3\nline 4", buffer.snapshot())
    }
}
