# EmuCoreX PS2 session integration in Lemuroid

Status: architecture checkpoint. This document records the app-side integration boundary; it does not claim a playable implementation.

## Audited Lemuroid baseline

- Working branch: `dimm/emucorex`.
- PS2 is already represented by `SystemID.PS2`.
- The current PS2 `GameSystem` configuration selects only `CoreID.ARMSX2`, exposes ARMSX2-specific options, and requires ARM64.
- The normal game path is `BaseGameActivity` → `BaseGameScreenViewModel` → `GameViewModelRetroGameView` → `GameLoader` → `GLRetroView`.
- `GameViewModelRetroGameView` assumes Libretro view data and Libretro lifecycle. EmuCoreX does not implement the Libretro ABI.
- The PS2 file scanner already recognizes common image extensions. That should remain shared and must not be duplicated in the EmuCoreX module.

## Required app-side shape

The new backend must be an explicit PS2 session implementation, not another fake Libretro core.

1. Keep the existing game library, scanner, metadata, BIOS discovery UI, and game selection in Lemuroid.
2. Add a PS2 backend choice at the PS2 system configuration level: ARMSX2 (existing) or EmuCoreX (new). Do not replace ARMSX2 or change other systems.
3. Route the selected EmuCoreX backend before constructing `GameViewModelRetroGameView`. A Libretro-only view model must never be initialized for EmuCoreX.
4. Add a dedicated Compose/Android game surface backed by a native `SurfaceView` or equivalent `SurfaceHolder`. Forward surface create/change/destroy with monotonically increasing generation IDs to the JNI runtime.
5. Implement a dedicated session owner with idempotent `start`, `pause`, `resume`, and `close` operations. Serialize all VM lifecycle changes and ensure shutdown completes before releasing the native surface.
6. Bridge Lemuroid input-device events and on-screen controls to the native pad API. Reset held inputs when focus is lost, a controller disconnects, or the session closes.
7. Integrate audio focus and Android lifecycle handling. Do not assume that the Libretro audio pipeline can carry the PCSX2 output.
8. Map save/load state and disc change to the EmuCoreX runtime only after confirming file paths, atomicity, and failure callbacks. Keep Lemuroid's existing save-state manager isolated until format compatibility is established.
9. Keep BIOS and game data user-owned. Resolve SAF content URIs to a stable readable path or file descriptor strategy supported by the native runtime; do not silently copy multi-gigabyte ISOs into cache.
10. Expose a clear failure state for unsupported ABI, missing BIOS, renderer startup failure, or native library load failure. A failed EmuCoreX launch must not fall through into ARMSX2 automatically without an explicit user-visible decision.

## Confirmed code-level blockers in the current Lemuroid branch

The following are confirmed in source and must be addressed before the native backend can launch:

- BaseGameActivity.onCreate() unconditionally constructs BaseGameScreenViewModel, registers it as a lifecycle observer, and calls loadGame(). Its UI/menu code also reads Libretro variables, disk count, audio state, and fast-forward state.
- BaseGameScreenViewModel eagerly constructs GameViewModelRetroGameView, GameViewModelInput, GameViewModelTouchControls, and GameViewModelSaves around the Libretro view. It returns GLRetroView from createRetroView() and registers the Libretro view as a lifecycle observer.
- GameLoader.load() first calls findLibrary() and expects the selected CoreID.libretroFileName to exist in the app's native library directory. It then loads BIOS checks, RomFiles, save RAM, and core variables. This cannot be used unchanged for EmuCoreX because the native library is not a Libretro core.
- The current CoreID enum stores a Libretro .so filename for every core. Adding an EmuCoreX enum entry there would incorrectly route it through the Libretro loader unless the backend boundary is refactored.
- The Lemuroid storage layer can return RomFiles.Standard or RomFiles.Virtual; virtual entries contain a path and an open ParcelFileDescriptor. EmuCoreX's runtime API currently exposes StartVm(std::string path, ...), not a file-descriptor launch API. Direct SD-card/SAF launching therefore needs a deliberate path/descriptor adapter and lifetime management; do not claim direct loading until tested.
- Activity lifecycle and input methods in BaseGameActivity forward events to the Libretro-backed view model. The native session needs its own input routing, pause/resume, save-on-background, and shutdown ordering.

### Required app integration decision

Do not add EmuCoreX to CoreID as if it were a Libretro shared library. Introduce a backend discriminator/session contract at the PS2 launch boundary. Either refactor the shared game activity/view model to create only the selected backend, or add a dedicated EmuCoreX activity that reuses only backend-neutral library/storage services. The existing ARMSX2 route must remain unchanged. Keep save-state formats separate until compatibility is proven.

## Native runtime boundary

The audited EmuCoreX runtime owns a VM thread and exposes operations for initialization, data-root configuration, native surface attachment, VM start/stop, pause/resume, disc change, save states, memory cards, pad input, and performance metrics. The Lemuroid adapter should wrap those operations behind a project-owned JNI API; it must not import EmuCoreX's Compose screens, Firebase services, app package, or unrelated application features.

## Hardware policy

- Leve: native resolution, conservative renderer settings, low optional effects, bounded worker threads.
- Equilíbrio: moderate resolution and balanced renderer/thread settings.
- Pesado: higher internal resolution and optional enhancements only when GPU and thermal headroom permit.

Detect Adreno/Mali from actual Android GPU/driver capabilities, with a safe unknown-GPU fallback. Profiles are presets, not guaranteed frame rates. The Galaxy M23 / Adreno 619 remains a compatibility/performance test target; do not promise 60 FPS for all PS2 titles.

## Implementation gates

- [x] Resolve and pin the vendored PCSX2 source layout, Oaknut headers, required static libraries, and upstream PCSX2 hash guards.
- [x] Add a manual CI workflow for 4 KiB and 16 KiB ARM64 native validation; execution is still pending.
- [ ] Produce a reproducible standalone ARM64 native build before touching the Lemuroid game activity.
- [ ] Validate BIOS boot, one legally dumped game, audio, input, surface recreation, pause/resume, shutdown, and crash recovery.
- [ ] Add the app-side backend routing and native session surface.
- [ ] Verify ARMSX2 and all non-PS2 systems remain unchanged.
- [ ] Test Adreno and Mali devices; profile thermals, memory, and frame pacing.
- [ ] Produce and install-test APK/AAB before creating a tag or release.

## Current status

No app-side runtime code has been added. The app-side loader/session blockers above are confirmed from the current source. The native validation workflow exists in LemuroidCores but has not yet run. This document is an integration contract to prevent routing a non-Libretro engine through the existing Libretro-only lifecycle.
