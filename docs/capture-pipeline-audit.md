# Live Capture Pipeline Audit

Branch: `cv/litert-detector-spike`

## Current implementation (verified from source)

Reviewed:
- `app/src/main/java/com/royaleai/assistant/ScreenCaptureService.kt`
- `app/src/main/java/com/royaleai/assistant/MainActivity.kt`
- `app/src/main/java/com/royaleai/assistant/LatestFrameMailbox.kt`

The current path is:

1. Android MediaProjection mirrors the entire display into an RGBA_8888 ImageReader.
2. The service exports at most one frame every 500 ms (nominally 2 FPS).
3. Each exported frame is resized to at most 640 pixels wide, preserving aspect ratio, then JPEG-compressed at quality 75.
4. The JPEG is broadcast to MainActivity.
5. MainActivity keeps only the newest pending JPEG, decodes it on a single worker, and retains the latest Bitmap.
6. No arena crop, detector preprocessing, LiteRT model invocation, postprocessing, or tactical perception output is currently connected to this path.

The UI correctly reports that live troop detection is not active.

## Engineering risks to resolve before detector integration

### 1. Full-display input is not a stable model input

The frame includes status/navigation/system UI and potentially overlays, not just the Clash Royale arena. The arena's pixel bounds vary with device aspect ratio, display cutouts, game UI mode, and orientation. A fixed crop guessed from one screenshot would be unsafe.

**Requirement:** determine the arena rectangle from a real POCO X5 gameplay capture and store it as normalized coordinates relative to the captured frame. Validate the rectangle on multiple captures, including both lanes and all arena edges. If calibration is not reliable, fail closed and report that the arena is not calibrated; do not silently infer positions from the whole screen.

### 2. Frame metadata is incomplete at the consumer boundary

The service broadcasts width and height, but MainActivity currently ignores those extras and decodes dimensions from the JPEG. There is no capture timestamp or sequence identifier, so future inference cannot reliably reject stale results or measure end-to-end latency.

**Requirement:** carry width, height, monotonic capture timestamp, and monotonically increasing frame sequence alongside the JPEG. Preserve the metadata through the latest-frame mailbox and include it in detector results.

### 3. Orientation and display changes need explicit handling

The VirtualDisplay and ImageReader are created from display metrics once when the service starts. A display rotation or size change can invalidate assumptions about frame dimensions and arena calibration.

**Requirement:** detect display configuration changes, recreate capture resources safely, and invalidate/reload the arena calibration whenever the effective frame geometry changes.

### 4. The 2 FPS export rate is a prototype setting, not a validated target

The 500 ms interval reduces work but may miss fast troop placements and short-lived visual states. Raising the rate without profiling can increase CPU, memory bandwidth, battery use, and thermal load on Snapdragon 695.

**Requirement:** benchmark end-to-end capture, preprocessing, inference, and postprocessing on the target POCO X5. Choose the export cadence from measured latency and thermal behavior; use a one-slot/latest-frame policy so old frames are dropped rather than queued.

## Required detector input contract

The future detector worker should receive an immutable frame packet containing:

- JPEG or owned pixel buffer;
- source frame width and height;
- monotonic capture timestamp;
- frame sequence number;
- orientation / effective display geometry;
- validated normalized arena rectangle and calibration version.

The worker must:
1. reject stale packets;
2. crop the validated arena rectangle before model preprocessing;
3. resize/normalize exactly as required by the selected model;
4. run one inference worker with bounded memory and no FIFO backlog;
5. map detections from model coordinates back to full-frame normalized coordinates;
6. attach confidence and frame sequence to every result;
7. never convert low-confidence or unknown classes into asserted troop identities.

## Next implementation gates

1. Obtain representative POCO X5 gameplay screenshots/captures and validate arena bounds across orientations and screen states.
2. Implement and unit-test a normalized arena crop/coordinate transform using those measured bounds.
3. Add timestamp and sequence metadata to capture packets.
4. Only then connect a licensed, evaluated model through LiteRT and benchmark CPU first, then GPU if supported and beneficial.

No model weights or third-party game assets are included by this audit. This document records source inspection and implementation requirements; it does not claim that inference or an APK build has been completed.
