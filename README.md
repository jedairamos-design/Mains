# Air Gestures

An Android app that watches the front camera and lets you use your phone by hand: go home, go back,
switch apps, scroll, turn pages, open an app. It keeps working while other apps are open.

## Using it

1. Tap **Start watching** and allow the camera.
2. Tap **Open Accessibility** and turn on Air Gestures. Android lets no app press Home or Back any other
   way. If the switch is greyed out, open App info for Air Gestures, tap the ⋮ menu, choose
   **Allow restricted settings**, then try again.
3. Hold up an open palm until the phone buzzes. This tells it you mean what comes next.
4. Make a gesture within 5 seconds. The phone stays ready while you keep going, so you can go back,
   back, home without showing your palm again. Opening an app ends that.

| Gesture | What it does at first |
|---|---|
| Point one finger, sweep right / left | Next page / previous page |
| Point one finger, sweep up / down | Scroll down / scroll up |
| Fist | Home |
| Thumbs up | Back |
| Peace sign | Recent apps |
| Pinch, other fingers up | Open YouTube |
| Point, held still | Nothing |

Tap a gesture in the app to change it. Other choices are notifications, play or pause, next track,
previous track, and any app on the phone. Turn off **Open palm first** to skip step 3, at the cost of
more accidental triggers.

Sweeping well:

- Rest the finger for a moment, then sweep it about the width of your hand and a half, quickly.
- Your hand travelling back is ignored for 2 seconds. To sweep the other way sooner, fold the finger first.
- A fist only means Home if your hand was open or out of view just before, because hands relax into fists.

On Xiaomi, Oppo, Vivo and Huawei phones, also allow pop-ups while running in the background, and exempt
the app from battery optimisation, or the system may block or stop it.

## Limits

- It only watches while the phone is on and unlocked.
- Android does not allow the camera to start by itself, so after a restart you open the app and tap Start.
- Another app using the camera takes it over. Watching resumes when that app lets go.
- A camera that is always on costs battery. With no hand in view the app checks 5 frames a second
  instead of up to 30 to keep that down.
- Next and previous page swipe across the middle of the screen, so they work where a finger swipe there
  would.
- It needs light. In a dark room the camera cannot see your hand.

## Privacy

Frames are turned into 21 points on the phone and dropped. Nothing is saved, and the app has no internet
permission, so nothing can be sent. The accessibility service asks for no events and no window content,
so it cannot read the screen or what you type.

## Building

Open the folder in Android Studio, or with the Android SDK installed:

    ./gradlew testDebugUnitTest
    ./gradlew assembleRelease     # app/build/outputs/apk/release/app-arm64-v8a-release.apk

## How it works

| File | Job |
|---|---|
| `HandWatchService` | Foreground service that owns the camera and the MediaPipe hand model |
| `Pose` | Names a hand shape from its 21 points |
| `SweepDetector` | Spots a pointed finger sweeping, and ignores the way back |
| `GestureEngine` | Decides if you meant it: palm first, hold still, let go before repeating |
| `ActionRunner` | Carries out the action |
| `NavigationService` | Accessibility service that presses Home, Back and Recents and swipes the screen |
| `StatusPill` | The small label shown over other apps |

The pose thresholds were measured on about 500 labelled photos. `PoseTest` replays their hand points, so
a change that makes fists look like pinches fails the build. `SweepDetectorTest` does the same with 2,000
shaky, randomly timed sweeps.
