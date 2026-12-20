package com.fitlock.app.workout

/** Every workout that can unlock the phone. Change targets and rewards here. */
enum class Exercise(
    val title: String,
    val goal: String,
    val target: Int,
    val unit: String,
    val rewardMinutes: Int,
    val usesCamera: Boolean,
    val setupTip: String,
) {
    SQUATS(
        "Squats", "15 squats", 15, "squats", 15, true,
        "Prop the phone up in front of you, 2–3 m away, so your whole body is in view."
    ),
    PUSH_UPS(
        "Push-ups", "10 push-ups", 10, "push-ups", 15, true,
        "Put the phone on the floor about 2 m to your side so it sees you from the side."
    ),
    JUMPING_JACKS(
        "Jumping jacks", "30 jumping jacks", 30, "jumping jacks", 15, true,
        "Prop the phone up in front of you so your whole body is in view."
    ),
    PLANK(
        "Plank", "Hold for 60 seconds", 60, "seconds", 20, true,
        "Put the phone on the floor about 2 m to your side so it sees you from the side."
    ),
    TREE_POSE(
        "Yoga: tree pose", "Hold for 30 seconds", 30, "seconds", 15, true,
        "Stand facing the phone, whole body in view. Hands above your head."
    ),
    WALK(
        "Walk", "500 steps", 500, "steps", 10, false,
        "Walk anywhere with the phone in your hand or pocket."
    );

    /** A fresh tracker for camera exercises, or null for walking (step sensor). */
    fun newTracker(): Tracker? = when (this) {
        SQUATS -> ThresholdRepTracker(
            target, Metrics::squatKneeAngle, downBelow = 100.0, upAbove = 160.0, minRepGapMs = 800,
            hintGoDown = Hint.SQUAT_DOWN, hintLower = Hint.SQUAT_LOWER, hintGoUp = Hint.STAND_UP,
            hintMissing = Hint.NOT_VISIBLE
        )
        PUSH_UPS -> ThresholdRepTracker(
            target, Metrics::pushUpElbowAngle, downBelow = 95.0, upAbove = 150.0, minRepGapMs = 700,
            hintGoDown = Hint.PUSH_DOWN, hintLower = Hint.PUSH_LOWER, hintGoUp = Hint.PUSH_UP,
            hintMissing = Hint.SIDE_VIEW
        )
        JUMPING_JACKS -> JackTracker(target)
        PLANK -> HoldTracker(target, Metrics::plank, Hint.PLANK_FORM, Hint.SIDE_VIEW)
        TREE_POSE -> HoldTracker(target, Metrics::treePose, Hint.TREE_FORM, Hint.NOT_VISIBLE)
        WALK -> null
    }
}
