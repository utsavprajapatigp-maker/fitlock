package com.fitlock.app.workout

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** A point in image pixels. y grows downward. */
data class Pt(val x: Float, val y: Float)

/** Joints that are clearly visible in this camera frame (null = not visible). */
data class Body(
    val nose: Pt? = null,
    val lShoulder: Pt? = null, val rShoulder: Pt? = null,
    val lElbow: Pt? = null, val rElbow: Pt? = null,
    val lWrist: Pt? = null, val rWrist: Pt? = null,
    val lHip: Pt? = null, val rHip: Pt? = null,
    val lKnee: Pt? = null, val rKnee: Pt? = null,
    val lAnkle: Pt? = null, val rAnkle: Pt? = null,
)

object Geo {
    /** Angle at [b] (degrees, 0..180) between the lines b→a and b→c. */
    fun angle(a: Pt, b: Pt, c: Pt): Double {
        val deg = Math.toDegrees(
            (atan2(c.y - b.y, c.x - b.x) - atan2(a.y - b.y, a.x - b.x)).toDouble()
        )
        val d = abs(deg)
        return if (d > 180) 360 - d else d
    }

    fun dist(a: Pt, b: Pt): Double = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble())
}

enum class Hint(val text: String) {
    NOT_VISIBLE("Step back until your whole body is in view"),
    SIDE_VIEW("Put the phone on the floor to your side so it sees your whole body"),
    SQUAT_DOWN("Squat down"),
    SQUAT_LOWER("Lower… thighs parallel to the floor"),
    STAND_UP("Good! Now stand up"),
    PUSH_DOWN("Go down"),
    PUSH_LOWER("Lower… chest close to the floor"),
    PUSH_UP("Good! Push back up"),
    JUMP_OPEN("Jump: arms up, feet wide"),
    JUMP_CLOSE("Now jump back: arms down, feet together"),
    PLANK_FORM("Get into plank: body in one straight line"),
    TREE_FORM("Stand on one leg, other foot on your inner leg, hands above your head"),
    HOLD("Hold it… looking good"),
    WALK("Keep walking"),
    DONE("Done!"),
}

data class Progress(val done: Int, val target: Int, val hint: Hint) {
    val finished: Boolean get() = done >= target
}

/** Turns camera frames into progress for one exercise. */
interface Tracker {
    val target: Int
    fun update(body: Body?, nowMs: Long): Progress
}

/** Body checks used by the trackers. Pure maths, unit-tested. */
object Metrics {
    enum class Form { GOOD, BAD, MISSING }
    enum class Jack { OPEN, CLOSED, BETWEEN, MISSING }

    private fun joint3(a: Pt?, b: Pt?, c: Pt?): Double? =
        if (a != null && b != null && c != null) Geo.angle(a, b, c) else null

    /** Roughly horizontal line (body lying down), as seen from the side. */
    fun isHorizontal(a: Pt, b: Pt): Boolean = abs(a.y - b.y) < 0.6f * abs(a.x - b.x)

    /** Average knee angle; needs a shoulder in view so legs alone can't cheat. */
    fun squatKneeAngle(b: Body): Double? {
        if (b.lShoulder == null && b.rShoulder == null) return null
        val angles = listOfNotNull(
            joint3(b.lHip, b.lKnee, b.lAnkle),
            joint3(b.rHip, b.rKnee, b.rAnkle),
        )
        return if (angles.isEmpty()) null else angles.average()
    }

    /** Elbow angle seen from the side, only while the body is a straight, lying-down line. */
    fun pushUpElbowAngle(b: Body): Double? {
        val sides = listOf(
            listOf(b.lShoulder, b.lElbow, b.lWrist, b.lHip, b.lAnkle ?: b.lKnee),
            listOf(b.rShoulder, b.rElbow, b.rWrist, b.rHip, b.rAnkle ?: b.rKnee),
        )
        for (s in sides) {
            val shoulder = s[0] ?: continue
            val elbow = s[1] ?: continue
            val wrist = s[2] ?: continue
            val hip = s[3] ?: continue
            val foot = s[4] ?: continue
            if (!isHorizontal(shoulder, foot)) continue
            if (Geo.angle(shoulder, hip, foot) < 145) continue
            return Geo.angle(shoulder, elbow, wrist)
        }
        return null
    }

    fun jackState(b: Body): Jack {
        val ls = b.lShoulder
        val rs = b.rShoulder
        val lw = b.lWrist
        val rw = b.rWrist
        val la = b.lAnkle
        val ra = b.rAnkle
        if (ls == null || rs == null || lw == null || rw == null || la == null || ra == null) return Jack.MISSING
        val shoulderWidth = Geo.dist(ls, rs).coerceAtLeast(1.0)
        val feet = abs(la.x - ra.x) / shoulderWidth
        val handsUp = lw.y < ls.y && rw.y < rs.y
        val handsDown = lw.y > ls.y && rw.y > rs.y
        return when {
            handsUp && feet > 1.3 -> Jack.OPEN
            handsDown && feet < 1.1 -> Jack.CLOSED
            else -> Jack.BETWEEN
        }
    }

    fun plank(b: Body): Form {
        val sides = listOf(
            Triple(b.lShoulder, b.lHip, b.lAnkle ?: b.lKnee),
            Triple(b.rShoulder, b.rHip, b.rAnkle ?: b.rKnee),
        )
        for ((shoulder, hip, foot) in sides) {
            if (shoulder == null || hip == null || foot == null) continue
            if (!isHorizontal(shoulder, foot)) return Form.BAD
            return if (Geo.angle(shoulder, hip, foot) >= 155) Form.GOOD else Form.BAD
        }
        return Form.MISSING
    }

    fun treePose(b: Body): Form {
        val ls = b.lShoulder
        val rs = b.rShoulder
        val lw = b.lWrist
        val rw = b.rWrist
        val lh = b.lHip
        val rh = b.rHip
        val lk = b.lKnee
        val rk = b.rKnee
        val la = b.lAnkle
        val ra = b.rAnkle
        if (ls == null || rs == null || lw == null || rw == null || lh == null || rh == null ||
            lk == null || rk == null || la == null || ra == null
        ) return Form.MISSING

        // The standing leg is the one whose ankle is lower in the picture (bigger y).
        val leftStands = la.y > ra.y
        val hip = if (leftStands) lh else rh
        val knee = if (leftStands) lk else rk
        val ankle = if (leftStands) la else ra
        val raisedAnkle = if (leftStands) ra else la

        val legStraight = Geo.angle(hip, knee, ankle) >= 160
        val footRaised = raisedAnkle.y < ankle.y - 0.25 * Geo.dist(hip, ankle)
        val handsUp = lw.y < ls.y && rw.y < rs.y
        return if (legStraight && footRaised && handsUp) Form.GOOD else Form.BAD
    }
}

/**
 * Counts reps of a movement that goes below [downBelow] and back above [upAbove]
 * (squats: knee angle, push-ups: elbow angle). Smooths jitter, ignores half reps,
 * resets when the body leaves the camera, and ignores impossibly fast reps.
 */
class ThresholdRepTracker(
    override val target: Int,
    private val metric: (Body) -> Double?,
    private val downBelow: Double,
    private val upAbove: Double,
    private val minRepGapMs: Long,
    private val hintGoDown: Hint,
    private val hintLower: Hint,
    private val hintGoUp: Hint,
    private val hintMissing: Hint,
) : Tracker {
    private var reps = 0
    private var isDown = false
    private var smoothed: Double? = null
    private var lostFrames = 0
    private var lastRepAt = Long.MIN_VALUE / 2

    override fun update(body: Body?, nowMs: Long): Progress {
        if (reps >= target) return Progress(reps, target, Hint.DONE)
        val value = body?.let(metric)
        if (value == null) {
            if (++lostFrames > 5) {
                isDown = false
                smoothed = null
            }
            return Progress(reps, target, hintMissing)
        }
        lostFrames = 0
        val s = smoothed?.let { it * 0.6 + value * 0.4 } ?: value
        smoothed = s

        if (!isDown && s < downBelow) {
            isDown = true
        } else if (isDown && s > upAbove) {
            isDown = false
            if (nowMs - lastRepAt >= minRepGapMs) {
                reps++
                lastRepAt = nowMs
            }
        }
        val hint = when {
            reps >= target -> Hint.DONE
            isDown -> hintGoUp
            s > upAbove -> hintGoDown
            else -> hintLower
        }
        return Progress(reps, target, hint)
    }
}

/** Jumping jacks: one rep = closed → open → closed. */
class JackTracker(override val target: Int, private val minRepGapMs: Long = 350) : Tracker {
    private var reps = 0
    private var sawOpen = false
    private var lastRepAt = Long.MIN_VALUE / 2

    override fun update(body: Body?, nowMs: Long): Progress {
        if (reps >= target) return Progress(reps, target, Hint.DONE)
        val state = body?.let { Metrics.jackState(it) } ?: Metrics.Jack.MISSING
        when (state) {
            Metrics.Jack.OPEN -> sawOpen = true
            Metrics.Jack.CLOSED -> if (sawOpen) {
                sawOpen = false
                if (nowMs - lastRepAt >= minRepGapMs) {
                    reps++
                    lastRepAt = nowMs
                }
            }
            else -> Unit
        }
        val hint = when {
            reps >= target -> Hint.DONE
            state == Metrics.Jack.MISSING -> Hint.NOT_VISIBLE
            sawOpen -> Hint.JUMP_CLOSE
            else -> Hint.JUMP_OPEN
        }
        return Progress(reps, target, hint)
    }
}

/** Holds (plank, yoga): counts seconds only while the pose is correct. */
class HoldTracker(
    override val target: Int,
    private val check: (Body) -> Metrics.Form,
    private val hintBadForm: Hint,
    private val hintMissing: Hint,
) : Tracker {
    private var heldMs = 0L
    private var lastAt = -1L

    override fun update(body: Body?, nowMs: Long): Progress {
        // Cap each step so a frozen camera can't add a big jump of time.
        val dt = if (lastAt < 0) 0L else (nowMs - lastAt).coerceIn(0L, 500L)
        lastAt = nowMs
        if (heldMs >= target * 1000L) return Progress(target, target, Hint.DONE)

        val form = body?.let(check) ?: Metrics.Form.MISSING
        if (form == Metrics.Form.GOOD) heldMs += dt
        val done = (heldMs / 1000).toInt().coerceAtMost(target)
        val hint = when {
            done >= target -> Hint.DONE
            form == Metrics.Form.GOOD -> Hint.HOLD
            form == Metrics.Form.BAD -> hintBadForm
            else -> hintMissing
        }
        return Progress(done, target, hint)
    }
}

/** Walking: counts steps from the phone's built-in step sensor. */
class StepTracker(val target: Int) {
    private var baseline = -1f

    fun onStepTotal(total: Float): Progress {
        if (baseline < 0) baseline = total
        val done = (total - baseline).toInt().coerceIn(0, target)
        return Progress(done, target, if (done >= target) Hint.DONE else Hint.WALK)
    }
}
