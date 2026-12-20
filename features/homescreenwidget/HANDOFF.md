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
4. **Widgets that feel like apps.** Android cannot add app-drawer entries at runtime (that needs an installed APK),
   so the closest is:
   - **App icon on the home screen** (grid icon in the sheet): a pinned shortcut with the widget's own icon and name that
     opens the live widget directly. The launcher always asks the user to confirm. The app cannot delete pinned shortcuts,
     only update or disable them.
   - **Own task in Recents**: each widget runs in its own task (`FLAG_ACTIVITY_NEW_DOCUMENT`), labelled with the
     widget name, its icon and its main colour (`TaskDescription`).
   - **Recently used widgets** on a long-press of the Element X icon: the last 2 widgets opened, as dynamic shortcuts.
     Capped at 2 because conversation shortcuts (`DefaultNotificationConversationService`) share the launcher's slots.
   - **Lifecycle**: whenever a room's widget list loads, its shortcuts are renamed if the widget or room was renamed,
     disabled ("This widget was removed from its room") if the widget is gone, and enabled again if it comes back.
   - **Icon**: the widget page's `apple-touch-icon` / `<link rel=icon>` (biggest first, SVG skipped), then `/favicon.ico`,
     else a letter on a colour tile. Only the page URL without query or fragment is fetched. Cached in
     `filesDir/widget_icons`, failures retried after 24 h.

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
| `features/homescreenwidget/impl/shortcut` | `WidgetIconProvider` + `WidgetIconLinks` (icon), `WidgetShortcutManager` (pinned/dynamic shortcuts, sync). |
| `features/messages/impl/MessagesNode.kt`, `MessagesView.kt` | `roomWidgetsIndicator` slot in the top bar actions. |
| `features/roomdetails/impl/RoomDetailsNode.kt`, `RoomDetailsView.kt` | `roomWidgetsItem` slot after "Polls". |
| `features/homescreenwidget/tools/seed-marcade-widgets.mjs` | Adds all Marcade catalog widgets to a test room. |
| `appicon/element/src/debug/res` | Distinct launcher icon for debug builds. |

Debug builds use the application id `io.element.android.x.widgets` and the name "Element X Widgets",
so they install next to any other Element X.

## Status

Verified on a device (Waydroid, Android 13 / API 33, WebView 146, Launcher3), against a room on a
real homeserver seeded with the 55 Marcade widgets plus the 40C3 Fahrplan:

- The room header indicator, its count and the bottom sheet, the room settings row.
- Adding a widget to the home screen: the launcher names the widget and its room, places it, and the
  tile fills with a picture of the widget.
- The live widget: a full widget API handshake, reading and writing room state, and what the widget
  writes coming straight back to it.
- The capability dialog, in groups, with a subset granted.
- The background picture (`WidgetSnapshotWorker` + `OffscreenWidgetRenderer`), including after a resize.
- Widgets exercised end to end: `de.minagawa.40c3-fahrplan` (reads and writes `de.minagawa.fahrplan.favourites`),
  `weeman.planning-poker` and `net.nordeck.poll` (both `@matrix-widget-toolkit`), `de.fitgets.maengelmelder`.

Still not verified anywhere: a physical phone (only Waydroid was available), and the widgets listed as
untested in the table below.

"Widgets that feel like apps" (app icon, Recents, recently used shortcuts, shortcut sync, icon fetching) was added
in a cloud session without a device: it builds, its unit tests pass (icon link parsing, shortcut ids, presenter
sync and app icon), and detekt, ktlint, lint and Konsist pass. **Nothing of it has run on a device yet.**

### Finding the rooms that have widgets

Setup ("Choose a room") lists only the rooms that have widgets, each with its widget names. They come from one
filtered `/sync` (`MatrixClient.getStateEventsOfJoinedRoomsRaw`, `RoomStateReader.readAcrossJoinedRooms`): no
timeline, presence, receipts or account data, only `im.vector.modular.widgets` and `m.widget` state, for every joined
room. That is one request instead of one `/state` per room, and it does not disturb the SDK's own sync (no `since`, no
stored filter, `set_presence=offline`). If the homeserver refuses it, every joined room is offered as before.
Not yet seen on a device; on a very big account the homeserver may take a while to answer (timeout 120 s).

### Capabilities the app serves itself

The Rust widget driver drops every capability it does not know, so a widget that requires one of them can never
start. NeoBoard asks for TURN servers (`town.robin.msc3846.turn_servers`) and file uploads (`org.matrix.msc4039.upload_file`)
among its required capabilities, and showed "Missing capabilities" on a phone for that reason. `HostWidgetActions`
now handles both outside the driver:
- it notes them in the widget's `capabilities` answer, before the driver sees it, so the dialog lists them
  ("Connect to other participants directly…", "Upload files…");
- once granted it adds them to `notify_capabilities`, which is what `@matrix-widget-toolkit` checks;
- it answers `watch_turn_servers` / `unwatch_turn_servers` (pushing `update_turn_servers` from `GET /voip/turnServer`,
  renewed before the TTL runs out), `get_media_config` and `upload_file` (the host page turns the file into base64,
  the app uploads it with `MatrixClient.uploadMedia`).

A widget answered before this has to be approved again, as the request now covers more. Not yet seen on a device.

### The widget runs in a frame

A widget talks to its client through `window.parent` and many check for one before they start: loaded as
the page itself, the 40C3 Fahrplan ran as a demo that kept its data in the browser, and the toolkit widgets
showed "Wrong widget registration" or waited forever. The WebView now loads `widget_host.html`, from the
app's assets, **under the widget's own address** (`/.well-known/element-x-widget-host.html`, served by
`shouldInterceptRequest`), and the widget itself in a frame inside it. Same origin, so the two can talk and,
more to the point, so the frame is drawn at all:

> **Do not add a `sandbox` attribute to that frame.** Chromium gives a sandboxed frame a process of its own,
> and a frame in another process is never drawn in an Android WebView: the widget runs, answers, and shows
> nothing but a blank screen. This was observed and bisected on a device. What the sandbox would have held
> back, `WidgetWebViewBridge` holds back instead: links and popups that leave the widget go to the browser,
> and the widget may not navigate the page that holds it.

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
7. **App icon** (grid icon in the sheet): confirm the launcher dialog; the icon shows the widget's favicon (or a letter tile)
   and its name; tapping it opens the live widget without going through the room.
8. **Recents**: with the widget open, the Recents screen shows a separate card named after the widget, with its icon and colour.
9. **Recently used**: after opening two widgets, long-press the Element X Widgets icon; both are listed. Open a third; only the
   last two remain, and conversation shortcuts are still there.
10. **Rename / remove**: rename the widget in Element Web (or re-run the seed script with another name), open the room's widget
   list; the app icon label updates. Remove the widget from the room, open the list again; tapping the app icon now shows
   "This widget was removed from its room". Add it back; the icon works again.
11. **Deny path**: clear app data, open again, press "Deny": the widget loads but gets no capabilities, and nothing crashes.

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

| Widget | Header | Opens & works | Settings | Pin | Picture | App icon | Notes |
|---|---|---|---|---|---|---|---|
| com.beeper.do-it | | | | | | | backend required |
| com.beeper.example | | | | | | | |
| com.beeper.summarizer | | | | | | | backend required |
| de.dtn10.matrix-search | | | | | | | backend required, OpenID, navigate |
| de.fitgets.maengelmelder | ok | ok | ok | ok | ok | | |
| de.fitgets.* (19 others) | ok | | ok | | | | smoke-tested through the list only |
| de.minagawa.40c3-fahrplan | ok | ok | ok | ok | ok | | reads and writes its own state event |
| de.minagawa.pdf-viewer | ok | | ok | | | | E2EE attachments, download_file |
| de.minagawa.people-list | ok | | ok | | | | |
| de.minagawa.ultimate-lists | ok | | ok | | | | MatrixRTC |
| net.nordeck.barcamp | ok | | ok | | | | stuck on its own "Loading…" before the frame; retest |
| net.nordeck.neoboard | ok | | ok | | | | "Missing capabilities" on a phone; TURN and upload now served by the app, retest |
| net.nordeck.poll | ok | ok | ok | | | | NeoChoice; read_relations not exercised yet |
| weeman.planning-poker | ok | ok | ok | | | | |

Answer the capability dialog promptly: `@matrix-widget-toolkit` times its own request out after about ten
seconds, and a widget left waiting shows "Missing capabilities" or its own loading screen for good.

## Next steps after testing

1. Finish the table: the widgets above with blank columns, on a physical phone.
2. ~~Show the capabilities in readable wording rather than raw event types, and allow granting a subset.~~ Done.
3. ~~Refresh the widget list when the room's widget state changes rather than only when a screen opens.~~ Done
   while the list is on screen; a room reports nothing when its widgets change, so it is a ten second re-read.
4. Handle logout (home screen widget and shortcuts). Widget removal is handled for shortcuts (disabled with a
   message), not yet for the home screen widget, which only shows an error when tapped.
5. Widget API actions the Rust driver may not answer: `read_relations`, `upload_file` / `download_file`,
   `navigate`, `get_openid`, `send_to_device` (TURN servers and uploads are now served by the app). The app side of files, links, popups and camera or
   microphone permission is in place (`WidgetHostCallbacks`); what remains is the driver.
6. Test "Widgets that feel like apps" (checks 7–10 above) on a device. Shortcut sync only runs when a room's widget
   list loads; consider also running it from the background snapshot worker. The widget icon could also be shown
   in the room sheet and the live widget's top bar, now that `WidgetIconProvider` exists.
7. If this goes upstream to element-hq: split into PRs of at most 500 production lines (SDK layer first), move strings
   from `temporary.xml` through Localazy, and revert the debug application id and icon changes, which are fork-only.
