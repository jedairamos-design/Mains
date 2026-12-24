# Air Gestures

An Android app that watches the front camera and runs an action when you make a hand gesture. Pinch
opens YouTube out of the box. It keeps working while other apps are open.

## Using it

1. Tap **Start watching** and allow the camera.
2. Allow **Display over other apps**. Android does not let a background app open another app without it.
   On Android 15 and up the switch may be greyed out for apps installed from a file: open App info for
   Air Gestures, tap the ⋮ menu, choose **Allow restricted settings**, then try again.
3. Hold up an open palm until the phone buzzes. This tells it you mean the next gesture.
4. Within 4 seconds, pinch: thumb and index finger touching, other fingers up, like an OK sign.

Tap a gesture in the list to change what it does: open any app, play or pause, or next track. Turn off
**Open palm first** to skip step 3, at the cost of more accidental triggers.

On Xiaomi, Oppo, Vivo and Huawei phones, also allow pop-ups while running in the background, and exempt
the app from battery optimisation, or the system may block or stop it.

## Limits

- It only watches while the phone is on and unlocked.
- Android does not allow the camera to start by itself, so after a restart you open the app and tap Start.
- Another app using the camera takes it over. Watching resumes when that app lets go.
- A camera that is always on costs battery. With no hand in view the app checks 5 frames a second
  instead of up to 16 to keep that down.
- It needs light. In a dark room the camera cannot see your hand.

## Privacy

Frames are turned into 21 points on the phone and dropped. Nothing is saved, and the app has no internet
permission, so nothing can be sent.

## Building

Open the folder in Android Studio, or with the Android SDK installed:

    ./gradlew testDebugUnitTest
    ./gradlew assembleRelease     # app/build/outputs/apk/release/app-arm64-v8a-release.apk

## How it works

| File | Job |
|---|---|
| `HandWatchService` | Foreground service that owns the camera and the MediaPipe hand model |
| `Pose` | Names a hand shape from its 21 points |
| `GestureEngine` | Decides if you meant it: palm first, hold still, let go before repeating |
| `ActionRunner` | Opens the app or sends the media key |
| `StatusPill` | The small label shown over other apps |

The pose thresholds were measured on about 500 labelled photos. `PoseTest` replays their hand points, so
a change that makes fists look like pinches fails the build.
