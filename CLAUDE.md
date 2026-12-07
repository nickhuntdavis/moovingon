# Reminders Home

An Android home screen launcher for Nick's dad, who has Alzheimer's. It shows up to 7 reminders
that the family (Nick, his mum, his brother) set from a web page or the family app. Dad can add his own
(the "+" in the dock) and mark one as done, and marking done must be deliberate.

This repo used to hold an unrelated moving-sale site ("Take Nick's Stuff"). That code was removed
on purpose. Do not restore it.

## Parts

| Part | Path | Notes |
| --- | --- | --- |
| Launcher app | `android/` | Kotlin, no AndroidX, no third-party libraries. minSdk 26, targetSdk 34. |
| Family page | `web/index.html` | One static file, vanilla JS, no build step. |
| Mum's app | `android/mum/` | Mum's own launcher (`app.remindershome.mum`): Dad's code built again, all local. See "Mum's app". |
| Family app | `android/family/` | Android app for the family (`app.remindershome.family`): same features as the family page, same API. |
| API | `netlify/functions/api.js` | One Netlify function, CommonJS, no dependencies (Node 18 `fetch`). |
| Table template | `baserow-import.csv` | Imported into Baserow once to create the table. |
| Installable APKs | `web/reminders-home.apk`, `web/reminders-family.apk`, `web/reminders-mum.apk` | Served by Netlify so phones can download them. |

Data lives in one Baserow table. Every column is plain text: `Text`, `Detail`, `Image` (a photo's web address), `Prominence`
(`critical` for MISSION CRITICAL; otherwise `normal`, as order sets size; old rows may say `big` / `quiet`), `Position`, `Status` (`active` / `done` / `removed`), `Added by`,
`Created at`, `Completed at`, `Show from` (`YYYY-MM-DD`, or empty for now). Baserow's CSV import may guess other types (it made `Completed at` a date
column), so the API clears a value with `null`, never `''`.

Show from a chosen day: the family page and app ask "When should he see it?" (Now, one of the next 7 days, or
another day). A row with `Show from` stays off the phone until that day comes (UK time, `TIME_ZONE`, default
Europe/London), then stays until it is done. They list those under "Waiting for their day" and show "Done today"
(what Dad finished today, with the time). Repeating reminders were removed on Nick's request (an old `Repeat`
column is ignored). Rows are read in pages of 200.

## Mum's app

- `android/mum/` has only a build file and a manifest. It compiles `android/app`'s code and pictures again
  (`sourceSets`), as `app.remindershome.mum`. Code checks `Edition.isMum(context)` (`Palette.kt`) where the two differ.
- All local: its manifest has no INTERNET permission, so nothing in it can reach the outside world. No Connect
  reminders, no sync, no WhatsApp, no NEW badges. Every reminder she adds is a private one (`Store.privateReminders`),
  so it is lost if the app is uninstalled (Nick chose no backup). The "+" shows from the start.
- Marking done: tap the reminder, then press and hold for 1 second (Dad: 3 seconds).
- Optional photo across the top third of the home screen (`TopPhoto`, Settings "Photo at the top", hold it to change
  or remove it). Stored on the phone only.
- Light or dark (Settings "Light or dark": Light, Dark or Same as the phone, `Store.theme`). Colours come from
  `Palette` (dark = Dad's graphite; light = warm off-white "morning paper"). Dad's app is always dark.
- "Search Google" stays: it opens her browser, the app itself sends nothing.
- Look: look 2, "Morning paper" (Nick's pick), in light and dark: a large thin clock, the day's name in its colour on
  the right with "afternoon · 6 December" under it, a fine line; reminder 1 ("FIRST THING") and 2 as soft panels
  washed with their colour (`Palette.tint`); 3 to 7 as numbered lines with fine rules (`buildPaper`); the app row with
  no panel behind it and a dashed violet circle "+" (`Palette.accent`).
- Design: the "Mum's Reminders Home: 5 looks" canvas (the five first ideas, and the light and dark screens that were built).

## How the pieces talk

- Phone: `GET /api/device/reminders`, `POST /api/device/reminders` (Dad's own: `text`, `place` (`top` / `middle` / `bottom`; older phones send `top` true or false), `createdAt`, optional `showFrom`; added by "Dad";
  a bad `showFrom` is dropped, never refused, as the phone retries until accepted;
  a repeat of the same text by Dad within 24 hours is ignored, so retries never double up) and `POST /api/device/complete`, header `X-Device-Key`.
- New family reminders take `place`: `top` (becomes reminder 1), `middle` (middle of what is on his screen now) or
  `bottom` (default, after everything). The family page and app ask "Where on his screen" when adding.
- Family page and family app: `GET/POST /api/family/reminders`, `PATCH /api/family/reminders/:id`, `POST /api/family/upload`, header `X-Family-Password`.
  Android's HTTP client cannot send PATCH, so the family app sends POST with `X-HTTP-Method-Override: PATCH`, which the API accepts.
- Photos: the family page shrinks them to 1600 px JPEG, the API stores them with Baserow's file upload and saves
  the returned address in `Image`. Anyone with that (unguessable) address can view the photo.
- `netlify.toml` redirects `/api/*` to the function. The Baserow token only exists on the server.
- Netlify env vars: `BASEROW_TOKEN`, `BASEROW_TABLE_ID`, `FAMILY_PASSWORD`, `DEVICE_KEY`, optional `BASEROW_URL`, `TIME_ZONE`, and
  `FAMILY_PHONES` (`Name=+country number, Name=...`: WhatsApp numbers matched to `Added by`). Never put real
  numbers in the repo: it is public. The phone gets `phone` (digits) with each reminder and shows a small round WhatsApp icon next to
  "REMINDER" in the panel, which opens a chat with "About my reminder: ..." typed in. No number, or added by Dad: no button.

## Behaviour that must not regress

- New on screen: a reminder that was not on Dad's screen last time he looked (`Store.seenIds`) rises in, gets a
  sweep of light and a pulsing ring; reminder 1 gets a bigger, longer show with a heartbeat. It runs when the
  window gets focus (after unlock), never for his own reminders, and not the first time a list is shown.
- Ageing: a reminder left on his screen cracks a little more each day (`Wear` in `Effects.kt`, drawn as the card's
  foreground): one crack per full day since it first showed (`Created at`, or `Show from` if later; the phone gets
  `showFrom`), grubby from day 4, chipped corners from day 6, fully worn at 10 days. Each reminder's cracks are seeded,
  so old ones stay put and one is added each day. Mission critical cards age too.
- Finishing one shows a celebration (`Celebration` in `Effects.kt`), one of 12 picked by weight
  (`Celebration.Style`, each visibly different): gold stars 25% "Well done!", confetti cannons 15% "Hooray!", balloons 12% "Up, up and away!", fireworks 10% "Brilliant!", beating heart 9% "Lovely!", bubbles 8% "Super!", magic 6% "Magic!", rainbow 5% "Marvellous!", woodwork shavings 4% "Nailed it!", rocket 3% "Blast off!", golden birds 2% "Wonderful!", bowling strike 1% "STRIKE!". About 3.5 seconds,
  then the panel closes by itself.
- MISSION CRITICAL (`Prominence = critical`): always first (the API and the phone both put critical ones first),
  bright red, glowing, and the first one fills about three quarters of the reminder area. The API refuses to set it
  unless `agreement` is the sentence "this is mission critical and more important than anything else by far"
  (`CRITICAL_AGREEMENT`); the family page and app ask the person to tick that sentence first. Setting it moves the
  reminder to the very top; "top" for new reminders goes under any critical ones.
- A new reminder 1 from the family (a different one at the top since Dad last opened reminder 1,
  `Store.seenTopId`) turns white with a NEW badge in the day colour until he opens it.
- Marking done is never a single tap. It needs a confirmation step plus a 3-second press and hold. Letting go cancels.
- Only the first 7 active reminders (by `Position`) reach the phone (`MAX_ON_SCREEN` in `api.js` and `Data.kt`). The rest wait in a queue.
- Order sets size on the phone: reminders 1 and 2 are large, each in its own colour (1 the day colour, 2 the colour of
  the day three days on, `bigColour`), 3 and 4 medium, 5 to 7 small. Both large ones show their photo.
- The phone fetches on every resume (unlock, Home button) and every 60 seconds while visible. There is no push or background job.
- Dad's add panel asks "How important is this?": "More than anything" (top), "Moderately" (the middle of his
  screen, as the family's `middle`) or "Not critical today" (bottom). None of them makes it mission critical.
- The family's top always wins: Dad's "More than anything" goes just under reminder 1 when the family added reminder 1
  (`dadTopPosition` in `api.js`; `Store.visible` does the same while his is still on its way). Otherwise his becomes reminder 1.
- Dad's add panel asks "When do you want to see it?": Now, Tomorrow or "Pick a day…" (`NewReminder.showFrom`). One for a
  later day waits off his screen until that day, private ones included (`Store.visible`).
- Private reminders: Dad's add panel has "Only for me" (`Store.privateReminders`). Those never leave the phone (not
  sent, not in Baserow), show "Only you can see this" in the panel, and are lost if the app is uninstalled.
- Offline: the phone shows the last list. Completions and Dad's own new reminders (`Store.pendingAdds`, shown at once
  with negative ids) are stored on the phone and sent later. The list is only replaced after all of them have reached
  the server, so a finished reminder never reappears and a new one never vanishes.
- The API only completes a reminder whose status is `active`, so a late retry cannot undo a family "Put back".
- Back does nothing on the home screen. Holding any empty part of the home screen (the date and clock count as
  empty; reminders, the search bar and the dock do not) for 3 seconds opens the Settings panel (`holdMillis`). There is no hidden clock hold any more.
- Home screen order, most important first (Nick's call): the clock (largest text on screen, on the left), then to
  its right "Sunday afternoon" on one line at one size (only the day coloured; part of day is morning, afternoon,
  evening or night) with the date under it, then reminders 1 and 2, reminders 3 and 4,
  reminders 5 to 7, the search bar, then the app row at the very bottom (search stays above the apps).
- The app works as a plain launcher before it is connected: no setup screen blocks it. The site address and
  device key are entered later from the Settings panel (Connect reminders). Nothing secret is compiled into the APK.

## Build and test

```bash
# APK (needs the Android SDK: platforms;android-34, build-tools;34.0.0, and ANDROID_HOME set)
cd android && gradle --no-daemon assembleRelease
cp app/build/outputs/apk/release/app-release.apk ../web/reminders-home.apk
cp family/build/outputs/apk/release/family-release.apk ../web/reminders-family.apk
cp mum/build/outputs/apk/release/mum-release.apk ../web/reminders-mum.apk
```

- There is no Gradle wrapper. Use Gradle 8.14.x with AGP 8.5.2 and Kotlin 1.9.24.
- Cloud sessions need the "moovingon" environment (it allows `dl.google.com` for the SDK and Google Maven).
- No emulator is available in cloud sessions, so the app can be compiled but not run there. Say so when reporting.
- The API and family page have no test suite in the repo. Test them by running the function handler
  behind a small local HTTP server with `BASEROW_URL` pointed at a mock Baserow, then drive the page with Playwright.
- `.github/workflows/build-apk.yml` builds the APK on pushes that touch `android/`.

## Signing

- The repo is public. Never commit a keystore or its password (`*.keystore` is ignored).
- Release builds use `SIGNING_KEYSTORE` (file path) and `SIGNING_PASSWORD` if set, otherwise the debug key.
  CI reads the secrets `SIGNING_KEYSTORE_BASE64` and `SIGNING_PASSWORD`.
- An APK signed with a different key will not install over the old one. Dad's phone then needs an
  uninstall, reinstall and setup again. Warn Nick before shipping a build with a new key.

## Design

- The design is agreed on a Claude design canvas ("Reminders Home launcher") and copied into `android/`
  by hand. Change the canvas first, then the code, so the two stay in step.
- Current design: dark (graphite `#0D0E11`, reminder 1 in the colour of the day (`dayColour`), amber `#F6C445` for buttons, green `#34D399` for done),
  large clock, reminder cards with no button (tap opens a bottom sheet with the full detail, who added it
  and when, "Not yet, keep it" and the hold-to-confirm control), and a dock ("the app row") of one row of 7: Dad's "Add" button (a dashed amber "+") in the first place once
  reminders are connected, then up to 6 favourite apps (`DOCK_COLUMNS`, `DOCK_SIZE`), icons only (no labels). Sizes were made smaller on
  Nick's request (clock 52sp, reminder 1 at 20sp, others 15sp and 13sp, icons 40dp). It opens a panel: "What do you want to remember?", then "How important is this?": "More than anything", "Moderately" or "Not critical today".
- The card subtitle is the first line of `Detail`. The sheet shows all of it.
- The dock defaults to one row of 5 (Phone, WhatsApp, Messages, Camera, Photos), skipping any not installed.
  The "Add" button comes first, then the apps. The family can choose their own from the hidden menu ("Choose dock apps").
- Favourites page (`FavouritesActivity`): swipe left on the home screen (finger moving left) and it slides in
  from the right; swipe right or Back to return. "Most used" (6 apps not already on the page) sits at its bottom;
  hold one for "Add to this page". Up to 6 rows of 6 (`PAGE_COLUMNS`, `PAGE_SIZE`, `Store.pageApps`). Dad adds with the
  dashed "+" (opens All apps in pick mode, `DrawerActivity.PICK`), or "Add to Favourites page" from the hold menu in
  All apps. Hold and drag to move; hold and let go for "Remove from this page". The dock is called "the app row" in
  menus so the two do not get mixed up.
- Hiding apps: hold an app in All apps, "Hide from app list" (`Store.hiddenApps`). Hidden apps leave the grid,
  Most used and search, and sit behind a "Hidden apps (N)" tile at the end of the grid (open one, or "Show in app list").
- Dock order: hold an app, drag it onto another and let go; it takes that place and the others shift along
  (`moveFavourite`, system drag and drop). Hold and let go without moving shows the menu. The "Add" tile does not move.
- Favourites (the dock) can also be changed by holding an app: in the dock ("Remove from favourites") or in
  All apps ("Add to favourites"). The first change turns the default set into a stored list (`Store.dockApps`);
  `NO_FAVOURITES` marks a deliberately empty dock.
- Swipe up anywhere on the home screen (or tap the search bar) opens All apps (`DrawerActivity`): a 4-column
  grid with a search box, with "Most used" (up to 8, two rows: most and lately used, topped up with the dock favourites, always shown unless searching) above it. Most used is the list's header, so it scrolls away (not fixed). Swipe up works from anywhere, the app row and
  search bar included (on the reminders only once they cannot scroll further). Swipe down closes it whenever the visible
  list is at its top (searching too), and always when it starts above the list. Swipes are detected in `SwipeLayout.dispatchTouchEvent`, before child
  lists can claim the touch: do not move this back to `onInterceptTouchEvent`, where lists block it.
- Most used: the app counts launches from the dock, All apps and search (`Store.recordLaunch`); older
  launches fade (half weight after 3 days). Stored on the phone only. It also orders app search results. Search order is fixed: apps, then a hand-made list
  of settings shortcuts (Android has no public settings search), then contacts (asks for READ_CONTACTS the
  first time), then "Search Google". Enter opens the first result.
- The day of the week always has the same colour (`dayColour` in `MainActivity`): Monday blue, Tuesday green,
  Wednesday yellow, Thursday pink, Friday orange, Saturday red, Sunday violet. Nick chose all but Thursday.
- Reminder photos: shown as a banner only on reminder 1 (the large card) and large in the panel. The phone
  keeps a copy of each in its cache folder (`Images`), so they show offline.
- Background photo: Dad picks one of his own photos (hold an empty part of the home screen, search
  "Background photo", or the Settings panel). It is stored on the phone only (`Background`), with a dark shade over it.
- The phone uses the system sans-serif font. The canvas uses Inter and Space Grotesk, which are not bundled.
- Setup and the app list use a light theme (`FamilyTheme`). They are for the family, not Dad.
- The family page (`web/index.html`) uses the same dark design: graphite, amber buttons, reminder 1 in the day colour.
- The family app (`android/family/`) uses the launcher's dark design (same palette; amber for reminder 1 and main
  buttons, amber small capitals over sections, dark dialogs), built in code like the launcher. One screen: connect (site, name,
  family password; "Connected as ..." under the title), a "New reminder" button that opens the add form (words,
  detail, photo, when he should see it, Top / Middle / Bottom, Mission critical…), the 7 on screen with size labels and ↑ ↓ arrows,
  Done today, waiting, waiting for their day, and History (folded away). Messages float in a bar at the bottom. It refreshes
  every 60 seconds while open. Tap a reminder for move, edit, photo, show from a later day, mission critical, take off. Other apps can share a photo or text into it.
  It is not on the design canvas.
- Do not spend time on accessibility audits (WCAG, contrast, aria) unless Nick asks.

## Conventions

- British English in all user-facing text. Plain, literal wording: Dad reads every word on his screen.
- Keep dependencies at zero where possible. Each part should stay readable in one sitting.
- Develop on the branch named in the session instructions. Do not open a pull request unless asked.
