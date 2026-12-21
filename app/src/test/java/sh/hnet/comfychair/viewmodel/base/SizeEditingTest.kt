package sh.hnet.comfychair.viewmodel.base

import org.junit.Assert.*
import org.junit.Test
import sh.hnet.comfychair.model.WorkflowDefaults
import sh.hnet.comfychair.model.WorkflowValues
import sh.hnet.comfychair.ui.components.generation.CommonSizes
import sh.hnet.comfychair.ui.components.generation.SizeRatios
import sh.hnet.comfychair.ui.components.generation.ratioOf
import sh.hnet.comfychair.util.ValidationUtils

class SizeEditingTest {
    private fun load(saved: WorkflowValues? = null, initial: GenerationParams = GenerationParams()) =
        initial.withWorkflow("wf", "Test", setOf("width", "height"), saved, WorkflowDefaults(width = 720, height = 1280),
            { null }, GenerationParams())

    @Test fun typingAndPastingUseTheOriginalReference() {
        val locked = load().changeStep(16).withRatio(9 to 16).toggleSizeLock()
        var draft = locked
        for ((text, expected) in listOf("7" to "16", "78" to "144", "780" to "1392")) {
            draft = draft.typeSide(text, true)
            assertEquals(text, draft.width)
            assertEquals(expected, draft.height)
        }
        assertEquals(784 to 1392, draft.finishSize().validSize())
        assertEquals(draft.finishSize(), locked.typeSide("", true).typeSide("780", true).finishSize())
        assertEquals(draft, draft.typeSide("999", false))
        assertEquals(784 to 1392, draft.typeSide("78", true).typeSide("780", true).finishSize().validSize())
        assertEquals("770", draft.finishSize().toggleSizeLock().typeSide("770", false).height)
    }

    @Test fun customSizeDoesNotDriftOrLeakToAnotherWorkflow() {
        val locked = load(WorkflowValues(width = 832, height = 1216, sizeStep = 16, sizeKeepWidth = false)).toggleSizeLock()
        val saved = locked.typeSide("12", false).typeSide("1280", false).finishSize().toWorkflowValues(null)
        val restored = load(WorkflowValues.fromJson(WorkflowValues.toJson(saved)))
        assertEquals(832 to 1216, restored.sizeReference)
        assertTrue(restored.sizeLocked)
        assertFalse(restored.sizeKeepWidth)
        assertEquals(16, restored.sizeStep)
        assertEquals(832 to 1216, restored.typeSide("1216", false).finishSize().validSize())
        val fresh = load(null)
        assertNull(fresh.sizeReference)
        assertFalse(fresh.sizeLocked)
        assertTrue(fresh.sizeKeepWidth)
        assertEquals(8, fresh.sizeStep)
    }

    @Test fun oldAndInvalidDraftsNeverReplaceAValidPair() {
        val existing = WorkflowValues(width = 1080, height = 1920, sizeStep = 16)
        val original = load(existing)
        assertEquals(1080 to 1920, original.finishSize().validSize())
        for (invalid in listOf("", "0", "99999", "999999999999", "abc", "-1")) {
            assertNotNull(ValidationUtils.validateDimension(invalid))
            val bad = original.typeSide(invalid, true).finishSize()
            val saved = bad.copy(steps = "35").toWorkflowValues(existing)
            assertEquals(1080, saved.width)
            assertEquals(1920, saved.height)
            assertEquals(35, saved.steps)
        }
        assertTrue(load(WorkflowValues(width = 99999)).hasErrors)
        assertFalse(load().hasErrors)
    }

    @Test fun resetUsesWorkflowAndScreenDefaultsWithoutRounding() {
        val p = load().changeStep(64).withPreset(512, 512).toggleSizeLock()
        val fallback = GenerationParams(width = "848", height = "480")
        assertEquals(720 to 1280, p.withDefaultSize(WorkflowDefaults(width = 720, height = 1280), fallback).validSize())
        assertEquals(848 to 480, p.withDefaultSize(null, fallback).validSize())
    }

    @Test fun clippedSideDoesNotPickAnotherShape() {
        val clipped = load().toggleSizeLock().typeSide("4000", true).finishSize()
        assertTrue(clipped.sizeClipped)
        assertNull(ratioOf(4000, 4096))
        assertEquals(4000 to 4096, clipped.validSize())
        assertEquals(4096 to 4000, clipped.swapSize().validSize())
        assertFalse(clipped.swapSize().sizeClipped)
        assertEquals(720 to 1280, clipped.typeSide("720", true).finishSize().validSize())
    }

    @Test fun largeStepRecalculatesPartnerAfterSnap() {
        val locked = load().changeStep(64).withRatio(1 to 2).toggleSizeLock()
        val typed = locked.typeSide("545", true).finishSize()
        assertEquals(576 to 1152, typed.validSize())

        val picked = load().changeStep(64).copy(width = "545", height = "1024", sizeKeepWidth = true).withRatio(1 to 2)
        assertEquals(576 to 1152, picked.validSize())
    }

    @Test fun allShapesAndPresetsOnEveryGrid() {
        for (step in dimensionSteps) {
            val params = load().changeStep(step)
            for ((w,h) in CommonSizes) {
                val p = params.withPreset(w,h)
                assertEquals(0, p.width.toInt() % step)
                assertEquals(0, p.height.toInt() % step)
            }
            for (shape in SizeRatios) for (fixedWidth in listOf(true, false)) {
                val reference = shape.width to shape.height
                val p = params.copy(sizeKeepWidth = fixedWidth).withRatio(reference).toggleSizeLock()
                val next = p.typeSide("1024", fixedWidth).finishSize()
                val (w,h) = next.validSize()!!
                assertEquals(0, w % step)
                assertEquals(0, h % step)
                assertEquals(reference, next.sizeReference)
                assertEquals(1024, if (fixedWidth) w else h)
                assertTrue(kotlin.math.abs(w * shape.height - h * shape.width) <= step * (if (fixedWidth) shape.width else shape.height) / 2)
            }
        }
    }
}
