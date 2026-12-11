package com.weartak.plugin.template.service

import com.weartak.plugin.appteamplate.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class VersionMetadataTest {
    @Test
    fun versionIdentifiesCiPipelineOrLocalBuild() {
        val pipelineIid = System.getenv("CI_PIPELINE_IID")
        if (pipelineIid == null) {
            assertEquals(1, BuildConfig.VERSION_CODE)
            assertEquals("0.1.0-dev", BuildConfig.VERSION_NAME)
        } else {
            assertEquals(10000 + pipelineIid.toInt(), BuildConfig.VERSION_CODE)
            assertEquals(
                "0.1.0-dev-p$pipelineIid+${System.getenv("CI_COMMIT_SHORT_SHA")}",
                BuildConfig.VERSION_NAME,
            )
        }
    }
}
