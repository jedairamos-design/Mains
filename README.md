# Air Gestures

An Android app that watches the front camera and lets you use your phone by hand: point at the
screen and tap, go home, go back, switch apps, scroll, turn pages, open an app. It keeps working while other apps are open.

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
| Point one finger | Moves a circle around the screen |
| Dip that finger quickly, or touch it with your thumb | Taps where the circle is |
| Open hand, sweep right / left | Next page / previous page |
| Open hand, sweep up / down | Scroll down / scroll up |
| Fist | Home |
| Thumbs up | Back |
| Peace sign | Recent apps |
| Pinch, other fingers up | Open YouTube |

Tap a gesture in the app to change what it does. Other choices are notifications, play or pause, next track,
previous track, and any app on the phone. Turn off **Open palm first** to skip step 3, at the cost of
more accidental triggers.

Pointing well:

- The circle works like a mouse. It starts in the middle and moves as far as your finger moves, so about
  12 cm takes it from one side to the other. If you run out of room, fold your finger, move your hand
  back and point again: the circle waits where it was.
- If you overshoot buttons, set **Pointer speed** to Slow: 20 cm across instead of 12. Fast takes 8.
- To tap, keep the circle still for a moment, then dip your fingertip and bring it straight back. The tap
  lands where the circle was before the dip.
- If tapping is hard, turn on **Hold still to tap**.
- With **Pointer** off, a pointed finger sweeps, just like an open hand.

Sweeping well:

- Pause for a moment, then sweep your open hand a bit more than its own width, quickly.
- Your hand travelling back is ignored for 2 seconds, or until it has left the picture.
- A fist only means Home if you held your hand open, or had it out of view, just before. Hands relax
  into fists.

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
- It sees hands up to about a metre away.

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
| `SweepDetector` | Spots a hand sweeping, even when blur hides it halfway, and ignores the way back |
| `Pointer` | Turns a pointed finger into a place on the screen, and spots taps |
| `PointerOverlay` | The circle shown over everything |
| `GestureEngine` | Decides if you meant it: palm first, hold still, let go before repeating |
| `ActionRunner` | Carries out the action |
| `NavigationService` | Accessibility service that presses Home, Back and Recents and taps and swipes the screen |
| `StatusPill` | The small label shown over other apps |

The pose thresholds were measured on about 500 labelled photos. `PoseTest` replays their hand points, so
a change that makes fists look like pinches fails the build. `SweepDetectorTest` and `PointerTest` replay
moving hands as the model reads them from blurred frames, including the ones where it loses the hand.
