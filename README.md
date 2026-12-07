# Reminders Home

A home screen for Dad's Android phone that shows up to 7 reminders set by the family.

| Part | Where | What it does |
| --- | --- | --- |
| Launcher app | `android/` | Replaces the home screen. Shows the date and time, the reminders, and a dock of up to 10 apps. |
| Family page | `web/index.html` | Add, reorder, edit and remove reminders. Shows when each was marked done. |
| Family app | `android/family/` | The same as the family page, as an Android app. |
| API | `netlify/functions/api.js` | Sits between the Baserow table, the family page and the phone. |

## Set up (about 30 minutes, once)

### 1. Baserow table (5 minutes)

1. In Baserow, create a table with **Import a CSV file** and choose `baserow-import.csv` from this repo (it includes the `Image` column). Tick "First row is header".
2. Baserow guesses column types on import and gets some wrong (date, single select, file). Change every column to **Single line text** (column arrow, Edit field). Otherwise adding reminders or photos fails with a 400 error. To choose the day a reminder first shows, also add a column called **Show from** (Single line text).
3. Note the table id (the number after `/table/` in the address bar).
4. Create a database token (profile, then "Database tokens") with create, read and update rights on that table.

### 2. Netlify (10 minutes)

1. Point the Netlify site at this repo and branch. No build command is needed (`netlify.toml` sets everything).
2. Under Site configuration, Environment variables, add:

| Name | Value |
| --- | --- |
| `BASEROW_TOKEN` | the database token |
| `BASEROW_TABLE_ID` | the table id |
| `FAMILY_PASSWORD` | a password to share with the family |
| `DEVICE_KEY` | a different long password, typed once into Dad's phone |
| `BASEROW_URL` | only if Baserow is self-hosted |
| `FAMILY_PHONES` | optional: WhatsApp numbers so Dad can message whoever added a reminder, as `Name=+44 7700 900000, Name=...` (names as typed in "Your name"; give a nickname its own entry too, e.g. `Mum=+44 7700 900001, Babes=+44 7700 900001`) |
| `TIME_ZONE` | optional: when a reminder's "Show from" day starts, default `Europe/London` |

3. Deploy, open the site, sign in with the family password and add a reminder.

### 3. Dad's phone (15 minutes)

1. On the phone, open `https://YOUR-SITE.netlify.app/reminders-home.apk` in Chrome and install it (allow "install unknown apps" for Chrome when asked).
2. Press Home and pick **Reminders Home** as the home app (Always). It works as a normal home screen straight away.
3. To connect the reminders: hold an empty part of the home screen, choose **Connect reminders**, enter the site address and the device key, press **Save and test**, and check it says "Connected".
4. In Settings, Apps, Reminders Home, Battery: choose "Unrestricted".

### 4. Family app (optional, 5 minutes per phone, Android only)

1. On a family member's phone, open `https://YOUR-SITE.netlify.app/reminders-family.apk` in Chrome and install it.
2. Open **Dad's reminders**, enter the site address, your name and the family password, and press **Connect**.
3. To add a reminder from a photo: in Photos, tap Share and choose **Dad's reminders**.

iPhones use the family web page instead.

### 5. Mum's app (optional, 5 minutes)

Her own home screen with her own reminders. All local: it has no internet permission, connects to nothing, and needs no setup.

1. On her phone, open `https://YOUR-SITE.netlify.app/reminders-mum.apk` in Chrome and install it.
2. Press Home and pick **My Reminders** as the home app (Always).
3. Tap the **+** at the bottom to add a reminder. To finish one: tap it, then press and hold for 1 second.
4. Hold an empty part of the home screen for 3 seconds for Settings: **Photo at the top** and **Light or dark**.

Her reminders are only on her phone: uninstalling the app loses them.

## How it behaves

- The phone fetches the list every time the home screen appears (unlock, Home button) and every minute while it is showing.
- With no signal it shows the last list it received. Completions are kept on the phone and sent when the connection returns.
- To mark something done, Dad taps the reminder. A panel slides up with the full detail, **Not yet, keep it**, and a green button he must press and hold for 3 seconds. Letting go early cancels.
- Dad can add his own: the dashed **+ Add** button in the dock (first place of the second row). He types or speaks it, then answers **How important is this?**: **More than anything** (top), **Moderately** (middle) or **Not critical today** (bottom). It shows as added by Dad.
- Up to 7 reminders show. Order sets size: numbers 1 and 2 are large (each in its own colour), 3 and 4 medium, 5 to 7 small. Extra ones wait in a queue and appear when a slot frees up.
- **Settings panel on the phone:** hold any empty part of the home screen, including the date and clock (background photo, favourite apps, all apps, refresh reminders, connect reminders, default home app, phone settings).
- The clock is the largest text on the screen, on the left. To its right: "Sunday afternoon" on one line (the day in colour), with the date under it.
- Each day has its own colour, every week: Monday blue, Tuesday green, Wednesday yellow, Thursday pink, Friday orange, Saturday red, Sunday violet.
- The first line of a reminder's extra detail shows on the card. The rest shows when he taps it.
- **All apps:** swipe up anywhere on the home screen, or tap the search bar. Swipe down from the top to go back home. The 4 apps he has used most lately are shown first.
- **Search** finds apps first, then phone settings, then contacts (it asks permission the first time), then offers a Google search. Enter opens the top result.
- **Photos on reminders:** add one when creating a reminder, or with "Add photo" on an existing one. It shows large on his screen and is kept on the phone for offline use.
- **Background photo:** on the phone, hold an empty part of the home screen and choose "Choose a photo" (or search "Background photo"). It stays on the phone only.
- The dock starts with one row of 5 apps. A second row appears once a 6th favourite is added.
- **Favourites:** hold an app in All apps and choose "Add to favourites" (up to 10), or hold one in the dock and choose "Remove from favourites".

## Updating the app

1. Change the code under `android/`.
2. Build with `gradle assembleRelease` inside `android/` (or download the APK from the "Build APK" GitHub Action).
3. Copy the APK to `web/reminders-home.apk`, commit, and install it on the phone from the same link.

The signing key is not in this repo. A build signed with a different key will not install over the old one:
uninstall Reminders Home on the phone first, then install and redo step 3 (2 minutes).
To avoid that, set `SIGNING_KEYSTORE` (file path) and `SIGNING_PASSWORD` when building, or add the GitHub
secrets `SIGNING_KEYSTORE_BASE64` and `SIGNING_PASSWORD` for the Action.
