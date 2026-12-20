# COM’26 for Android

The students' app for the COM26 Student Portal, in Kotlin with Jetpack Compose: today's classes, the
week, labs, assessments and the inbox, with notifications and home-screen widgets. It works offline with
what's saved on the phone.

**To install it**, get the newest APK from the [Releases](../../releases) page on an Android phone (8.0 or
newer) and open it. Android asks once whether your browser may install apps. Sign in with the account
your portal admin made for you.

There is no release yet: the first comes when the portal is online.

The app talks to the portal's own server (`/api/v1`), which lives in another repository, together with
the website. Admin work stays on the website.

Design: Material 3 Expressive, always in the organisation's brand colour, light and dark.

## What keeps it smooth

Keep these when changing the app:

- **Movement is drawn, not composed.** Swiping, the navigation bar's pill and pages sliding in all
  read their position inside `graphicsLayer`, `drawBehind` or placement blocks. Reading it in a
  composable's body would rebuild the page on every frame.
- **The tabs stay alive.** All five are built while the phone is idle and stay under the pages that
  open over them, so going back has nothing to build.
- **Nothing waits on the main thread.** Reading, writing and parsing happen in the background
  (`data/`), and each page opens with the copy saved on the phone.
- **Judge it on an optimised build** (`preview`, below), never on `debug`, and on a phone that isn't
  hot: phones slow themselves down when they are.

## Layout

```
institutions/<id>/        institution.json (name, package id, server, colour), mark.svg and the icons drawn from it
app/src/main/kotlin/app/thedoctor/portal/
  MainActivity.kt         the launch screen, signed in or out, links to pages
  model/                  API shapes (snake_case, as on the website), Colombo time, timetable rules
  data/                   Api.kt (requests and tokens), Source.kt (saved copy, then the server), Portal.kt (session, user's data)
  ui/Screen.kt, Parts.kt  the scrolling page, grouped lists, cards, chips, buttons
  ui/Pages.kt             pages over the tabs, swiped away or taken back
  ui/tabs/                the five tabs, TabsState (moving between them) and the floating bar
  ui/theme/               colours, type and shapes
  widget/                 the home-screen widgets (below)
  push/                   notifications (below); turning them on and off is data/Push.kt
  Goal.kt                 where a tap outside the app leads
app/src/test/             unit tests for model/, data/ and the bar's layout
tools/                    generators for Palettes.kt, Icons.kt and the launcher artwork
```

There is no navigation, image or dependency-injection library: the app is small enough not to need
them, and each would add to its size and start-up time.

## Home-screen widgets

Today (the class on now or next, and the rest of the day), Deadlines and Inbox. They can be added from
the launcher, or from Settings in the app, and resized.

- `widget/Content.kt` decides what a widget says, `Fit.kt` what fits in its size, `Draw.kt` turns that
  into the layouts in `res/layout/widget_*.xml`, and `Widgets.kt` says when. The launcher does the
  drawing, so there is no widget library, and text is in the phone's own typeface (a launcher can't
  load the app's).
- A widget only reads what's saved on the phone. It's drawn again when the app's data changes, when a
  class starts or ends, and at midnight, and only if it would look different.
- It never counts minutes: it says "Until 10:00", so nothing has to run in between. The alarm for a
  class doesn't wake the phone; a sleeping phone catches up when it's picked up.
- While a widget is on the home screen, Android lets the app look at the portal about once an hour.
- The debug build shows every widget at several sizes, with made-up data:
  `adb shell am start -n app.thedoctor.com26.debug/app.thedoctor.portal.widget.WidgetGallery -e page 0`
  (pages 0 to 4).

## Notifications

The server pushes a notice straight through Google's Firebase Cloud Messaging (FCM), and the app shows
it. The inbox stays the source of truth.

- **Off until the student turns them on**, in Settings or from the suggestion on Today. Until then
  nothing of Google's runs. `FirebaseInitProvider` is removed on purpose, so launches stay quick.
- **Google can't read them.** The phone makes a secret that only the portal gets, and the server
  encrypts each message with it (`seal` in the backend's `apps/notifications/push.py`, `unseal` in `data/Push.kt`).
- A notice joins the saved inbox and the widgets as it arrives, without a request to the portal. News of
  a timetable change also has the widgets look at the portal, each phone at its own moment.
- Each kind has its own channel in Android's settings. A notice disappears once it's read in the app,
  or, when it was read on the website, the next time the app looks at the inbox.

### Setting up Firebase (once per institution)

Firebase only carries messages: no sign-in, database or analytics. Both files below are private and
stay out of git.

1. At <https://console.firebase.google.com> create a project, without Google Analytics.
2. Add an Android app for each package you build: the `package` from `institution.json`, and the same
   with `.preview` and `.debug` for trying things out. Skip the SDK steps.
3. Download `google-services.json` (project settings, after adding all of them) to
   `institutions/<id>/google-services.json`. A build whose package isn't in it works without pushes.
4. In project settings, Service accounts, generate a new private key. The server needs that file as
   `FCM_SERVICE_ACCOUNT`, in base64: `base64 -w0 service-account.json`, into the backend's `backend/.env`
   for development or `.env.prod` on the server. Restart `api` and `worker`, then delete the download.

A phone needs Google Play services to receive them.

## Develop

Needs JDK 17 or newer and the Android SDK with platform 37.2 (`ANDROID_HOME`). Start the portal's
backend on this computer first (`docker compose up -d` in its repository).

```bash
adb reverse tcp:8000 tcp:8000      # the phone reaches this computer's portal as localhost:8000
./gradlew installPreview           # optimised, like a release: for trying it out and judging smoothness
./gradlew installDebug             # quicker to build, slower to run: for working on the code
./gradlew testDebugUnitTest lint   # checks
```

| Build   | Package ends in | Server                   | Optimised | Signed with        |
|---------|-----------------|--------------------------|-----------|--------------------|
| debug   | `.debug`        | `http://localhost:8000`  | no        | the debug key      |
| preview | `.preview`      | `http://localhost:8000`  | yes       | the debug key      |
| release |                 | `institution.json`       | yes       | the release key    |

All three can be installed side by side. `-PapiUrl=https://...` points a debug or preview build at
another server. On a computer short of memory, add `--max-workers=2`.

## Colours, icons and artwork

These files are generated; change the source and run the tool (`npm install` in `tools/` once). `icons`
reads the website's icon set, so it needs this repository inside the portal's, as `android/`, after
`npm install` in its `frontend/`:

- `npm run palettes`: `ui/theme/Palettes.kt` from the website's accent colours, and each institution's
  `widget_colors.xml`.
- `npm run icons`: `ui/Icons.kt` from the website's icon set, and drawables of the ones widgets show.
  Add a name to the list in `icons.mjs`.
- `npm run mark -- <id>`: the launcher icon, launch screen and in-app mark from `mark.svg`.

## Another institution

Copy `institutions/com26` to `institutions/<id>`, edit `institution.json` (`package` like
`app.thedoctor.<id>`), replace `mark.svg` (a `<rect>` tile and a white `<path>`), run
`npm run mark -- <id>` and `npm run palettes`, and build with `-Pinstitution=<id>`.

## Releases (GitHub, with versions)

Students download the signed APK from this repository's Releases page, which is `githubRepo` in
`institution.json`. **Settings, This app** tells them when there's a newer one. Versions are
`major.minor.patch`; Android's version code follows from it (1.2.3 is 10203).

```bash
# 1. portal.version=0.2.0 in gradle.properties, and a "## 0.2.0" section in CHANGELOG.md
# 2. commit, then:
git tag android-v0.2.0 && git push origin main android-v0.2.0
```

The tag starts `.github/workflows/release.yml`: tests, then the signed APK with its SHA-256
checksum and the changelog section as notes. Run the same workflow by hand to get the APK without
publishing it. A release isn't built while `apiUrl` is still the example address.

### Once: the signing key

**Keep the key file and its password for as long as the app exists, with a copy somewhere else.** An APK
signed with another key can't update the installed app: everyone would have to remove it first.

```bash
keytool -genkeypair -keystore com26-release.jks -alias portal -keyalg RSA -keysize 4096 -validity 10000
```

Repository secrets (Settings, Secrets and variables, Actions). `base64 -w0 <file>`
prints a file in the form they need:

| Secret | What |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | the key file, in base64 |
| `ANDROID_KEYSTORE_PASSWORD` | its password |
| `GOOGLE_SERVICES_JSON_BASE64` | `google-services.json`, in base64 (without it, no notifications) |

To build a release on this computer, put `file`, `password` and `alias` in `keystore.properties`
(ignored by git) and run `./gradlew assembleRelease`.

## Still to come

1. Attendance: your record, marking yourself, roll call for group leaders.

## Licences

The Geist typeface (SIL Open Font License) and Lucide icons (ISC) are in `licenses/`.
