package com.example.kbell.device

import com.example.kbell.data.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PoseModelTest {
    @Test
    fun `every model is bundled with the app`() {
        for (model in PoseLandmarkerSource.Model.entries) {
            val asset = File("src/main/assets/${model.assetPath}")
            assertTrue("No ${model.label} model at ${asset.path}", asset.length() > 1_000_000)
        }
    }

    @Test
    fun `a stored model name is honoured and an unknown one means the precise model`() {
        assertEquals(PoseLandmarkerSource.Model.HEAVY, AppSettings(poseModel = "HEAVY").model)
        assertEquals(PoseLandmarkerSource.Model.LITE, AppSettings(poseModel = "LITE").model)
        assertEquals(PoseLandmarkerSource.Model.FULL, AppSettings(poseModel = "leftover").model)
        assertEquals(PoseLandmarkerSource.Model.FULL, AppSettings().model)
    }
}
