package fr.minot.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {
    @Test
    fun detectsNewerNumericVersion() {
        assertTrue(VersionComparator.isNewer("v0.4.0", "0.3.0"))
        assertTrue(VersionComparator.isNewer("0.3.1", "v0.3.0"))
        assertTrue(VersionComparator.isNewer("v0.10.0", "0.9.9"))
    }

    @Test
    fun ignoresSameAndOlderVersions() {
        assertFalse(VersionComparator.isNewer("v0.3.0", "0.3.0"))
        assertFalse(VersionComparator.isNewer("0.2.9", "0.3.0"))
    }

    @Test
    fun stableVersionIsNewerThanPrerelease() {
        assertTrue(VersionComparator.isNewer("v0.3.0", "0.3.0-beta"))
        assertFalse(VersionComparator.isNewer("0.3.0-beta", "0.3.0"))
    }

    @Test
    fun aBetaSeesTheNextOneThenTheStable() {
        assertFalse(VersionComparator.isNewer("v0.11.1-beta.1", "0.11.1-beta.1"))
        assertTrue(VersionComparator.isNewer("v0.11.1-beta.2", "0.11.1-beta.1"))
        assertTrue(VersionComparator.isNewer("v0.12.0-beta.1", "0.11.1-beta.9"))
        assertTrue(VersionComparator.isNewer("v0.11.1", "0.11.1-beta.9"))
    }

    @Test
    fun rejectsInvalidTags() {
        assertFalse(VersionComparator.isNewer("latest", "0.3.0"))
        assertFalse(VersionComparator.isNewer("v1.0", "0.3.0"))
        assertFalse(VersionComparator.isNewer("v1.x.0", "0.3.0"))
    }
}
