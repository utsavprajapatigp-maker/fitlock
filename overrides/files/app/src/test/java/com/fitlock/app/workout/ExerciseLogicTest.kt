package com.fitlock.app.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseLogicTest {

    @Test
    fun thresholdTrackerCountsFullRepsOnly() {
        // The "metric" here is just nose.x, so we can feed any angle we like.
        val t = ThresholdRepTracker(
            target = 2, metric = { it.nose?.x?.toDouble() }, downBelow = 100.0, upAbove = 160.0,
            minRepGapMs = 800, hintGoDown = Hint.SQUAT_DOWN, hintLower = Hint.SQUAT_LOWER,
            hintGoUp = Hint.STAND_UP, hintMissing = Hint.NOT_VISIBLE
        )
        fun body(v: Float) = Body(nose = Pt(v, 0f))
        var time = 0L
        val rep = List(6) { 170f } + List(6) { 85f } + List(6) { 170f }
        repeat(2) {
            rep.forEach { t.update(body(it), time); time += 80 }
            time += 500
        }
        assertTrue(t.update(body(170f), time).finished)
    }

    @Test
    fun jumpingJacksCountClosedOpenClosed() {
        val closed = Body(
            lShoulder = Pt(100f, 100f), rShoulder = Pt(200f, 100f),
            lWrist = Pt(90f, 200f), rWrist = Pt(210f, 200f),
            lAnkle = Pt(130f, 500f), rAnkle = Pt(170f, 500f),
        )
        val open = closed.copy(
            lWrist = Pt(60f, 20f), rWrist = Pt(240f, 20f),
            lAnkle = Pt(0f, 500f), rAnkle = Pt(300f, 500f),
        )
        assertEquals(Metrics.Jack.CLOSED, Metrics.jackState(closed))
        assertEquals(Metrics.Jack.OPEN, Metrics.jackState(open))

        val t = JackTracker(target = 2)
        t.update(closed, 0)
        t.update(open, 500)
        assertEquals(1, t.update(closed, 1000).done)
        t.update(open, 1500)
        assertTrue(t.update(closed, 2000).finished)
    }

    @Test
    fun plankCountsOnlyWithStraightLyingBody() {
        val plank = Body(lShoulder = Pt(100f, 300f), lHip = Pt(300f, 310f), lAnkle = Pt(500f, 320f))
        val standing = Body(lShoulder = Pt(300f, 100f), lHip = Pt(300f, 300f), lAnkle = Pt(300f, 500f))
        assertEquals(Metrics.Form.GOOD, Metrics.plank(plank))
        assertEquals(Metrics.Form.BAD, Metrics.plank(standing))

        val t = HoldTracker(2, Metrics::plank, Hint.PLANK_FORM, Hint.SIDE_VIEW)
        var time = 0L
        repeat(30) { t.update(standing, time); time += 100 }
        assertEquals(0, t.update(standing, time).done)
        repeat(25) { t.update(plank, time); time += 100 }
        assertTrue(t.update(plank, time).finished)
    }

    @Test
    fun treePoseNeedsRaisedFootAndHandsUp() {
        val tree = Body(
            lShoulder = Pt(100f, 100f), rShoulder = Pt(200f, 100f),
            lWrist = Pt(110f, 20f), rWrist = Pt(190f, 20f),
            lHip = Pt(120f, 300f), rHip = Pt(180f, 300f),
            lKnee = Pt(120f, 450f), rKnee = Pt(230f, 420f),
            lAnkle = Pt(120f, 600f), rAnkle = Pt(140f, 430f),
        )
        assertEquals(Metrics.Form.GOOD, Metrics.treePose(tree))
        val handsDown = tree.copy(lWrist = Pt(110f, 250f), rWrist = Pt(190f, 250f))
        assertEquals(Metrics.Form.BAD, Metrics.treePose(handsDown))
    }

    @Test
    fun pushUpElbowAngleFromTheSide() {
        val up = Body(
            lShoulder = Pt(100f, 300f), lElbow = Pt(100f, 400f), lWrist = Pt(100f, 480f),
            lHip = Pt(300f, 310f), lAnkle = Pt(500f, 320f),
        )
        val down = up.copy(lElbow = Pt(40f, 330f), lWrist = Pt(100f, 360f))
        assertTrue(Metrics.pushUpElbowAngle(up)!! > 150)
        assertTrue(Metrics.pushUpElbowAngle(down)!! < 95)
    }

    @Test
    fun stepsCountFromFirstReading() {
        val s = StepTracker(target = 500)
        s.onStepTotal(12000f)
        assertEquals(250, s.onStepTotal(12250f).done)
        assertTrue(s.onStepTotal(12600f).finished)
    }
}
