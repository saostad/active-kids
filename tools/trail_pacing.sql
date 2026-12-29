-- Capture a steady section of play on the game phone with the TV connected.
-- adb shell perfetto -o /data/misc/perfetto-traces/trail -t 12s -b 48mb -a com.activekids gfx view
-- adb pull /data/misc/perfetto-traces/trail
-- trace_processor query trail -f tools/trail_pacing.sql
--
-- BufferTX counts pending buffer transactions. Count only falling edges, once per
-- layer, excluding the first incomplete interval. These are compositor timings,
-- not app submissions or measurements of the panel's physical scanout.
WITH samples AS (
    SELECT t.name AS layer, c.track_id, c.ts,
           c.value - lag(c.value) OVER (PARTITION BY c.track_id ORDER BY c.ts) AS change
    FROM counter c JOIN counter_track t ON c.track_id = t.id
    WHERE t.name LIKE 'BufferTX%SurfaceView%'
), frames AS (
    SELECT layer, track_id, ts,
           (ts - lag(ts) OVER (PARTITION BY track_id ORDER BY ts)) / 1e6 AS ms
    FROM samples WHERE change < 0
)
SELECT layer, count(ms) AS intervals,
       round(count(ms) * 1e9 / (max(ts) - min(ts)), 2) AS fps,
       round(percentile(ms, 50), 2) AS median_ms,
       round(percentile(ms, 95), 2) AS p95_ms,
       round(percentile(ms, 99), 2) AS p99_ms,
       round(max(ms), 2) AS worst_ms,
       sum(ms > 25) AS gaps_over_25ms
FROM frames GROUP BY track_id HAVING count(ms) > 0;
