package com.aria.stream

import com.aria.stream.updates.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateVersionLabelTest {

    @Test
    fun versionTagIsUsedWithoutLeadingV() {
        assertEquals("1.0.0", UpdateChecker.versionLabelFor("v1.0.0", ""))
    }

    @Test
    fun betaBodySuppliesTheVersionWhenTagIsABuildId() {
        assertEquals(
            "1.0.0-beta.57",
            UpdateChecker.versionLabelFor(
                "build-52175274455",
                "Beta build 1.0.0-beta.57 from branch `x` (not a release)."
            )
        )
    }

    @Test
    fun missingVersionLeavesTheLabelEmpty() {
        assertEquals(
            "",
            UpdateChecker.versionLabelFor("build-52175274455", "No version in this body.")
        )
    }
}
