# Digest migration boundary

V6 rejects new inserts with missing digest fields. V5 shape constraints continue to enforce version 1 and 32-byte digests. Existing legacy records are preserved, not silently backfilled, and remain UNVERIFIED_LEGACY. Apply migrations before starting the matching application; older writers that omit digests are incompatible. The trigger does not prove digest correctness or prevent a privileged owner disabling it. Runtime writers remain trusted; verification and independent checkpoints are separate controls.
