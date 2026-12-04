# FMHY Pocket 0.3
Unofficial Android directory companion for the FMHY wiki.

- Browse by category (Android / iOS, Gaming / Emulation, Adblocking / Privacy and so on), then section, then every link with its description.
- Fast RecyclerView lists, search (everywhere, or inside a category/section), picks-only filter, bookmarks.
- Links open in an in-app Chrome Custom Tab. Sites on FMHY's Unsafe Sites list are flagged and ask before opening.
- "Check if link works" on any resource, and "Check saved links" for bookmarks, marks dead links.
- Recently added resources show up after a refresh. Neon, Light and Terminal themes.

Data comes from the FMHY wiki pages on GitHub (fmhy/edit) and is refreshed from the app. Build via Actions > Build APK. Device behavior not yet tested.


## Flash library (v0.4)

A **Flash** tab holds a library of games you save from Flash sites listed in the directory.
Open a site in the built-in browser (Ruffle is injected automatically), start a game, and tap **Save game** when the button appears.
Saved games play offline with Ruffle and on-screen virtual keys (arrows, WASD, arrows only, or none; opacity adjustable).
You can also import a `.swf` file or add one from a direct link. Long-press a game to rename, change keys or delete it.

Limits: only the `.swf` is saved, so games that load extra files or need online features may not work, and some ActionScript 3 games are unsupported by Ruffle.
Ruffle is downloaded from npm during the CI build and is not committed.
