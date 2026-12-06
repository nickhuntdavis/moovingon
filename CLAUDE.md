# Reminders Home

An Android home screen launcher for Nick's dad, who has Alzheimer's. It shows up to 4 reminders
that the family (Nick, his mum, his brother) set from a web page. Dad cannot add reminders. He can
only mark one as done, and that must be deliberate.

This repo used to hold an unrelated moving-sale site ("Take Nick's Stuff"). That code was removed
on purpose. Do not restore it.

## Parts

| Part | Path | Notes |
| --- | --- | --- |
| Launcher app | `android/` | Kotlin, no AndroidX, no third-party libraries. minSdk 26, targetSdk 34. |
| Family page | `web/index.html` | One static file, vanilla JS, no build step. |
| API | `netlify/functions/api.js` | One Netlify function, CommonJS, no dependencies (Node 18 `fetch`). |
| Table template | `baserow-import.csv` | Imported into Baserow once to create the table. |
| Installable APK | `web/reminders-home.apk` | Served by Netlify so the phone can download it. |

Data lives in one Baserow table. Every column is plain text: `Text`, `Detail`, `Prominence`
(`big` / `normal` / `quiet`), `Position`, `Status` (`active` / `done` / `removed`), `Added by`,
`Created at`, `Completed at`.

## How the pieces talk

- Phone: `GET /api/device/reminders` and `POST /api/device/complete`, header `X-Device-Key`.
- Family page: `GET/POST /api/family/reminders`, `PATCH /api/family/reminders/:id`, header `X-Family-Password`.
- `netlify.toml` redirects `/api/*` to the function. The Baserow token only exists on the server.
- Netlify env vars: `BASEROW_TOKEN`, `BASEROW_TABLE_ID`, `FAMILY_PASSWORD`, `DEVICE_KEY`, optional `BASEROW_URL`.

## Behaviour that must not regress

- Marking done is never a single tap. It needs a confirmation step plus a 3-second press and hold. Letting go cancels.
- Only the first 4 active reminders (by `Position`) reach the phone. The rest wait in a queue.
- The phone fetches on every resume (unlock, Home button) and every 60 seconds while visible. There is no push or background job.
- Offline: the phone shows the last list. Completions are stored on the phone and sent later. The list is
  only replaced after every stored completion has reached the server, so a finished reminder never reappears.
- The API only completes a reminder whose status is `active`, so a late retry cannot undo a family "Put back".
- Back does nothing on the home screen. The family menu is hidden behind a 5-second hold on the date.
- The site address and device key are typed into the app on first run. Nothing secret is compiled into the APK.

## Build and test

```bash
# APK (needs the Android SDK: platforms;android-34, build-tools;34.0.0, and ANDROID_HOME set)
cd android && gradle --no-daemon assembleRelease
cp app/build/outputs/apk/release/app-release.apk ../web/reminders-home.apk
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

- The visual design is being refined on a Claude design canvas ("Reminders Home launcher") before it is
  copied into `android/`. The agreed direction: dark, modern, smaller text, no "Done?" button on the cards,
  tap a reminder to open a bottom sheet with full detail and the hold-to-confirm control, and a dock of
  10 app icons (two rows of 5).
- The Android code still has the first design (light theme, "Done?" buttons, 4 fixed apps: Phone,
  WhatsApp, Camera, Photos) until Nick says to apply the new one.
- Do not spend time on accessibility audits (WCAG, contrast, aria) unless Nick asks.

## Conventions

- British English in all user-facing text. Plain, literal wording: Dad reads every word on his screen.
- Keep dependencies at zero where possible. Each part should stay readable in one sitting.
- Develop on the branch named in the session instructions. Do not open a pull request unless asked.
