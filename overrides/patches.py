"""Small text edits applied on top of the uploaded project (see build-apk.yml)."""
import pathlib
import sys

root = pathlib.Path(sys.argv[1])

PATCHES = [
    (
        "app/src/main/java/com/fitlock/app/ui/MainActivity.kt",
        'Text("Do ${Config.SQUAT_TARGET} squats · earn ${Config.REWARD_MINUTES} min")',
        'Text("Start a workout")',
    ),
    (
        "app/src/main/java/com/fitlock/app/ui/MainActivity.kt",
        'Text("Squats today: ${state?.repsToday ?: 0}"',
        'Text("Workouts today: ${state?.repsToday ?: 0}"',
    ),
    (
        "app/src/main/java/com/fitlock/app/ui/LockActivity.kt",
        '"Do ${Config.SQUAT_TARGET} squats to unlock your apps for ${Config.REWARD_MINUTES} minutes."',
        '"Finish a quick workout to unlock your apps: squats, push-ups, jumping jacks, plank, yoga or a walk."',
    ),
    (
        "app/src/main/java/com/fitlock/app/ui/LockActivity.kt",
        'Text("Start workout")',
        'Text("Choose a workout")',
    ),
    (
        "app/src/main/AndroidManifest.xml",
        '<uses-permission android:name="android.permission.CAMERA" />',
        '<uses-permission android:name="android.permission.CAMERA" />\n'
        '    <!-- Only for the Walk workout: reads the phone\'s step sensor. -->\n'
        '    <uses-permission android:name="android.permission.ACTIVITY_RECOGNITION" />\n'
        '    <uses-feature\n'
        '        android:name="android.hardware.sensor.stepcounter"\n'
        '        android:required="false" />',
    ),
    (
        "app/src/main/java/com/fitlock/app/ui/MainActivity.kt",
        'if (!perms.allRequired || !perms.notifications) {',
        'if (!perms.allRequired || !perms.notifications || !perms.battery) {',
    ),
    (
        "app/src/main/java/com/fitlock/app/ui/MainActivity.kt",
        '                if (Build.VERSION.SDK_INT >= 33) {\n                    PermissionRow("Notifications"',
        '                PermissionRow("Battery: Unrestricted", "Stops the phone from closing the lock", perms.battery) {\n'
        '                    Permissions.openBattery(context)\n'
        '                }\n'
        '                if (Build.VERSION.SDK_INT >= 33) {\n                    PermissionRow("Notifications"',
    ),
]

for rel, old, new in PATCHES:
    path = root / rel
    text = path.read_text(encoding="utf-8")
    if old in text:
        path.write_text(text.replace(old, new, 1), encoding="utf-8")
        print("patched", rel)
    elif new in text:
        print("already patched", rel)
    else:
        sys.exit(f"Patch target not found in {rel}: {old[:70]}")
