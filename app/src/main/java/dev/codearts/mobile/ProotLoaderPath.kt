package dev.codearts.mobile

import java.io.File

/**
 * PRoot's guest-exec loader must live under Android's APK-extracted nativeLibraryDir.
 * App-writable filesDir/cacheDir are not an equivalent location on targetSdk 29+.
 */
internal object ProotLoaderPath {
    const val FILE_NAME = "libproot-loader.so"

    fun inNativeLibraryDir(nativeLibraryDir: String): File =
        File(nativeLibraryDir, FILE_NAME)
}
