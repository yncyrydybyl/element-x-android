# Handoff: Matrix widgets on Android (home screen + room header + room settings)

Branch: `feature/matrix-widgets-as-android-widgets` on `yncyrydybyl/element-x-android`.
This document is written for whoever continues the work on a laptop with a real device or emulator,
including a local Claude Code session. Read it top to bottom before changing code.

## What the feature does

1. **Home screen widget.** Long-press the home screen → Widgets → "Element X Widgets" → "Matrix widget".
   Setup picks an account, a room, then one of the room's Matrix widgets.
   Android app widgets cannot host a WebView, so the home screen shows a **picture** of the Matrix widget.
   Tapping it opens the **live** widget full screen.
2. **Room header indicator.** In a room that has widgets, the top bar shows the widget icon with a count badge.
   Tapping it opens a bottom sheet listing the widgets. Each can be opened, or added to the home screen (house icon).
3. **Room settings entry.** Room details show a "Widgets" row (with the count) in the room content section, opening the same list.

Capabilities: the first time a widget asks for capabilities, a dialog asks the user. The decision is remembered per
(session, room, widget) and per exact capability set. Background refreshes only get capabilities already approved.
If an Element PIN is set, the activities ask for unlock and no picture is ever refreshed.

## Where the code is

| Path | What |
|---|---|
| `libraries/matrix/api/.../MatrixClient.kt` `getRoomStateEventsRaw` | Reads room state the SDK does not model (`im.vector.modular.widgets`, `m.widget`). |
| `libraries/matrix/impl/.../RoomStateReader.kt` | Its implementation: a direct `GET /rooms/{id}/state` with the session's access token. |
| `libraries/matrix/api/.../widget/MatrixWidgetCapabilities.kt` | Capabilities model + `MatrixWidgetCapabilitiesApprover`. |
| `libraries/matrix/impl/.../widget/ApproverWidgetCapabilitiesProvider.kt` | Bridges the approver to the Rust `WidgetCapabilitiesProvider` (all or nothing). |
| `JoinedRoom.getWidgetDriver(settings, approver)` | New overload for generic widgets (the old one is Element Call only). |
| `features/homescreenwidget/api` | `RoomWidgetsRenderer`: `HeaderIndicator()` and `SettingsItem()` composables. |
| `features/homescreenwidget/impl/data` | `RoomWidget` (parsing + URL templating), repository, config store, snapshot store. |
| `features/homescreenwidget/impl/host` | `MatrixWidgetLoader` (URL + driver), `WidgetWebViewBridge` (postMessage ↔ driver), capability approvers. |
| `features/homescreenwidget/impl/ui` | `HomeScreenWidgetConfigureActivity` (setup), `MatrixWidgetActivity` (live widget, takes the pictures). |
| `features/homescreenwidget/impl/appwidget` | `MatrixHomeScreenWidgetProvider`, `HomeScreenWidgetRenderer` (RemoteViews), `HomeScreenWidgetPinner`. |
| `features/homescreenwidget/impl/snapshot` | `WidgetSnapshotWorker` + `OffscreenWidgetRenderer` (background refresh, best effort). |
| `features/homescreenwidget/impl/room` | Presenter/state/views behind the header indicator and settings row. |
| `features/messages/impl/MessagesNode.kt`, `MessagesView.kt` | `roomWidgetsIndicator` slot in the top bar actions. |
| `features/roomdetails/impl/RoomDetailsNode.kt`, `RoomDetailsView.kt` | `roomWidgetsItem` slot after "Polls". |
| `features/homescreenwidget/tools/seed-marcade-widgets.mjs` | Adds all Marcade catalog widgets to a test room. |
| `appicon/element/src/debug/res` | Distinct launcher icon for debug builds. |

Debug builds use the application id `io.element.android.x.widgets` and the name "Element X Widgets",
so they install next to any other Element X.

## Status

Verified in the cloud session (no device there):
- `:app:assembleGplayDebug` and `:app:assembleFdroidDebug` build.
- Unit tests in `features/homescreenwidget/impl` pass (widget parsing and URL templating, capability approvals, room widgets presenter).
- detekt, ktlint, Android lint (module) and the Konsist architecture tests pass.
- All 31 Marcade widget URLs the seed script produces answer HTTP 200.

Reported from a real phone:
- Setup works and the home screen widget appears, but it stayed on "Tap to open the widget" (no picture).
  Likely cause, fixed in the last commit but **not yet confirmed on a device**: the picture was taken after a
  suspending PIN check, by which time the window could already be gone. Pictures are now taken 4 s after the page
  loads, every 30 s while visible, and synchronously in `onPause`.

Not verified anywhere yet:
- The live widget actually rendering and exchanging widget API messages on a device.
- The offscreen background render (`OffscreenWidgetRenderer`). Blank renders are now discarded, so at worst the
  picture just does not update in the background.
- Pinning from the room list (`requestPinAppWidget`) on real launchers.

## Building locally

```sh
./gradlew :app:installFdroidDebug      # or installGplayDebug
./gradlew :features:homescreenwidget:impl:testDebugUnitTest
./gradlew :features:homescreenwidget:impl:detekt :features:homescreenwidget:impl:ktlintCheck :tests:konsist:testDebugUnitTest
```

The cloud session needed a Maven Central mirror because of rate limiting. That is not part of the repo, and a normal machine should not need it.

## Integration test: all Marcade widgets

Goal: every widget of the Marcade catalog (`yncyrydybyl/marcade-store`, `catalog/*/metadata.yml`) is tested through
all three entry points on a device, and the result is recorded in the table below.

### 1. Prepare a test room

```sh
cd ~/projects/marcade/marcade-store && npm ci            # js-yaml for the script
cd <element-x-android checkout>
node features/homescreenwidget/tools/seed-marcade-widgets.mjs --store ~/projects/marcade/marcade-store   # dry run
export MATRIX_HOMESERVER=https://<homeserver> MATRIX_ROOM_ID='!<test room>'
read -rs MATRIX_ACCESS_TOKEN && export MATRIX_ACCESS_TOKEN  # a test account's token; never commit or paste it
node features/homescreenwidget/tools/seed-marcade-widgets.mjs --store ~/projects/marcade/marcade-store --apply
```

The script writes one `im.vector.modular.widgets` state event per widget (state key `marcade_<id>`; reruns update
in place). It uses the newest pinned build on `marcade.store`, else the author's `external_url`, the same rule as the
store generator. `net.nordeck.*` widgets get the `@matrix-widget-toolkit` URL fragment (`matrix_user_id`, `theme`, ...)
so they do not need the "repair registration" step. Use a dedicated test room: the account needs power to send state events.

### 2. Per widget, check

1. **Room header**: the indicator shows the right count; the sheet lists the widget with its host.
2. **Open from the sheet**: the capability dialog lists what the widget asks for; after "Allow", the widget renders
   and works (send something, see it arrive in Element Web in the same room).
3. **Room settings**: the "Widgets" row opens the same sheet.
4. **Add to home screen** from the sheet: the launcher offers to place it; it shows the widget name and room.
5. **Picture**: open the live widget, wait ~5 s, leave; the home screen widget now shows a picture.
6. **Refresh button** on the home screen widget: after ~30 s the picture updates (background render), or at least stays.
7. **Deny path**: clear app data, open again, press "Deny": the widget loads but gets no capabilities, and nothing crashes.

Collect logs with `adb logcat | grep -iE "widget|PixelCopy|Timber"`.

### 3. Expectations and likely failures to look for

- `backend: required` widgets (`com.beeper.do-it`, `com.beeper.summarizer`, `de.dtn10.matrix-search`) need their
  services; matrix-search also needs an OpenID token from the widget API (`get_openid`), check the Rust driver answers it.
- The Rust widget driver does not implement every widget API action. Watch for unsupported actions such as
  `org.matrix.msc3869.read_relations` (NeoChoice reads votes through relations), `upload_file` / `download_file`
  (pdf-viewer, MSC4039), `navigate` (MSC2931, matrix-search click-to-jump), `send_to_device`, and the TURN server
  capability (NeoBoard WebRTC). Record which widgets degrade and how.
- `@matrix-widget-toolkit` widgets read `widgetId` from the query and the rest from the URL fragment. If one shows
  its "missing parameters" screen, compare the final URL in logcat with what the toolkit expects.
- `de.minagawa.ultimate-lists` uses MatrixRTC; expect partial function.
- `net.nordeck.neodatefix` is skipped: no public deployment.

### 4. Results

| Widget | Header | Opens & works | Settings | Pin | Picture | Notes |
|---|---|---|---|---|---|---|
| com.beeper.do-it | | | | | | backend required |
| com.beeper.example | | | | | | |
| com.beeper.summarizer | | | | | | backend required |
| de.dtn10.matrix-search | | | | | | backend required, OpenID, navigate |
| de.fitgets.* (20 widgets) | | | | | | test 2–3 in depth, smoke-test the rest |
| de.minagawa.pdf-viewer | | | | | | E2EE attachments, download_file |
| de.minagawa.people-list | | | | | | |
| de.minagawa.ultimate-lists | | | | | | MatrixRTC |
| net.nordeck.barcamp | | | | | | |
| net.nordeck.neoboard | | | | | | WebRTC / TURN |
| net.nordeck.poll | | | | | | read_relations |
| weeman.planning-poker | | | | | | |

## Next steps after testing

1. Fix what the integration test finds, starting with crashes, then widgets that cannot load at all.
2. Show the capabilities in readable wording rather than raw event types, and allow granting a subset.
3. Refresh the widget list when the room's widget state changes rather than only when a screen opens.
4. Handle logout and widget removal (currently the home screen widget only shows an error when tapped).
5. If this goes upstream to element-hq: split into PRs of at most 500 production lines (SDK layer first), move strings
   from `temporary.xml` through Localazy, and revert the debug application id and icon changes, which are fork-only.
