# FMHY Pocket 0.3
Unofficial Android directory companion for the FMHY wiki.

- Browse by category (Android / iOS, Gaming / Emulation, Adblocking / Privacy and so on), then section, then every link with its description.
- Fast RecyclerView lists, search (everywhere, or inside a category/section), picks-only filter, bookmarks.
- Links open in an in-app Chrome Custom Tab. Sites on FMHY's Unsafe Sites list are flagged and ask before opening.
- "Check if link works" on any resource, and "Check saved links" for bookmarks, marks dead links.
- Recently added resources show up after a refresh. Neon, Light and Terminal themes.

Data comes from the FMHY wiki pages on GitHub (fmhy/edit) and is refreshed from the app. Build via Actions > Build APK. Device behavior not yet tested.


## Flash library (v0.6)

The **Flash** tab lists every site in FMHY's Gaming > Browser Games > Multi-Game Sites.
Open a site in the in-app browser and scroll: game-page links are detected automatically (duplicates dropped) and a **Games N** pill counts them. Tap it for a searchable grid with thumbnails.
Tap a game and the app loads its page in the background with Ruffle injected, catches the `.swf`, saves it to your library and offers to play it. If you are already on a game page, **Save game** does the same.
Saved games play offline with on-screen virtual keys. You can also import a `.swf`, add one from a link, or open a site by address.

Limits: game links are found with a generic heuristic, so some sites may need a few scrolls or may not be detected. Only the `.swf` is saved, so games that need extra files or online features may fail, and HTML5-only games have no `.swf` to fetch.
Ruffle is downloaded from npm during the CI build and is not committed.

## Offline copies of HTML5 games (v0.7)

In the in-app browser, open a game page and tap **Offline save**. The page reloads and every file it loads is stored on your phone while you play. Tap **Stop**, pick the page that starts the game, name it, and it appears in the Flash library tab. Playing it later loads from the stored copy under its original address. In the player's menu, **Add missing files while I play** tops the copy up.

Limits: multiplayer or server-dependent games, logins, and files you never triggered while recording won't work offline.

## On-screen keyboard, mouse and screen fit (v0.8)

Both players now have **KB** (full on-screen keyboard with sticky Shift/Ctrl/Alt) and **Mouse** (Off / Pad / Touch / Look) buttons at the top left. In Pad mode you drag a cursor, tap to click, hold then drag to drag, and two-finger tap to right-click. Touch mode puts the cursor under your finger. Look mode sends drag movement for aiming, with L and R buttons.
Web games are laid out as a larger virtual screen and scaled to fit the phone; use **Make game smaller / larger** in the ⋮ menu to adjust.

## Library: downloads, reader and player (v1.0)

Links now open in the app's own browser (switchable to Chrome Custom Tabs in Settings). When you download something there, the app asks where to save it, defaulting to the category of the link you opened, and stores it in its Library folder (`Android/data/net.pocket.fmhy/files/Library/<category>`). Direct links to books, comics, video and music are caught even when the site doesn't mark them as downloads, and ⋮ › **Save video on this page** grabs direct video files.

The **Library** tab shows downloads in progress and every saved file with a thumbnail, filterable by category. Files open inside the app:
- **Reader:** PDF, CBZ/CBR/ZIP/RAR comics, pictures, EPUB books and text files. It has pinch zoom, scrolling or page-by-page mode, right-to-left for manga, themes and text size for books, and it remembers your place.
- **Player:** MP4, MKV, WebM, MP3, FLAC and more, using Media3. It loads matching `.srt`/`.vtt` subtitles, queues the rest of the folder and remembers your position.
- Anything else opens with another app. A `.swf` can be added to the Flash library.

## Fit game

The game browser and web player have a **Fit game** button. It finds the game on the page, blacks out the rest, and scales the game to fit the screen, with − / + to fine-tune. The setting is remembered per site.

## Flashpoint and ARMFlash (v1.1)

Before saving a game (Save game, Offline save, a game from a collected list, a `.swf` download or link), the app looks it up in the Flashpoint archive by title and original address, using a game index built into the app at build time (`tools/fp_index.py`, from Flashpoint's public game list) and topped up daily with newer games. If it's there, you can **Play in ARMFlash** (opened with its `armflash://play/<id>` link), get ARMFlash if it isn't installed, or **Save here anyway**. If the lookup fails, saving carries on as normal. Saved Flash games also have **Open in ARMFlash** in their long-press menu, which hands the `.swf` to ARMFlash's My Games. The check can be turned off in Settings.

## Debugging sites (v1.3)

Both browsers' ⋮ menu has **Debug report**. It saves a text file plus a screenshot to Library › Debug reports and opens the share sheet. The report covers the page and settings, the page structure (frames, game elements, sizes, viewport), console messages, failed, blocked and replaced requests, and request counts by site. Cookies are never included. The game browser also has **Safe mode**, which reloads without the ad filter, Flash emulator and Fit game, to tell whether one of them is breaking a site, plus a desktop/mobile site switch.

## Unity games offline (v1.4)

When a page runs a Unity WebGL game (as on CrazyGames or Poki), the game browser's **Save game** downloads its build files (loader, framework, code and data) and its own page directly, then opens the game once to collect the rest. Saved games play from the phone with an offline CrazyGames SDK (no ads, saves kept locally). The recorder also unpacks Brotli, gzip and deflate responses so stored copies play back.
