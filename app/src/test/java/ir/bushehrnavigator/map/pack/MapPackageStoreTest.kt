package ir.bushehrnavigator.map.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MapPackageStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun store(policy: InstallPolicy = InstallPolicy.DEVELOPMENT, free: Long = Long.MAX_VALUE) =
        MapPackageStore(File(temp.root, "packages"), policy, freeSpace = { free })

    private val sample get() = DirectoryPackageSource(SamplePackageFixture.original)

    @Test
    fun startsEmpty() {
        assertEquals(MapPackageStatus.NotInstalled, store().status())
    }

    @Test
    fun installsTheSampleAndReportsItReady() {
        val store = store()
        val result = store.install(sample)
        assertTrue(result.toString(), result is InstallResult.Success)
        val ready = store.status() as MapPackageStatus.Ready
        assertEquals("bushehr-sample-boundary", ready.pkg.manifest.packageId)
        assertTrue(ready.pkg.tilesFile.isFile)
        assertTrue(ready.pkg.styleFile(MapTheme.DARK).isFile)
    }

    @Test
    fun installLeavesNoStagingDirectoryBehind() {
        val store = store()
        store.install(sample)
        val leftovers = File(temp.root, "packages").listFiles().orEmpty().map { it.name }
        assertEquals(listOf("bushehr-sample-boundary"), leftovers)
    }

    @Test
    fun productionPolicyRefusesSamples() {
        val store = store(InstallPolicy.PRODUCTION)
        val result = store.install(sample) as InstallResult.Failure
        assertEquals(InstallFailureReason.NOT_ALLOWED_BY_POLICY, result.reason)
        assertEquals(MapPackageStatus.NotInstalled, store.status())
    }

    @Test
    fun refusesWhenThereIsNotEnoughSpace() {
        val store = store(free = 10)
        val result = store.install(sample) as InstallResult.Failure
        assertEquals(InstallFailureReason.INSUFFICIENT_SPACE, result.reason)
    }

    @Test
    fun corruptSourceIsRejectedAndNothingIsInstalled() {
        val source = SamplePackageFixture.copyTo(temp.newFolder())
        val tiles = File(source, "tiles.pmtiles")
        val bytes = tiles.readBytes()
        bytes[bytes.size - 3] = (bytes[bytes.size - 3].toInt() xor 0x33).toByte()
        tiles.writeBytes(bytes)

        val store = store()
        val result = store.install(DirectoryPackageSource(source)) as InstallResult.Failure
        assertEquals(InstallFailureReason.VALIDATION_FAILED, result.reason)
        assertTrue(result.issues.any { it.code == IssueCode.CHECKSUM_MISMATCH })
        assertEquals(MapPackageStatus.NotInstalled, store.status())
        assertTrue(File(temp.root, "packages").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun missingFileInSourceFailsCleanly() {
        val source = SamplePackageFixture.copyTo(temp.newFolder()).also { File(it, "style-dark.json").delete() }
        val store = store()
        val result = store.install(DirectoryPackageSource(source)) as InstallResult.Failure
        assertEquals(InstallFailureReason.IO_ERROR, result.reason)
        assertEquals(MapPackageStatus.NotInstalled, store.status())
    }

    @Test
    fun invalidManifestIsRejected() {
        val source = SamplePackageFixture.copyTo(temp.newFolder())
        File(source, "manifest.json").writeText("{}")
        val result = store().install(DirectoryPackageSource(source)) as InstallResult.Failure
        assertEquals(InstallFailureReason.MANIFEST_INVALID, result.reason)
    }

    @Test
    fun downgradeIsRefusedButReinstallOfTheSameVersionRepairs() {
        val store = store()
        store.install(sample)

        val newer = SamplePackageFixture.copyTo(temp.newFolder())
        SamplePackageFixture.rewriteManifest(newer) { it.put("version", 3) }
        assertTrue(store.install(DirectoryPackageSource(newer)) is InstallResult.Success)

        val downgrade = store.install(sample) as InstallResult.Failure
        assertEquals(InstallFailureReason.DOWNGRADE, downgrade.reason)
        assertEquals(3, (store.status() as MapPackageStatus.Ready).pkg.manifest.version)

        assertTrue(store.install(DirectoryPackageSource(newer)) is InstallResult.Success)
    }

    @Test
    fun removeDeletesThePackage() {
        val store = store()
        store.install(sample)
        assertTrue(store.remove("bushehr-sample-boundary"))
        assertEquals(MapPackageStatus.NotInstalled, store.status())
        assertFalse(store.remove("bushehr-sample-boundary"))
    }

    @Test
    fun removeRejectsPathTraversalIds() {
        val store = store()
        store.install(sample)
        assertFalse(store.remove("../packages"))
        assertTrue(store.status() is MapPackageStatus.Ready)
    }

    @Test
    fun damageAfterInstallIsDetected() {
        val store = store()
        val installed = (store.install(sample) as InstallResult.Success).installed
        val tiles = installed.tilesFile
        val bytes = tiles.readBytes()
        bytes[bytes.size - 2] = (bytes[bytes.size - 2].toInt() xor 0x21).toByte()
        tiles.writeBytes(bytes)

        assertTrue("size is unchanged, so the quick check passes", store.status(VerifyLevel.QUICK) is MapPackageStatus.Ready)
        val damaged = store.status(VerifyLevel.FULL) as MapPackageStatus.Damaged
        assertTrue(damaged.issues.any { it.code == IssueCode.CHECKSUM_MISMATCH })

        tiles.delete()
        val missing = store.status(VerifyLevel.QUICK) as MapPackageStatus.Damaged
        assertTrue(missing.issues.any { it.code == IssueCode.FILE_MISSING })
    }

    @Test
    fun healthyPackageWinsOverADamagedOne() {
        val store = store()
        store.install(sample)
        val broken = File(temp.root, "packages/aaa-broken").also { it.mkdirs() }
        File(broken, "manifest.json").writeText("{}")
        assertNull((store.status() as? MapPackageStatus.Damaged))
        assertTrue(store.status() is MapPackageStatus.Ready)
    }
}
