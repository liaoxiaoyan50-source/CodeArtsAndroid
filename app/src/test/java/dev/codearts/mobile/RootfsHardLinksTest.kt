package dev.codearts.mobile

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class RootfsHardLinksTest {
    @Test fun materializesTarHardLinkAsAnIndependentFileCopy() {
        val root = Files.createTempDirectory("ubuntu-hardlink-test").toFile()
        try {
            val source = File(root, "usr/bin/perl").apply {
                parentFile!!.mkdirs()
                writeText("perl executable payload")
                setExecutable(true, false)
            }
            val destination = File(root, "usr/bin/perl5.38.2")

            RootfsHardLinks.materialize(root, listOf(destination to "usr/bin/perl"))

            assertEquals(source.readText(), destination.readText())
            assertFalse("Android extraction must not depend on hard-link support",
                Files.isSameFile(source.toPath(), destination.toPath()))
            assertEquals(source.canExecute(), destination.canExecute())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun resolvesHardLinksWhoseTargetAppearsLaterInArchive() {
        val root = Files.createTempDirectory("ubuntu-hardlink-chain").toFile()
        try {
            val finalFile = File(root, "usr/bin/perl").apply {
                parentFile!!.mkdirs()
                writeText("payload")
            }
            val first = File(root, "usr/bin/perl5.38.2")
            val second = File(root, "usr/bin/perl-current")

            RootfsHardLinks.materialize(
                root,
                listOf(first to "usr/bin/perl-current", second to "usr/bin/perl"),
            )

            assertEquals(finalFile.readText(), first.readText())
            assertEquals(finalFile.readText(), second.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun rejectsHardLinkTargetsOutsideRootfs() {
        val root = Files.createTempDirectory("ubuntu-hardlink-escape").toFile()
        try {
            val link = File(root, "usr/bin/escape")
            assertThrows(IllegalArgumentException::class.java) {
                RootfsHardLinks.materialize(root, listOf(link to "../../outside"))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun reportsUnresolvedHardLinkTargets() {
        val root = Files.createTempDirectory("ubuntu-hardlink-missing").toFile()
        try {
            val link = File(root, "usr/bin/missing")
            assertThrows(IllegalArgumentException::class.java) {
                RootfsHardLinks.materialize(root, listOf(link to "usr/bin/not-present"))
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
