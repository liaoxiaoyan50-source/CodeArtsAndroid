package dev.codearts.mobile

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProotLoaderPathTest {
    @Test fun resolvesLoaderInsideApkExtractedNativeLibraryDirectory() {
        val nativeLibraryDir = File("/data/app/com.example/lib/arm64")
        val loader = ProotLoaderPath.inNativeLibraryDir(nativeLibraryDir.path)

        assertEquals(File(nativeLibraryDir, "libproot-loader.so"), loader)
        assertTrue(loader.path.startsWith(nativeLibraryDir.path + File.separator))
    }
}
