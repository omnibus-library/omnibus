-- Audio coverage beside text coverage (`coverage`): the share of a map's
-- audio, in 30-second stretches, holding a matched word. A run is judged on
-- both, and a ready map under 90% text coverage is abridged. NULL for a map
-- made before it was measured.
ALTER TABLE omnisync_maps ADD COLUMN audio_coverage REAL;
