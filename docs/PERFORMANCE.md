# T26 performance and reliability

Owner: product recovery. Use Android M2 API 31 on the development branch.

- [x] Inspect startup, scanner, image workers, storage, Room and reader paths.
- [x] Measure unmodified production code with PerformanceTest and runtime.sh.
- [x] Address demonstrated costs, preserve output and check cache bounds.
- [x] Compare equivalent fixtures, review CI and record hardware gaps in EXECUTION_STATE.

## Inspection

CameraX keeps the latest frame, gates analysis at 100 ms and closes proxies in finally.
Capture stages are removed on completion or failure. Enhancement uses a single Default
worker with cancellation checks. Perspective correction uses OpenCV warpPerspective.
Room indexes updatedAt and documentId/position, but allPages still observes the entire
library. Picture decodes on IO and logs thumbnail timings. The PDF reader uses lazy
rows/columns and width-keyed rendering on IO. Zoom changes can enqueue fresh renders.
Multi-page export streams JPEG objects, recycles page bitmaps and atomically moves a
validated file. No change to image quality, camera cadence or database schema planned.

## API 31 debug emulator results

[Baseline 9b06541](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50585215854)
passed the sweep but navigation timed out twice at 180 s. [24ca9d5](https://github.com/tahadeab-ai/aravision-ai/actions/runs/50586257019)
passed all jobs with a 270 s navigation allowance. See runtime-evidence/metrics.txt.
Each cell gives baseline / final. One run each, sequential fixtures repeating a
960 x 1280 text JPEG, A4 default export, 144 px thumbnail then 1080 px page sweep.
Render totals exclude PSS sampling and thumbnail lookup. PSS sampled after generation
and each page. VmHWM is cumulative process peak RSS, including earlier fixtures.

| Pages | Generate ms | Render ms | Max sampled PSS KiB | VmHWM KiB | First thumbnail reused |
|---|---|---|---|---|---|
| 1 | 163 / 129 | 111 / 29 | 122191 / 122703 | 222764 / 227548 | yes / yes |
| 8 | 293 / 258 | 248 / 317 | 174495 / 176055 | 274972 / 279760 | no / yes |
| 32 | 993 / 892 | 882 / 1045 | 193416 / 192253 | 294188 / 293960 | no / yes |

The verified gain is avoiding thumbnail rerender after page churn. Larger sweeps
rendered slower in this sample. No general speed or memory improvement established.
Output sizes matched (343517, 2149008, 8595425 bytes). Separate allocation-sized
LRUs reserve 1 of 16 MiB for widths up to 160 px, halved on low-RAM reader devices.
This can evict a full page sooner. Visible images and native PDF allocations are
outside the cache budget. Cancellation skips queued work and discards unpublished
results after native rendering returns. Tests exercise both budgets, close, cancellation
and temporary cleanup. Low RAM was forced in the test, not measured on hardware.

Final cold launch 1839 ms, post-swipe PSS 84892 KiB, RSS 191260 KiB. All six
gfxinfo frames were janky, too few to characterize navigation. Eight thumbnail
decodes took 1-2 ms each. Emulated camera analysis averaged 321.3 ms across 15
frames, maximum 1097.8 ms, exceeding the 350 ms freshness window on some frames.
No baseline comparison for these signals. See cold, memory, frames, thumbnails-ms
and analysis text artifacts. No isolated shutter, enhancement, warp, SQL or
recomposition timings. Repeat on physical devices at T28 with varied real scans,
rapid zoom, long sessions, low storage, cancellation and native memory pressure.
