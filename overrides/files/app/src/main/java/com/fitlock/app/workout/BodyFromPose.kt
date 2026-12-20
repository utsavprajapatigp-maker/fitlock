package com.fitlock.app.workout

import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseLandmark

/** Converts an ML Kit pose into our simple [Body], keeping only joints the model is sure about. */
fun Pose.toBody(minLikelihood: Float = 0.6f): Body {
    fun p(type: Int): Pt? = getPoseLandmark(type)
        ?.takeIf { it.inFrameLikelihood >= minLikelihood }
        ?.position
        ?.let { Pt(it.x, it.y) }

    return Body(
        nose = p(PoseLandmark.NOSE),
        lShoulder = p(PoseLandmark.LEFT_SHOULDER),
        rShoulder = p(PoseLandmark.RIGHT_SHOULDER),
        lElbow = p(PoseLandmark.LEFT_ELBOW),
        rElbow = p(PoseLandmark.RIGHT_ELBOW),
        lWrist = p(PoseLandmark.LEFT_WRIST),
        rWrist = p(PoseLandmark.RIGHT_WRIST),
        lHip = p(PoseLandmark.LEFT_HIP),
        rHip = p(PoseLandmark.RIGHT_HIP),
        lKnee = p(PoseLandmark.LEFT_KNEE),
        rKnee = p(PoseLandmark.RIGHT_KNEE),
        lAnkle = p(PoseLandmark.LEFT_ANKLE),
        rAnkle = p(PoseLandmark.RIGHT_ANKLE),
    )
}
