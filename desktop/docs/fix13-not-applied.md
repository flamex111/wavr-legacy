# The fix13 desktop patches are not in this build

Three patches under `fix13/` were written against a tree this branch no longer
matches. On a pristine checkout of `desktop-krishna` they fail at
`MpvVideoCore.kt:236`, `DesktopPlayerHost.kt:278` and `AndroidNowPlaying.kt:20`,
before any merge of newer work is involved.

Because the desktop build applies them with a strict `git apply` under
`bash -e`, one failed hunk aborted the whole job, so every other fix on the
branch went unbuilt. They are kept verbatim at `fix13/disabled/*.patch.orig`,
and each path in `fix13/` now carries a no-op patch that records this note
instead of failing.

What is missing from this build as a result:

- the real-video check that stops a catalogue track's still cover being offered
  as a video,
- keep-last-frame when a video ends,
- the video sync and lyric-timing pass.

Regenerate those three against the current tree and move them back to `fix13/`
to restore them.
