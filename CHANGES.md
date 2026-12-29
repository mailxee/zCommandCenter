# Changes

The design record is ARCHITECTURE.md (one section per decision, with the alternatives rejected).
This file says what changed, why, where things stand and how to build, so any Claude session
(Claude Code, Claude desktop or Claude Duet) can take over.

## 2026-12-30: Manage Everything 1.24, decisions on the desktop pages (ARCHITECTURE §2.107)

Made in Claude Code, at Zeeshan's request ("Now add decisions to the desktop pages").
- The Decisions tab on the desktop pages, with the phone's chips; open decisions are edited in full (options,
  For and Against, weighted criteria and scores, the choice, review date) and decided with Decide; decided ones
  show what was written, and take the review, notes, Mark as reviewed, + Task to act on it and Revisit.
- `desktop/DesktopDecisions.kt` (fields, saving by state, the actions); `decisionForm` in `app.js`.
- Tests: a desktop API test from writing to revisiting. The page was checked in Chromium against a stand-in
  for the phone (both states).

## 2026-12-30: Manage Everything 1.23, every task and habit under one plan (ARCHITECTURE §2.106)

Made in Claude Code, at Zeeshan's request ("all tasks need to go under a plan or sub plan … get rid of the
link types … Add a default plan for recurring tasks as well"; habits too).
- A task or habit is under exactly one plan, with no link label; choosing another plan moves it. Its page has
  a Plan section with Change; the plan is no longer among its linked items.
- Default plans "Rest of the tasks" (his existing plan, found by name) and "Recurring tasks" (made, and the
  14 repeating tasks in Rest of the tasks moved to it once). They can't be deleted or completed.
- Deleting a plan moves its tasks and habits to the plan above it, else to a default plan.
- Database 24 (`plans.role`); the Plans sheet gains "Default for". `PlanHomes` keeps all this true after any change.
- Tests: `PlanHomesTest`; a backup round trip with a default plan. 397 tests pass. Tried on the 28 Dec backup:
  Rest of the tasks keeps 6 open one-off tasks, 4 done ones and 3 habits; Recurring tasks gets 14 open repeating
  tasks and 1 done one; every other plan is unchanged.

## 2026-12-30: Manage Everything 1.22, the Decisions tab (ARCHITECTURE §2.105)

Made in Claude Code, at Zeeshan's request ("Start with journal plus structured options, in Think mode").
- A Decisions tab in Think mode, after Ideas: question, context, easy-to-undo switch, options with for and
  against, an optional weighted matrix, WRAP prompts, why, expected, confidence, pre-mortem and review date.
- Decide freezes the record; afterwards Review (what happened, good decision?, lessons), dated notes,
  "+ Task to act on it", and Revisit (a new decision that supersedes this one once decided).
- Database 23; backups, the bin and search include decisions; the website and desktop pages don't yet.
- Tests: `DecisionRepositoryTest`, `DecisionScreenTest` (the page in Robolectric, with pictures when
  `app/build/decision-shots` exists), a backup round trip, tab order. 393 tests pass.
- Not decided with Zeeshan yet, so the suggested defaults were used: a decided record is frozen, and the
  review date sends a reminder.

## 2026-12-30: Manage Everything 1.21, desktop access step (c) (ARCHITECTURE §2.103)

Made in Claude Code, at Zeeshan's request ("Go ahead with desktop step (c)", and for the map, "Reuse the website viewer").
- Images on the pages of people, ideas and notes in the browser: view, full view, add (drop, paste or choose), and
  move to the bin. Adding needs the images folder chosen on the phone first.
- Revise in the browser: add or remove an idea or note from revision; today's review with Show answer and the four
  ratings (Space, 1–4); reading a set in order; new ideas a day.
- Map ↗ opens the map viewer, served by the phone with the phone's own data (view only).
- The viewer's built files are in `app/src/main/assets/desktop/map/`, copied from zWaheed's `site/me-app/`. The web/
  source hasn't changed since they were built (1.15). This container has no `wasm-opt`, so they weren't rebuilt.
- Tests: `DesktopApiTest` covers images, revising and the map (387 tests pass). The pages, the review and the map
  were checked in Chromium. Adding a picture needs a real images folder, so it was not tried here.

## 2026-12-30: Manage Everything 1.20, desktop access step (b) (ARCHITECTURE §2.103)

Made in Claude Code, at Zeeshan's request ("Go ahead with desktop step (b)").
- Ideas and Plans in the browser: drag rows to move them (before, after or under another). Alt+arrows move the open
  one from the keyboard. Expand and Collapse for everything, and "+ task", "+ plan" and "+ under" on each row.
- Schedule in the browser: the day as a timeline. Click an empty time to add a block, drag a block to move it, and
  drag its bottom edge to change its end. Choose which schedule is on show, switch schedules by weekday, and add,
  rename, copy or delete a schedule.
- Fixed: switching tabs quickly could show the previous tab's list.
- Tests: `DesktopApiTest` covers moves and schedules (384 tests pass). The pages were checked in Chromium against
  the test server.

## 2026-12-30: Manage Everything 1.19, Settings in tabs and website levels in the workbook (ARCHITECTURE §2.104)

Made in Claude Code, at Zeeshan's request ("The long settings menu needs to be split up into tabs", then "Yes, five
tabs as suggested, and add the workbook levels").
- Settings has five tabs: Tabs, Tasks, Links, Data and Connect. It opens on the tab used last.
- The Excel workbook has a Levels sheet (Type, ID, Title, Level), with the website levels chosen on purpose
  (§2.101). An older workbook without the sheet keeps the levels already on the phone, for the items it still has.
- Test: `BackupFormatTest` covers the Levels sheet. All 382 tests pass.
- 1.18 was confirmed on the phone: with the Nearby devices permission, the desktop page opens.

## 2026-12-30: Manage Everything 1.18, the local network permission for desktop access

Tried on the phone, 1.17 started but a computer couldn't connect: ping answered, but TCP to port 8443 timed out.
The app targets SDK 37, and Android 17 drops local-network traffic to an app that lacks `ACCESS_LOCAL_NETWORK`
("Nearby devices"). Now the manifest declares the permission, and turning on the switch asks for it. Settings says
so when the permission is missing, with Allow and App info buttons. After the permission is granted, the service is restarted.

## 2026-12-29: Manage Everything 1.17, desktop access step (a) (ARCHITECTURE §2.103)

Made in Claude Code, at Zeeshan's request ("a web interface on a desktop to be able to edit the data in the app …
which will connect to the android app if it is on the same wifi network").
- Settings › Desktop access: a switch, the address to open, the pairing code, and the paired browsers with Remove.
  While it is on, a notification shows the address and has Turn off.
- `desktop/`: `SelfSignedCert`, `HttpServer`, `DesktopAccess` (pairing and tokens), `DesktopApi` (the JSON API),
  `DesktopServer` (the change counter) and `DesktopService` (the foreground service, plus the restart receiver).
  The pages are in `assets/desktop/`.
- Tests: `HttpServerTest` (certificate, TLS round-trip, local addresses) and `DesktopApiTest` (pairing, the header,
  editing every kind of item, plan completion, tags, links, chapters). `DesktopServeForBrowserTest` is skipped
  unless `DESKTOP_SERVE=<port>` is set. With it set, the test serves the sample data so a Playwright script can
  drive the pages; the pages were checked that way in Chromium.
- Not yet tried on a phone. The things to check there: the notification, staying on with the screen off, and
  the address shown.

## 2026-12-29: Manage Everything 1.16, tasks from a plan and images in backups (ARCHITECTURE §2.100, §2.102)

Made in Claude Code, at Zeeshan's request.
- Plans: a plan's page has a Tasks section with "Add task"; on the Plans tab a plan's menu has "Add task" and
  "Add child plan". The new task is linked to the plan when first saved (`Routes.ARG_LINK`, `ItemDetailViewModel.onSaved`).
- Images build 2: the complete backup (Settings and daily) carries `images/`. A restore asks for the images folder
  (the picker can make one), or restores without them. Settings shows the last daily complete backup's size. The
  workbook has an Images sheet of file names; an older workbook keeps the image rows there are.
- Tests: `TaskFromPlanTest`, plus additions to `BackupFormatTest` and `CompleteBackupTest`.

Agreed next (not started): a desktop interface over home Wi-Fi, served by the phone itself (Settings › Desktop
access, a foreground service with a notification, on until turned off). It uses HTTPS with the phone's own
certificate, clicking past the browser warning (option B; option A, trusting the phone's certificate on the
desktop, is possible later), and a 6-digit pairing code. Steps: (a) every tab: view, search, add, edit, delete,
ticking, tags, links, lists; (b) Ideas outline moves, plan tree, schedule; (c) images, maps, revising.

Build-machine notes for this container: Java 25 came from Ubuntu's `openjdk-25-jdk-headless` (api.foojay.io is not
allowed here), with `org.gradle.java.installations.paths=/usr/lib/jvm/java-25-openjdk-amd64` in `~/.gradle/gradle.properties`.

## 2026-12-25: ME Pi 1.7, Send now at the top and a website Test

Made in Claude Duet, at Zeeshan's request ("Why not have a send now button for the website as well", then "Yes, next build").
- Send now was already sending to every place switched on (website and/or Pi), but it sat under the Pi address beside the
  Pi-only Test and Open, so it looked Pi-only. It now sits at the top, with a line saying where it sends, plus the result line.
- New website Test button (Website section, beside Open mine / Open public): `SiteUpload.check` asks for the Me copy's
  picture list with the upload key, so it sends nothing. 200: key accepted; 401/403: wrong key; 503: UPLOAD_KEY not set in
  Cloudflare; 404: the site has no upload page yet (deployment not finished).
- The Pi has its own section with its switch, address, code, Test and Open.
- No separate per-place Send buttons: the switches already decide where a copy goes.
- Still a debug build (`com.xeeshan.manage_everything.pi.debug`, repo debug key), so it updates ME Pi 1.6 but sits beside
  any older full ME Pi (`com.xeeshan.manage_everything.pi`, signed with the private upload key).
- Decision (Zeeshan, 25 Dec 2026, "Keep the new one"): the debug ME Pi (`com.xeeshan.manage_everything.pi.debug`, repo
  debug key) is the one going forward. He uninstalls the old full ME Pi himself, allows the new one in Manage Everything's
  Settings > Data sharing, and retypes the Pi address and code. Keep handing out debug ME Pi builds so each one installs
  over the last; a release ME Pi would again install beside it.
- Build: `bash gradlew :piapp:testDebugUnitTest :piapp:assembleDebug`; APK handed out as `MEPi-1.7.apk`. ME Pi tests pass.

## 2026-12-25: Manage Everything 1.15 and ME Pi 1.6, copies on zwaheed.com (ARCHITECTURE §2.101)

Made in Claude Duet, at Zeeshan's request. View only: editing from the website is a later step.

What and why (his choices, 25 Dec 2026):
- Three levels for every item, shown on each item's page in a new "Website" card: Phone only (never
  leaves the phone), Me (on zwaheed.com after he signs in), Public (anyone).
- Plans, tasks, habits and schedule blocks: Me, never Public ("I do not want plans and tasks and
  habits to go on the website as anything other than private").
- Notes start at Me; people, books and quotes start Public ("People are basically public
  personalities that are linked to the ideas"). Chapters follow their book.
- Ideas (and plans) follow the one above them, Me at the top; a child is never wider than its
  parent; marking a node narrows everything under it.
- Links show only between two shown items. Pictures go with their item, at its level.
- The copies go straight to the website, not through the Pi ("I'd rather not go through the Pi").
  The Pi is still there behind "Also send to the Pi" in ME Pi, off by default.
- The website shows the mind map and the Ideas outline (the tree as on the Ideas tab).

Code:
- Main app: `domain/Visibility.kt`, `data/entity/ItemLevelEntity.kt`, `data/dao/LevelDao.kt`,
  `data/repository/LevelRepository.kt`, `data/web/WebFilter.kt`, `ui/common/Levels.kt`; changed
  `WebCopy`, `WebSnapshot` (optional `level`, `images`), `ShareProvider` (`/site/...`), `AppDatabase`
  (version 22, schema `app/schemas/.../22.json`), `ItemCleanup`, `RecycleBin`, `BackupDao`,
  `IdeaRepository`, `PlanRepository`, `LinkRepository`, `ImageRepository` (`all`, `webJpeg`), the ten
  detail screens (`LevelSection` under `TagsSection`). Version 1.15.
- ME Pi: `SiteUpload.kt`; `PiSettings` (website, key, Also send to the Pi), `SendWorker`, `Copy.allowed`,
  `MainActivity` (Website section). Version 1.6.
- Web viewer: `web/.../Outline.kt` (Outline view, pictures), `Main.kt` (Map/Outline, site or Pi
  source, "Your copy"/"Public copy"), `Js.kt`, `Store.kt`.
- Tests: `VisibilityRulesTest`, `WebSiteCopyTest`, `SiteUploadTest`, `MigrationTest` (to 22),
  `WebSampleTest` also writes `site-me/` and `site-public/` copies. All app and ME Pi unit tests pass.

State:
- Built and unit-tested here; not yet tried on a phone or in a browser. Build 1.14 (images) had not
  been tried on a phone either.
- The website side is in mailxee/zWaheed (`worker/index.js`, `site/ideas/`, `site/private/ideas/`,
  `site/me-app/`); its README and CHANGES.md list the Cloudflare steps Zeeshan does once: make R2
  bucket `zwaheed-ideas`, add the `UPLOAD_KEY` secret (the key ME Pi shows), Access on `/private`.
- The viewer's top bar has many buttons in one row; on a narrow phone screen some may not fit.

Next (only on his word):
- Try it on the phone and the site; then editing from the website (agreed approach: the phone stays
  in charge and applies a few web actions, such as a new idea or a ticked task).
- The Excel workbook does not carry levels yet. (Done in 1.19.)

How to build (cloud machine, no GitHub Actions, work on `main` only, no branches):
1. Android SDK: platform `android-37.0`, build-tools 37.0.0 (and 35), `local.properties` with
   `sdk.dir`. The build downloads Java 25 through api.foojay.io (allowed hosts: api.foojay.io,
   github.com, release-assets.githubusercontent.com).
2. Maven Central drops downloads on this machine; Zeeshan chose Google's copy of it for the build
   machine only: `~/.gradle/init.d/central-mirror.gradle.kts` pointing repo.maven.apache.org at
   https://maven-central.storage-download.googleapis.com/maven2/, and for Robolectric's jars
   `JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTIONS -Drobolectric.dependency.repo.url=https://maven-central.storage-download.googleapis.com/maven2"`.
   Nothing of this is in the repository.
3. Web viewer needs `wasm-opt` on PATH: binaryen version_123 from its GitHub releases (the npm
   build of binaryen crashes on this app).
4. `bash gradlew :app:assembleDebug :app:testDebugUnitTest :piapp:assembleDebug :piapp:testDebugUnitTest :web:webDist`
5. Hand out the APKs named with app and version: `zCommand-1.15.apk` (from
   `app/build/outputs/apk/debug/zCommand-1.15-debug.apk`) and `MEPi-1.6.apk`.
6. After a change to the viewer, copy `web/build/web-dist/` (all but `index.html` and `.map`) into
   zWaheed's `site/me-app/` and push zWaheed.
