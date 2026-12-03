# RoyaleAI — Advisor-only product scope and implementation plan

Date: 2026-12-04
Branch: `cv/litert-detector-spike`

## Product decision

RoyaleAI is an **in-game analysis assistant**. It observes the user's screen and provides tactical recommendations. It must not tap cards, swipe, place troops, or otherwise control gameplay.

The assistant must distinguish observed facts from estimates and recommendations. Unknown or occluded information stays unknown; it must never be silently guessed.

## User's current eight-card deck

| Card | Type | First perception target |
|---|---|---|
| Giant | Troop | Detect deployed unit; identify side and lane |
| Prince | Troop | Detect deployed unit; identify side and lane |
| Bomber | Troop | Detect deployed unit; identify side and lane |
| Mega Minion | Troop | Detect deployed unit; identify side and lane |
| Lumberjack | Troop | Detect deployed unit; identify side and lane |
| Zap | Spell | Detect cast event and impact/effect region over time |
| Fireball | Spell | Detect cast/projectile/impact event over time |
| Rage | Spell | Detect cast and persistent effect region over time |

This is the initial deck contract, not a claim that the current model recognizes all eight cards.

## Reuse existing Android work

The current branch already contains:
- MediaProjection-based screen capture and a latest-frame path;
- arena calibration and normalized crop/coordinate helpers;
- a LiteRT model inspector;
- YOLO output validation/decoding scaffolding;
- dataset audit, annotation, export, and training utilities.

Do not rewrite these pieces without first checking their current tests and behavior. Do not connect a model until its actual input/output tensor contract, class order, preprocessing, coordinate mapping, and license/provenance are verified.

## Implementation phases

### Phase 1 — Reliable observation
1. Capture only the newest frame; discard stale frames.
2. Carry monotonic capture time, frame sequence, dimensions, orientation, and calibration version with each frame.
3. Require a validated arena calibration; fail closed if the arena is not calibrated.
4. Crop the arena and verify coordinate mapping against real POCO X5 screenshots in more than one screen state/orientation.
5. Show capture status and frame age in the app.

Acceptance: repeatable arena crop and correct coordinate round-trip tests; no stale-frame backlog; no false claim that detection is active.

### Phase 2 — Deck perception
1. Audit available datasets and candidate models for the five troop classes.
2. Keep spells separate: Zap, Fireball, and Rage need temporal event/effect annotations, not just card-art classification.
3. Train/evaluate on held-out matches grouped by match/session to prevent adjacent-frame leakage.
4. Export an offline LiteRT model only after checking rights and tensor metadata.
5. Benchmark CPU first on Snapdragon 695; record latency, memory, thermal behavior, and per-class precision/recall.

Acceptance: report per-card metrics and uncertainty. A model that misses the agreed evaluation threshold remains experimental and must not power confident tactical advice.

### Phase 3 — Game-state tracking
Maintain a timestamped state containing:
- detected units, side, lane/zone, confidence, and last-seen time;
- player's visible hand and elixir estimate;
- opponent played-card history and estimated cycle/elixir, with uncertainty;
- tower state only when reliably visible.

Use temporal confirmation to reduce flicker. Expire old observations instead of treating them as current.

### Phase 4 — Tactical coach
Start with transparent rules, not an opaque learned policy:
- classify immediate threats and lane pressure;
- list viable defensive responses from the user's current hand and estimated elixir;
- suggest a next move with a short reason;
- show confidence and the observations behind each suggestion;
- say "not enough information" when the screen is ambiguous.

No gameplay input or automated placement is part of this product scope.

## External project reuse

TowerLogic is a useful desktop research reference for hand recognition, field detection, normalized game state, and policy scoring. It is not a drop-in Android component: its README describes a Python desktop/emulator stack and ONNX Runtime. Review its license and model/data provenance before copying code or assets.

CR Vision is another useful reference for temporal troop tracking, opponent elixir estimation, card-cycle tracking, and match-state handling; its README describes a macOS/Quartz + emulator workflow and says its weights are not tracked. Treat it as a design reference, not an Android-ready dependency.

## Immediate next engineering task

Audit the existing capture/calibration/frame-packet implementation and tests on this branch. Fix any missing frame metadata or calibration invalidation first. Only after that, integrate a verified offline detector. Do not claim a working live advisor or POCO X5 validation until those tests are actually run.
