## Fixes/improvements

* [#3621] Fix `os.time()` being off by one hour
* [#3682] Add error handling to the `flash` OpenOS program
* [#3764] Fix left and right names being swapped in the Rack GUI
* [#3779] Fix `os.sleep(0)` causing `too long without yielding` (Ocawesome101)
* Fix `ConcurrentModificationException` in item tooltips (material costs) when NEI computes tooltips on multiple threads: made `ItemCosts` computations thread-safe (concurrent cache, recipe-list snapshots, graceful degradation instead of crashing the tooltip)
* Snapshot ore-dictionary lists before iterating in the manual image provider (same concurrent-modification hardening)
* (1.12) [#3774] Fix Jukebox driver (kebufu)

## List of contributors

asie, kebufu, Ocawesome101
