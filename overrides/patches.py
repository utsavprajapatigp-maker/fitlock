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
    (
        "app/src/main/java/com/fitlock/app/data/Prefs.kt",
        'private val LOCK_ENABLED = booleanPreferencesKey("lock_enabled")',
        '// v2 key: the lock is ON by default (an old "off" from earlier builds is ignored).\n'
        '    private val LOCK_ENABLED = booleanPreferencesKey("lock_enabled_v2")',
    ),
    (
        "app/src/main/java/com/fitlock/app/data/Prefs.kt",
        'lockEnabled = p[LOCK_ENABLED] ?: false,',
        'lockEnabled = p[LOCK_ENABLED] ?: true,',
    ),
    (
        "app/src/main/java/com/fitlock/app/ui/MainActivity.kt",
        '    var showDisclosure by remember { mutableStateOf(false) }',
        '    // First launch: explain Usage access straight away.\n'
        '    var showDisclosure by remember { mutableStateOf(!perms.usage) }\n'
        '    var askedOverlay by rememberSaveable { mutableStateOf(false) }\n'
        '\n'
        '    // Next step: once Usage access is on, go straight to "Display over other apps".\n'
        '    LaunchedEffect(perms.usage, perms.overlay) {\n'
        '        if (perms.usage && !perms.overlay && !askedOverlay) {\n'
        '            askedOverlay = true\n'
        '            Permissions.openOverlay(context)\n'
        '        }\n'
        '    }\n'
        '\n'
        '    // The lock turns on by itself as soon as both permissions are granted.\n'
        '    LaunchedEffect(perms.allRequired, state?.lockEnabled) {\n'
        '        if (perms.allRequired && state?.lockEnabled == true) LockService.start(context)\n'
        '    }',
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
