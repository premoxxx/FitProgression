# FIT PROGRESSION – Android app

Kotlin + Jetpack Compose workout timer and progression app.

## Included
- Czech / English UI.
- Five selectable full-body routines arranged as a five-day weekly plan, three exercises per routine.
- Beginner / Intermediate / Advanced selector on the home screen.
- Weekly completion marks and progression: rep targets rise across the five training days; completing all five increases the next cycle.
- Two recovery days (weekend) are reserved for rest.
- Beginner / Intermediate / Advanced starting reps (8 / 10 / 12).
- Three sets per exercise.
- Adjustable rep tempo (1–4 seconds; default 2 seconds).
- Adjustable rest between sets/exercises (5–180 seconds; default 30 seconds).
- Automatic countdown for each set: reps × tempo.
- Beep at the end of each work interval and each rest interval.
- Automatic transition to the next set and exercise.
- Current set is highlighted.
- Total workout duration.
- Foreground timer service + partial wake lock to keep the timer active with the screen off.
- Bundled exercise images; no internet required.

## Build locally
Open this folder in Android Studio and let Gradle sync, then run `assembleDebug`.

Or from a machine with Gradle installed:
```bash
gradle --no-daemon assembleDebug
```

APK output:
`app/build/outputs/apk/debug/app-debug.apk`

## GitHub Actions
Push the project to GitHub. The workflow at `.github/workflows/android.yml` builds the debug APK and uploads it as an artifact.

## Notes
The timer is tempo-based, not a sensor that detects actual repetitions. It assumes each repetition takes the selected number of seconds. Android may still apply manufacturer-specific battery restrictions; allow background activity for FIT PROGRESSION if your phone restricts it.
