# Changes

The design record is ARCHITECTURE.md (one section per decision, with the alternatives rejected).
This file says what changed, why, where things stand and how to build, so any Claude session
(Claude Code, Claude desktop or Claude Duet) can take over.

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
- The Excel workbook does not carry levels yet.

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
