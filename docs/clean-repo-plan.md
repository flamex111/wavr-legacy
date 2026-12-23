# Clean wavr repository plan

Goal: a simple wavr repository with no fork badge and no old name anywhere
except the thank-you reference in THANK_YOU.md. Stars do not need to survive.

Why not in place: the old name is the Kotlin namespace in about 900 files
and about 856 paths. Renaming that safely is a tree move, and the current
repository is a fork, so the fork badge stays whatever the files say.

Steps, in order:

1. Rename the current repository to `wavr-legacy` (keeps every release and
   link working under the new name; GitHub redirects the old web links).
2. Create a fresh public repository named `wavr` under the same account.
3. Prepare a clean tree locally from the current branch head:
   - move `com/music/bitchord` to `com/music/wavr` in every module and
     rewrite package and import lines to match;
   - rename the application class, theme, log tags and user-visible strings
     to wavr; keep the installed package `com.music.wavr` unchanged so
     updates and data carry over;
   - keep compatibility surfaces working or migrate them deliberately:
     deep-link scheme, wear paths and backend hostnames are protocols, not
     names, and changing them breaks paired devices and backends;
   - the only place the old name remains is the thank-you reference.
4. Push the clean tree as the first commit of the new repository, then copy
   the build workflows in (workflow files need the account owner or the
   workflow permission; the app integration cannot write them).
5. Re-publish the latest phone, TV and desktop releases in the new
   repository, point the website and README download links at them, and
   enable GitHub Pages for the site.
6. Put a short note in `wavr-legacy` pointing to the new home, and leave it
   read-only. Do not press Compare and pull request or Sync fork anywhere.
