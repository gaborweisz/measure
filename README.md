# Measure

Measure is an Android app that measures flat objects in millimetres from a single photo. Lay the object next to a bank card (or a known coin) and take one photo. By default the app measures only the object's outer outline: circles by diameter, rectangles by width and height, and other shapes by their bounding box. Reflections, printing, cracks and holes inside the object are ignored. Turn off **Outline only** in Settings to also measure every hole or cut-out and see where each one sits. For rings it can add the ring size in US, EU/ISO and UK sizes.

Everything runs on the phone. Photos never leave the device.

## How it works

1. Place the object flat next to a bank card on a plain, matte surface. White paper works best.
2. The live camera view checks that the card is detected, the phone is roughly parallel to the surface, and the image is sharp.
3. After capture, the app removes lens distortion and fits the card's outer edges to sub-pixel precision. Printing, the chip or a coloured border near the edge are not mistaken for the edge. It then maps the photo to a flat, metric view of the surface.
4. The object is segmented. In outline-only mode, small notches in the edge (for example from glare) are closed and everything inside the outline is filled. Each shape is classified and measured, and the results are drawn on the photo with an accuracy estimate.
5. Because the object's top edge is closer to the camera than the surface, the measurement is corrected for the object's height, measured from the card's top face (0.76 mm). Set **Object height** in Settings to the object's real thickness, or 0 for paper-thin items. The default is 2 mm.

Ring sizing always measures the inner hole, even when **Outline only** is on.

Scale references:

- **Bank card (default):** any ISO/IEC 7810 ID-1 card (85.60 × 53.98 mm). The target is ±0.25 mm on dimensions up to 25 mm.
- **Coin (fallback):** euro, US dollar or Hungarian forint coins. These are less accurate.

The full product specification is in [`app/spec/Measure — Android App Specification.md`](app/spec/).

## Project structure

| Module | What it contains |
| --- | --- |
| `core` | Pure Kotlin/JVM measurement logic: geometry (homography, fits, polygons, leveling), shape classification, object measurement, reference sizes, ring sizing, units, uncertainty and CSV export. It has no Android dependencies, so it is unit-tested on the JVM. |
| `app` | The Android app: Jetpack Compose UI, CameraX capture, OpenCV-based vision (card and coin detection, segmentation), tilt sensor, Room history, DataStore settings and Hilt DI. |

## Tech stack

Kotlin 2.0 · Jetpack Compose (Material 3) · CameraX · OpenCV · Hilt · Room · DataStore · kotlinx.serialization

- `minSdk` 26, `targetSdk` / `compileSdk` 35
- Java 11 bytecode
- Android Gradle Plugin 8.9

## Building

Open the project in Android Studio, or use Gradle from the command line:

```sh
./gradlew :app:assembleDebug        # build the debug APK
./gradlew :app:installDebug         # install on a connected device
```

## Testing

```sh
./gradlew :core:test                    # measurement-logic unit tests (JVM)
./gradlew :app:testDebugUnitTest        # app unit tests
./gradlew :app:connectedAndroidTest     # instrumented tests (needs a device or emulator)
```

The `core` tests use synthetic images and contours to check measurement accuracy, shape classification, object selection, leveling and handling of shiny objects.

## Localization

The app is available in English and Hungarian.
