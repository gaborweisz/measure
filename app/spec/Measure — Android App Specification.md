# Measure — Android App Specification

Nov 30, 2026 · @Gabor

## Overview

Measure is an Android app that turns one photo of any flat object into exact dimensions, in millimetres. It measures the object's outer outline and every hole or cut-out inside it: a square plate with a round hole gives the square's width and height, the hole's diameter, and where the hole sits. A ring is one example of this, with ring size added on request.

A single photo has no built-in scale, so every measurement is anchored to a reference of known size lying in the same shot. The reference is a standard bank card (85.60 × 53.98 mm, ISO/IEC 7810 ID-1), which almost everyone has; nothing needs to be printed.

**Goals**

- Any flat object up to 150 × 150 mm, from one photo: its outline plus every hole or cut-out inside it.
- Each shape measured the way people describe it: circles by diameter, rectangles by width and height, other shapes by their bounding box.
- Where each hole sits: centre offsets from the outline and the narrowest wall between hole and edge.
- Optional ring sizing: for a ring, the inner diameter converted to US, EU/ISO and UK sizes.
- ±0.25 mm on dimensions up to 25 mm (such as a ring's inner diameter), using a bank card as reference.
- Works fully offline; photos never leave the phone.

**Non-goals (v1)**

- Non-flat objects (e.g. a cup or a box); v1 measures flat and low objects only, lying on a surface.
- Depth or thickness of the object (the third dimension).
- Measuring large objects, rooms, or anything without a reference in the frame.
- iOS version, cloud sync, user accounts.
- Payments, ads or in-app purchases: v1 is a free app with all features included.

## User flow

The user goes from opening the app to a result in under 30 seconds, with one tap to capture.

1. **Start**: tap Measure. No mode choice is needed; the app finds the shapes itself. A "Ring size" switch adds ring sizes to the result.
2. **Prepare the scene**: place the object flat next to a bank card on a plain, matte surface, ideally a sheet of white paper. A one-time tutorial shows how.
3. **Frame the shot**: the live camera view shows guides. The app checks, in real time:
   - the card is fully visible and detected (green outline);
   - the phone is held roughly parallel to the surface (tilt under 10°, from the accelerometer);
   - the image is sharp and well lit.
4. **Capture**: the shutter is enabled only when all checks pass. Optional auto-capture fires after 1 second of stable framing.
5. **Analyse**: on-device processing takes under 2 seconds and shows a progress indicator.
6. **Review result**: the photo is shown with the outline and each hole labelled (A, B, C…) and dimension lines drawn on them. Below, a list gives each shape's type and dimensions with an accuracy estimate (e.g. B: circle, Ø 12.4 mm ±0.2), plus hole positions.
7. **Adjust if needed**: tap a shape to hide it, change its type (e.g. treat as circle), or drag edge handles to correct the outline; values update live.
8. **Save or share**: save to history with an optional name, or share the annotated image and values.

## Measurement approach

The app maps image pixels to millimetres on the surface plane using a known reference, then measures the object's outline in that flattened, metric image.

**Scale reference options**

| Reference | How it is detected | Expected accuracy | When to use |
| --- | --- | --- | --- |
| Bank card (85.60 × 53.98 mm) | All four edges fitted as straight lines to sub-pixel precision; corners from their intersections | ±0.15–0.25 mm | Default, and the reference for ring sizing |
| Coin of a known type (user picks currency and coin) | Circle fit to the coin's rim | ±0.3–0.5 mm | Fallback when no card is at hand |
| AR depth (ARCore) | Plane + depth estimate | ±2–10 mm | Not used in v1; too coarse for small objects |

Card detection uses the full length of the straight edges, not just the corners. That gives hundreds of edge points per side and makes the scale robust to the card's rounded corners and worn edges. Any ID-1 card works (bank, ID, loyalty, transport card), face up or face down.

**Card privacy**: the card's face is detected and blurred before any image is saved or shared, so card numbers are never stored. Processing happens only in memory on the phone.

**Supported coins**: euro, US dollar and Hungarian forint. The user picks the currency once in Settings and taps the coin in the frame; the app suggests the most likely coin from its size relative to the image and its colour (e.g. bimetallic €1 / €2 / 100 Ft).

| Currency | Coin | Diameter (mm) |
| --- | --- | --- |
| Euro | 1 cent | 16.25 |
| Euro | 2 cent | 18.75 |
| Euro | 5 cent | 21.25 |
| Euro | 10 cent | 19.75 |
| Euro | 20 cent | 22.25 |
| Euro | 50 cent | 24.25 |
| Euro | €1 | 23.25 |
| Euro | €2 | 25.75 |
| US dollar | 1 cent (penny) | 19.05 |
| US dollar | 5 cent (nickel) | 21.21 |
| US dollar | 10 cent (dime) | 17.91 |
| US dollar | 25 cent (quarter) | 24.26 |
| US dollar | 50 cent (half dollar) | 30.61 |
| US dollar | $1 (golden dollar) | 26.49 |
| Hungarian forint | 5 Ft | 21.2 |
| Hungarian forint | 10 Ft | 24.8 |
| Hungarian forint | 20 Ft | 26.3 |
| Hungarian forint | 50 Ft | 27.4 |
| Hungarian forint | 100 Ft | 23.8 |
| Hungarian forint | 200 Ft | 28.3 |

All diameters were checked on 30 November 2026 against the issuers' official specifications: [ECB euro coin common sides](https://www.ecb.europa.eu/euro/coins/common/html/index.en.html), [US Mint coin specifications](https://www.usmint.gov/learn/coins-and-medals/circulating-coins/coin-specifications) and [MNB circulating coins](https://www.mnb.hu/bankjegy-es-erme/ermeink). Both 100 Ft versions (older steel-based and 2019 copper-alloy) are 23.8 mm. Worn coins can be up to about 0.1 mm smaller, which is part of why the coin is only a fallback.

**Processing pipeline**

1. **Undistort**: remove lens distortion using the camera's intrinsics (Camera2 `LENS_INTRINSIC_CALIBRATION` and `LENS_DISTORTION`; fallback to a per-device profile).
2. **Detect reference**: find the card's four edges and corners (or the coin's rim).
3. **Rectify**: compute a homography from reference corners to their real-world positions and warp the image to a top-down view at a fixed scale (e.g. 20 px per mm). This removes perspective from a slightly tilted phone.
4. **Segment object**: separate the object from the background inside the measurement area. Classic approach: adaptive threshold + edge detection + morphology; for difficult cases (shiny metal, low contrast) a small on-device segmentation model (e.g. a TFLite / LiteRT U-Net) refines the mask.
5. **Extract contours**: take the largest contour as the object outline and keep the contour hierarchy, so every hole inside it is found too.
6. **Measure**: classify each shape (circle, rectangle, polygon, irregular) and measure it as described in Shapes and holes. The object's overall width and height come from the outline's minimum-area bounding rectangle (width = longer side), optionally aligned to the card's edges.
7. **Estimate uncertainty**: combine reference fit error, edge sharpness and pixel scale into a ± value shown with each result.

&#91;embedded content: measurement pipeline · 1 quality gate, every shape measured\]

A photo that fails the quality checks loops back to capture with a reason; only a passing photo produces numbers, one set per shape found.

**Height-above-plane correction**: the object's top edge sits above the surface the card lies on, so it looks slightly larger. For a 3 mm tall object shot from 250 mm, that is about 1.2% too large. The app corrects this with a factor of (d − h) / d, where d is the camera distance (known from the homography) and h is the object's height (default 2 mm, editable).

## Shapes and holes

The app measures every closed edge it finds on the object: the outer outline and each hole or cut-out inside it. Each one is classified and measured the way people describe it, so a square plate with a round hole reads as "square 40 × 40 mm, circle Ø 12.4 mm, centred".

**Detection**

1. Segment the object in the rectified image.
2. Read the contour hierarchy: the outermost contour is the outline (A); contours inside it are holes (B, C…). A separate part lying inside a hole is reported as its own object.
3. Refine every edge to sub-pixel accuracy.
4. Classify each shape by fitting the candidate models below and keeping the simplest one whose fit error is under 0.1 mm. The user can override the type on the result screen.

| Shape | How it is fitted | Dimensions reported |
| --- | --- | --- |
| Circle | Least-squares ellipse fit; both axes within 0.3 mm | Diameter; roundness if the axes differ |
| Ellipse / oval | Least-squares ellipse fit | Major and minor axis |
| Rectangle / square | Four straight edges fitted as lines, near-right corners; rounded corners allowed | Width, height, corner radius |
| Regular polygon (e.g. hexagon) | Polygon approximation, equal sides | Number of sides, across flats, across corners |
| Slot (rounded ends) | Two parallel lines + two arcs | Length, width |
| Irregular | No model fits | Width and height of the minimum-area bounding box, area, perimeter |

**Positions** (for every hole)

- Centre offset from the outline's centre, measured along the outline's own axes (x and y), plus distance to each edge for rectangular outlines.
- Narrowest wall: the shortest distance between the hole's edge and the outer edge.
- Centre-to-centre distance between holes, when there are several.
- "Centred" label when a hole's centre is within 0.1 mm of the outline's centre.

**Example: square plate with a round hole**

| Label | Shape | Dimensions |
| --- | --- | --- |
| A | Square (outline) | 40.0 × 40.0 mm |
| B | Circle (hole) | Ø 12.4 mm; centred; narrowest wall 13.8 mm |

**Capture rules**

- The object lies flat next to the card, 2–3 cm away, not touching it.
- The surface contrasts with the object (dark object on white paper, light object on dark paper), so holes show clean background.
- The phone is held directly above the object at 20–30 cm (the app shows a distance hint).

**Why viewing straight down matters**: a hole's visible outline is its narrowest opening, which is the value that matters for fit (a pin through the hole, a finger through a ring). The outer outline is seen at the object's top surface, so the height-above-plane correction applies to it (default object height 2 mm, editable).

### Ring sizing (optional)

With the "Ring size" switch on, the app expects a round outline with one round hole and converts the hole's diameter d (the inner diameter) into ring sizes. Band width = (outer − inner) / 2.

| System | Rule | Example: d = 17.3 mm |
| --- | --- | --- |
| EU / ISO 8653 | inner circumference in mm = π × d | 54.5 → size 54.5 |
| US / Canada | (d − 11.63) / 0.8128, rounded to the nearest 0.25 | 7 |
| UK / Australia | lookup table by circumference | N½ |

One US size step is about 0.81 mm of diameter, and a quarter size is about 0.2 mm. At ±0.25 mm the app can name the size to within about a quarter size; when a measurement falls within 0.1 mm of a size boundary, it shows both neighbouring sizes.

## Accuracy and error handling

The app must never show a confident number from a bad photo: every result carries a ± estimate, and photos that fail checks are rejected with a clear reason.

**Accuracy targets** (95% of measurements, on supported devices, good lighting)

| Case | Reference | Target |
| --- | --- | --- |
| Features up to 25 mm (a hole, a small outline, a ring) | Bank card | ±0.25 mm |
| Object up to 150 mm | Bank card | ±0.4 mm or ±0.5%, whichever is larger |
| Object up to 150 mm | Coin | ±0.5 mm or ±1%, whichever is larger |
| Repeatability (same object, 5 photos) | Bank card | spread under 0.1 mm |

**Checks and messages**

| Problem detected | Message to the user |
| --- | --- |
| Reference not found or partly hidden | "Make sure the whole card is in the picture and not covered." |
| Phone tilted more than 10° | "Hold the phone flat, parallel to the table." |
| Image blurry (low edge sharpness) | "Hold still, or tap to focus on the object." |
| Too dark or strong glare on the object | "Move to even light; avoid direct lamps or sun." |
| Object touches the image edge or the reference | "Move the object fully inside the measurement area." |
| Several objects found | Ask the user to tap the one to measure. |
| Outline or hole edge unclear (low contrast) | "Use a surface that contrasts with the object, e.g. white paper under a dark object." |
| Estimated error above target | Show the result greyed out with "Low confidence: retake recommended." |

**Tips built into the app**: use matte, diffuse light (e.g. near a window, no direct sun); for shiny metal objects, a sheet of white paper held above the object softens reflections.

## Screens

Five screens cover v1; the camera and result screens carry most of the experience.

| Screen | Contents | Key actions |
| --- | --- | --- |
| Home | Measure button, Ring size switch, recent measurements, short how-to with a card | Start measuring, open history |
| Camera | Live preview, reference outline overlay, tilt level indicator, check badges (reference, level, sharp, light), shutter | Capture, toggle auto-capture, switch reference type, help |
| Result | Annotated photo with the outline and holes labelled A, B, C… and dimension lines; per shape its type and dimensions with ±; hole positions; ring sizes when the switch is on | Adjust outline, change units (mm / cm / inch), save, share, retake |
| History | List of saved measurements with thumbnail, name, date, main values | Open, rename, delete, export CSV |
| Settings | Default reference (card or coin type), units, ring size system, object height defaults, language, privacy info | Pick coin currency, replay tutorial |

**Accessibility**: values readable by TalkBack; check badges use icons plus text, not colour only; minimum touch target 48 dp.

**Languages**: English is the default; Hungarian is fully supported. The app follows the phone's language and can be switched manually in Settings. All text lives in Android string resources (`values/` and `values-hu/`), with numbers and units formatted for the locale (e.g. 17,3 mm in Hungarian). For a Hungarian locale the ring size system defaults to EU / ISO.

## Technical architecture

A native Kotlin app with all image processing on the device; no server is needed.

| Layer | Choice | Notes |
| --- | --- | --- |
| Language / UI | Kotlin, Jetpack Compose, Material 3 | Single-activity app |
| Camera | CameraX (ImageCapture at full resolution, ImageAnalysis for live checks) | Camera2 interop to read lens intrinsics and distortion; fixed focus after tap |
| Computer vision | OpenCV for Android 4.x | ChArUco detection (objdetect), homography, contours, sub-pixel corners, ellipse fit |
| Segmentation model | LiteRT (TensorFlow Lite) U-Net, about 2–5 MB, GPU delegate | Trained on objects and rings photographed next to cards; fallback to classic CV |
| Sensors | Accelerometer / rotation vector | Tilt indicator and capture gating |
| Storage | Room database + app-private image files | History; nothing leaves the device unless shared |
| Architecture | MVVM, Kotlin coroutines, Hilt | Measurement engine as a pure Kotlin/C++ module, testable without Android |

**Platform**: minimum Android 8.0 (API 26), target the latest API. Rear camera with autofocus and at least 12 MP required.

**Performance**: live checks at 10+ fps on preview frames; full analysis under 2 s on a mid-range phone (e.g. Snapdragon 7-series).

**Permissions**: Camera only. Storage access only through the system share sheet and file picker.

**Measurement engine interface** (core module)

- Input: full-resolution image, camera intrinsics, reference type, object height, ring sizing on or off.
- Output: a list of shapes (outline A, holes B, C…), each with its type, contour, dimensions and ± uncertainty per value; hole positions and wall thicknesses; overall width and height; ring sizes if requested; list of quality warnings.

## Testing

Accuracy is proven against objects measured with a digital caliper (0.01 mm resolution), not by eye.

- **Reference set**: 30 flat objects (plates with round and square holes, washers, gaskets, brackets with several holes, coins, keys, gauge blocks) and 20 rings in sizes US 4–13, including shiny, matte, wide, thin and comfort-fit bands; also steel ring-sizer mandrel gauges as ground truth.
- **Device matrix**: at least 6 phones across 3 makers and price tiers.
- **Conditions**: daylight, warm indoor light, low light; tilt 0°, 5°, 10°; distance 20–40 cm.
- **Pass criteria**: the accuracy targets above met for 95% of captures; no confident (non-greyed) result outside 2× the target.
- **Automated tests**: the measurement engine runs on a stored image set in CI, so any algorithm change shows its accuracy impact.

## Milestones

1. **Prototype**: engine on stored photos with a bank card; general mode width and height.
2. **Shapes and holes**: hole detection, shape classification, hole positions, ring size conversion, accuracy study on the reference set.
3. **App MVP**: camera screen with live checks, result screen, history.
4. **Coin reference**, segmentation model for shiny objects, outline adjustment.
5. **Beta** on the device matrix, then release.

## Open questions

- [ ] Which ring size systems are needed beyond US, EU and UK (e.g. Japan, Switzerland)?
