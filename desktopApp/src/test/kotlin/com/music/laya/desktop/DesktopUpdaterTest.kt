package com.music.laya.desktop

import java.nio.ByteBuffer
import java.nio.file.Files
import java.util.concurrent.Flow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopUpdaterTest {

    private val hash = "a".repeat(64)
    private val sums = """
        ${"b".repeat(64)}  Laya-1.8.3-macos-arm64.zip
        $hash  Laya-1.8.3-windows-x64.msi
        ${"C".repeat(64)} *Laya-1.8.3-linux-x86_64.AppImage
    """.trimIndent()

    @Test
    fun cleanupOnlyRemovesInstalledAndOlderUpdateFiles() {
        val directory = Files.createTempDirectory("laya-updater").toFile()
        try {
            val obsolete = listOf(
                "Laya-1.8.3-macos-arm64.zip",
                "Laya-1.9.9-windows-x64.msi.part",
                "Laya-1.10.0-linux-x86_64.AppImage",
            )
            val keep = listOf("Laya-1.11.0-windows-x64.msi", "install.log", "my-backup.zip")
            (obsolete + keep).forEach { directory.resolve(it).createNewFile() }
            val folder = directory.resolve("Laya-1.0.0-windows-x64.msi")
            folder.mkdir()
            DesktopUpdater.removeInstalledVersions(directory, current = "1.10.0")
            assertEquals(keep.toSet() + folder.name, directory.list().orEmpty().toSet())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun retryReplacesAnInterruptedResponseWithoutTrailingBytes() {
        val part = Files.createTempFile("laya-updater", ".part")
        try {
            Files.writeString(part, "long interrupted response")
            val body = DesktopUpdater.installerSubscriber(part.toFile())
            body.onSubscribe(object : Flow.Subscription {
                override fun request(n: Long) = Unit
                override fun cancel() = Unit
            })
            body.onNext(listOf(ByteBuffer.wrap("fresh".toByteArray())))
            body.onComplete()
            assertEquals("fresh", Files.readString(body.body.toCompletableFuture().join()))
        } finally {
            Files.deleteIfExists(part)
        }
    }

    @Test
    fun findsTheNamedFile() {
        assertEquals(hash, DesktopUpdater.expectedHash(sums, "Laya-1.8.3-windows-x64.msi"))
    }

    @Test
    fun readsBinaryModeAndLowercases() {
        assertEquals("c".repeat(64), DesktopUpdater.expectedHash(sums, "Laya-1.8.3-linux-x86_64.AppImage"))
    }

    @Test
    fun unlistedOrPartialNamesAreNotTrusted() {
        assertNull(DesktopUpdater.expectedHash(sums, "Laya-1.8.3-windows-x64-setup.exe"))
        assertNull(DesktopUpdater.expectedHash(sums, "Laya-1.8.3-windows-x64"))
    }

    @Test
    fun aMalformedHashIsNotTrusted() {
        assertNull(DesktopUpdater.expectedHash("abc123  Laya.msi", "Laya.msi"))
    }
}
