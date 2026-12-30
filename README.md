# 3D Model Viewer (Android Screening Task)

A single-activity Kotlin Android app that loads and renders multiple `.glb` 3D models simultaneously in independent, draggable, resizable cards with isolated interaction modes and live 3D-to-2D projected part labels.

---

## 1. 3D Library Choice & Why

**Library:** [Google Filament](https://github.com/google/filament) (`filament-android`, `gltfio-android`, `filament-utils-android` `1.82.0`).

* **Low overhead for low-end devices:** Filament’s core is written in C++ (accessed via JNI) with minimal Java/Kotlin object churn, making it much lighter on 2–3 GB RAM devices than higher-level wrappers (e.g., SceneView/Compose).
* **Explicit lifecycle control:** Provides direct APIs to create and destroy `FilamentAsset`, `Scene`, `View`, `Camera`, `SwapChain`, and `Engine` instances when a model card is closed.
* **Built-in glTF/GLB support:** `gltfio` handles binary `.glb` loading, node hierarchies, and transforms (`TransformManager`), which we combine with a lightweight header parser (`GlbLabelParser`) to extract `extras.prop` labels from the `.glb` JSON chunk.

---

## 2. Main Performance Optimisations

1. **Dirty-flag rendering (`renderIfDirty`):** The `Choreographer` frame loop only renders a `ModelContainer` when its state has changed (drag, resize, rotate, zoom, or surface change), keeping idle GPU/CPU usage near zero.
2. **Shared Engine & Ubershaders:** A single `Engine`, `Renderer`, `UbershaderProvider`, `AssetLoader`, and `ResourceLoader` are shared across all model cards in `MainActivity`. Using `UbershaderProvider` avoids runtime JIT shader compilation stutters on weak CPUs when models are added.
3. **Post-processing disabled:** `filamentView.isPostProcessingEnabled = false` skips expensive tone-mapping/post-process passes to preserve frame rate on older mobile GPUs.
4. **Zero-allocation frame & draw paths:**
   * `ModelContainer` reuses pre-allocated `FloatArray` matrices/vectors (`viewMatrix`, `projMatrix`, `vpMatrix`, `worldTmp`, `vecIn`, `vecOut`) for per-frame 3D-to-2D label projection.
   * `LabelOverlayView` pre-allocates all `Paint` and `RectF` instances outside `onDraw()`.
5. **Lightweight Android Views UI:** Built with standard Android Views (`LinearLayout`, `FrameLayout`, `SurfaceView`) rather than Jetpack Compose to minimize memory footprint and layout overhead.
6. **Clean resource disposal:** Closing a card detaches its `UiHelper`, destroys its `SwapChain`, removes and destroys its `FilamentAsset`, `Scene`, `View`, `Camera`, `Light`, and `Skybox`.

---

## 3. Trade-offs Made

* **Per-card `SurfaceView` + `SwapChain` vs. single shared `SurfaceView`:** Giving each `ModelContainer` its own `SurfaceView` and `SwapChain` makes standard Android View dragging, resizing, and per-card dirty rendering straightforward, at the cost of holding one `SwapChain` per active model.
* **`isPostProcessingEnabled = false` + `UbershaderProvider`:** Trades visual polish (ACES tone-mapping, bloom, specialized JIT shaders) for predictable frame times and no shader-compile hitching on low-end hardware.
* **No heavy IBL skybox textures:** Uses a solid-color `Skybox` + directional light instead of large HDR cubemap textures to save RAM and texture memory.

---

## 4. What I Would Improve With More Time

* **Single shared `SurfaceView` with multiple Filament `View` viewports:** Render all active models in one `SwapChain` pass by mapping each card’s bounds to a `Viewport` rect, eliminating multi-`SurfaceView` compositing overhead.
* **Async `.glb` loading & buffer eviction:** Move asset reading/parsing off the main thread with a loading indicator and call `resourceLoader.evictResourceData()` right after upload.
* **Smart label placement:** Add screen-edge clamping and simple overlap avoidance in `LabelOverlayView` so nearby labels do not collide or clip outside the card.
* **Lightweight IBL lighting:** Add a small pre-filtered KTX IBL for better metallic/PBR material appearance.

---

## 5. Known Bugs & Limitations

* **Overlapping `SurfaceView` Z-ordering:** Because each card uses a `SurfaceView`, overlapping two cards can occasionally show `SurfaceView` Z-order/punch-through artifacts on some Android versions.
* **Fixed label offset:** `LabelOverlayView` places each label at a fixed offset from its projected anchor, so labels near the right or top edge of a card may clip.
* **Synchronous model load:** Tapping a model in the picker loads the `.glb` synchronously on the main thread, which may cause a brief pause on very slow storage.

---

## 6. Device(s) Tested On

* **[Device Model]** — [RAM, e.g., 2 GB / 3 GB], Android [Version] *(replace with your tested device details and observed FPS/memory from Android Studio Profiler)*
