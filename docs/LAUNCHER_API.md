# Enhanced Glance launcher API (version 2: v1 final + setHostSpace)

Enhanced Glance publishes its ranked At a Glance cards to launchers, so a launcher can draw them in
its own At a Glance (a sideways pager, live countdowns) instead of hosting the widget. There are
two ways in:

| | Smartspacer | Native API (this document) |
| --- | --- | --- |
| Needs | the Smartspacer app + its client SDK in the launcher | nothing but this app |
| Launcher draws with | Smartspacer's `BcSmartspaceView` | its own view (Origami: `BcSmartspaceView` + `GlanceBoldView`) |
| Card data | Smartspacer templates (title, subtitle, icon, head-to-head) | the full card: bold 2-row info, crests, progress, countdowns, buttons |

This document is the contract for the native API, and Enhanced Glance is its source of truth.
Origami implements against it. What else is shared is listed in [CONTRACT.md](CONTRACT.md).

**Status: v2** (2026-12-31): v1 final (2026-12-29) unchanged, plus method 9 `setHostSpace` and
the glance-wide payload (section 13, Origami's `docs/contracts/glance-wide-v1.md`), and the
glance-settings v1 provider (section 14, no AIDL change). The wire format only grows by additions
(section 7). The changelog is at the end.

## 1. Discovery

Enhanced Glance exports a bound service with this intent action, which is the same in every build:

```
dev.dawnofwar911.enhancedglance.action.GLANCE_PROVIDER
```

**Don't hard-code the package or the permission.** The release build's package is
`dev.dawnofwar911.enhancedglance`, but a debug or test build may use another applicationId, and
its permission name follows it. Find every package exposing the action and read the service's
meta-data:

| Meta-data | Type | Value |
| --- | --- | --- |
| `dev.dawnofwar911.enhancedglance.API_VERSION` | int | `1` |
| `dev.dawnofwar911.enhancedglance.PERMISSION` | string | the permission to request and hold, `<applicationId>.permission.READ_GLANCE` |
| `dev.dawnofwar911.enhancedglance.PACKAGE` | string | the package to bind (and to load the cards' resource icons from): the provider's `applicationId` |

```kotlin
val services = pm.queryIntentServices(Intent(ACTION), PackageManager.GET_META_DATA)
// each ResolveInfo.serviceInfo: packageName, name, metaData (the keys above)
```

Bind with an explicit component (`Intent(ACTION).setComponent(ComponentName(info.packageName,
info.name))`). If `PACKAGE` or `PERMISSION` is missing (a build from before v1 final), fall back to
`serviceInfo.packageName` and `serviceInfo.permission`; `serviceInfo.permission` (the service's
`android:permission`) is always the same string as `PERMISSION`. When several providers are
installed (release + debug), let the user pick, or prefer `dev.dawnofwar911.enhancedglance`.

On Android 11+ the launcher must declare the query in its manifest:

```xml
<queries>
    <intent>
        <action android:name="dev.dawnofwar911.enhancedglance.action.GLANCE_PROVIDER" />
    </intent>
</queries>
```

That entry makes every provider package visible, whatever its applicationId, which the launcher
also needs to load the cards' resource icons (`Icon.createWithResource(<PACKAGE>, …)`).

## 2. Permission

```
<applicationId>.permission.READ_GLANCE   (protectionLevel dangerous)
release: dev.dawnofwar911.enhancedglance.permission.READ_GLANCE
```

The manifest declares it as `${applicationId}.permission.READ_GLANCE`, so a debug/test build
installs beside the release one without a duplicate-permission clash, with no
`applicationIdSuffix` needed. The cards hold personal data (event titles, alarm times), so binding
is guarded by a runtime permission the user grants the launcher once, labelled "Read your Enhanced
Glance cards". The service enforces it at bind time (`android:permission`) and again on every call
(`enforceCallingOrSelfPermission` with its own package's permission), so a binder passed on to
another app is useless to it.

Launcher side: Android only grants a permission the launcher lists in its own manifest, so list the
release one (and, in a debug launcher's manifest, any test applicationIds you use):

```xml
<uses-permission android:name="dev.dawnofwar911.enhancedglance.permission.READ_GLANCE" />
```

then `requestPermissions(arrayOf(<PERMISSION from meta-data>), …)` when the user picks Enhanced
Glance as the At a Glance provider. The permission only exists while Enhanced Glance is installed,
so request it after discovery finds the service (if Enhanced Glance is installed after the
launcher, the request still works at runtime). Without it, `bindService` throws
`SecurityException`; treat that as "ask for the permission".

## 3. AIDL

Copy both files **unchanged, same package** into the launcher (`src/main/aidl/dev/dawnofwar911/enhancedglance/api/`)
and enable `buildFeatures { aidl = true }`. The interface descriptor and the explicit transaction
codes are the contract. Both files are also published in
[origami-core](https://github.com/dawnofwar911/origami-core) (`core-protocol`), which Enhanced Glance
and Origami build against.

`IGlanceProvider.aidl`:

```aidl
package dev.dawnofwar911.enhancedglance.api;

import android.os.Bundle;
import dev.dawnofwar911.enhancedglance.api.IGlanceListener;

interface IGlanceProvider {
    int getVersion() = 1;
    Bundle getTargets() = 2;
    void registerListener(IGlanceListener listener) = 3;
    void unregisterListener(IGlanceListener listener) = 4;
    boolean performAction(String targetId, String actionId) = 5;
    void requestUpdate() = 6;
    boolean performActionWithOptions(String targetId, String actionId, in Bundle activityOptions) = 7;
    Bundle getActionIntent(String targetId, String actionId) = 8;
    void setHostSpace(in Bundle space) = 9; // v2
}
```

`IGlanceListener.aidl`:

```aidl
package dev.dawnofwar911.enhancedglance.api;

oneway interface IGlanceListener {
    void onTargetsChanged(long generation) = 1;
}
```

| Method | What it does |
| --- | --- |
| `getVersion()` | The API version the app speaks (`2`; `1` before 2026-12-31). |
| `getTargets()` | The cards as a Bundle (schema below), in the app's order, front card first. If Enhanced Glance's process was just started it renders from its caches first (at most ~4 s), so call it off the main thread. |
| `registerListener(l)` | `l.onTargetsChanged(generation)` is called whenever the cards change (anything a launcher would draw). The listener carries no cards: call `getTargets()` then. Listeners die with the binding (RemoteCallbackList). |
| `unregisterListener(l)` | Stop notifications. |
| `performAction(targetId, actionId)` | Runs a card's tap, action or button inside Enhanced Glance (section 5). Returns `false` if the card or action is gone. |
| `requestUpdate()` | Asks for a fresh render from caches now (the launcher came into view, the screen turned on). Replaces Origami's `LauncherVisibility` hook. Changes arrive through the listener. |
| `performActionWithOptions(targetId, actionId, options)` | `performAction` with the launcher's own `ActivityOptions.toBundle()` (launch animation, display). Enhanced Glance adds its background-activity-start opt-in on top. `null` options = `performAction`. |
| `setHostSpace(space)` | v2: the space the launcher draws the cards in (screens, size in dp, rows, posture, whether it allows wide). The app answers through `getTargets()` with a `wide` payload for it (section 13). Never blocks; only call it when `getVersion() >= 2`. |
| `getActionIntent(targetId, actionId)` | The PendingIntent behind a tap, action or button, for the launcher to send itself: `{"pendingIntent": PendingIntent, "kind": "activity" \| "button"}`, or `null` if the card or action is gone or has nothing to send. |

`"__host__"` is no card: every `"__host__"` action (the removed `set_host_key` and
`import_settings`, sections 11 and 12) returns `false`.

`targetId` is the target's `id`; `actionId` is any of:

- `"header"` or `"base"`: the card's header / base tap;
- an action's own `id` (the `id` in `headerAction` / `baseAction`);
- a button's own `id` (section 4), e.g. `"button.action1"`;
- legacy `"button:<n>"` (the button's index), still accepted for clients written before v1 final.

All calls are synchronous binder calls except `onTargetsChanged` (oneway). Call them off the main
thread. Methods 7 and 8 are new in v1 final: on a pre-final build they return `false` / `null`
(the old binder doesn't know their codes), so fall back to `performAction` and the Bundles'
`pendingIntent`.

## 4. Schema

`getTargets()` returns:

| Key | Type | |
| --- | --- | --- |
| `version` | int | API version of this Bundle (`1`) |
| `generation` | long | Bumped on every change; matches `onTargetsChanged` |
| `targets` | `ArrayList<Bundle>` | The cards **in the app's order, front card first**. Authoritative: see section 6 |

Each target Bundle mirrors Origami's `SmartspaceTarget` (`app.lawnchair.smartspace.model`):

| Key | Type | Origami field |
| --- | --- | --- |
| `id` | String | `id` |
| `rank` | int | the card's place in the app's order, `0` = front (v1 final). Equal to its index in `targets` |
| `score` | float | `score`. Non-increasing down the list (the front card is already lifted, as `GlanceRanker` does), so a pager that stable-sorts by score keeps the app's order. Informational: never re-rank by it |
| `featureType` | String | `featureType.name`, e.g. `FEATURE_CALENDAR`; `FeatureType.valueOf()`, fall back to `FEATURE_UNDEFINED` for names you don't know |
| `headerAction` | Bundle? | `headerAction` (action, below) |
| `baseAction` | Bundle? | `baseAction` |
| `bold` | Bundle? | `bold: GlanceBold.Info` (below) |
| `glanceButtons` | `ArrayList<Bundle>`? | `glanceButtons: List<GlanceButton>` |

Action Bundle (`SmartspaceAction`):

| Key | Type | |
| --- | --- | --- |
| `id` | String | pass to `performAction` / `getActionIntent` (or use `"header"` / `"base"`) |
| `title` | CharSequence | may be empty (the date card) |
| `subtitle` | CharSequence? | e.g. the temperature on the date card |
| `contentDescription` | CharSequence? | |
| `icon` | `android.graphics.drawable.Icon`? | resource icons (in the provider's package, single-colour glyphs: tint them; the weather icons are in colour) or bitmaps |
| `pendingIntent` | PendingIntent? | immutable, owned by Enhanced Glance; send it on tap (section 5). Absent when the card has no tap |
| `titleFormat` | String? | **Header action only** (2026-12-29). While a timer runs (phone or Google Home speaker): the title with the time left as `%s`, e.g. `"Timer · %s left"`. A `java.util.Formatter` format with exactly one `%s` and every literal `%` doubled (the same string Enhanced Glance's own 1-row widget gives its Chronometer). Sent only together with `countdownEndsAt` |
| `countdownEndsAt` | long? | **Header action only** (2026-12-29). Epoch ms the countdown in `titleFormat` reaches zero. Absent when paused, ringing or not a timer |
| `emphasis` | ArrayList<String>? | **Header action only** (2026-12-29). Substrings of the title, subtitle or bold support to emphasise (bold or accent), e.g. the F1 card's followed drivers in its top 3 or podium (`["NOR"]`). The CharSequences carry the same as bold `StyleSpan`s. Absent when there is nothing to emphasise |
| `subtitleParts` | `ArrayList<Bundle>`? | (2026-12-31, additive) the subtitle as whole parts, in order; see **Fitting a subtitle** below. Absent when the card has none: draw `subtitle` as ever |

**Ticking a 1-row title** (Origami's default height): when the header has both keys, draw
`String.format(titleFormat, GlanceTimers.formatRemaining(countdownEndsAt - now))` once a second
(`"4:32"`, `"1:02:03"`; Origami's `GlanceTimers.formatRemaining` is the same function) until
`countdownEndsAt`, then fall back to `title`. Show **whole seconds rounded down**
(`(countdownEndsAt - System.currentTimeMillis()).coerceAtLeast(0) / 1000`), exactly as
`android.widget.Chronometer` counts down and as Samsung Clock's Now Bar / heads-up show it: 758.4 s
left is `12:38`, and the last second reads `0:00` (2026-12-31; until then this said to round up,
which ran a second behind the phone's own timer). Redraw just after each whole second
(`(remaining % 1000)` ms, or 1000 at an exact boundary, plus a few ms); a rolling-digit animation
should have the new digit in place at the boundary, not start rolling there. `title` always carries the value at render time, so a
launcher that ignores the keys still shows a correct (minute-fresh) title. Enhanced Glance stops
sending the keys once the end has passed and re-renders when the timer rings, pauses or is
dismissed. The 2-row layout keeps using the bold `countdownEndsAt`.

The card's tap is always a PendingIntent: Intents and `onClick` runnables never cross the process.

Bold Bundle (`GlanceBold.Info`, the 2-row layout); every key optional:

| Key | Type | |
| --- | --- | --- |
| `eyebrow` | CharSequence | small label above |
| `headline` | CharSequence | big line; scores may carry `StyleSpan`/`RelativeSizeSpan` |
| `support` | CharSequence | line under it |
| `supportParts` | `ArrayList<Bundle>`? | (2026-12-31, additive) `support` as whole parts, the same shape as `subtitleParts` |
| `progress` | float | 0..1; absent = no track |
| `visuals` | `ArrayList<Icon>` | up to two (crests, a flag) |
| `visualStyle` | String | `PLAIN`, `ROUNDED` or `TONAL` (`GlanceBold.VisualStyle`) |
| `numeric` | boolean | tabular / rolling digits |
| `countdownEndsAt` | long | epoch ms (exact, not rounded); the view counts down by itself, whole seconds rounded down like a Chronometer (see "Ticking a 1-row title") |
| `progressStartAt`, `progressEndAt` | long | epoch ms; the track fills by itself |

`sample` is never sent (it's for in-app previews).

**Fitting a subtitle** (`subtitleParts` / `supportParts`, additive 2026-12-31; not in origami-core
yet). Each part is a Bundle: `text` (String), `short` (String?, a shorter way to say the same,
"1 h 6 min" for "1 h 6 min to work") and `priority` (int, higher is kept longer: 1 a detail that
goes first, 2 worth showing, 3 the point of the card, 100 never dropped). The parts joined with
`" · "` are exactly the full subtitle. To fit a width, start from every part in full and, while the
line is too wide, take the lowest-priority part (the later one of equal priority): use its `short`
if it has one, else drop it whole; never drop the last part, and never cut inside a part. Then put
back what still fits: dropped parts (highest priority first, short form when there is one), and
full text for shortened parts. On the 2-row layout, a launcher that puts the title's rest ("Snow
from Fri 3 am" of "Yellow warning · Snow from Fri 3 am") in front of the subtitle measures it first
and fits the parts into what is left. `GlanceSubtitle.fit` / `fitAfter` in Enhanced Glance is the
reference (JVM-tested). While a card has parts, `subtitle` / `support` carry them **already fitted**
for a narrow Glance (the narrowest surface from `setHostSpace`, else 320 dp, less 32 dp, at 18 sp,
with the 2-row title's rest in front), so a launcher that ignores the parts still shows no "…";
`subtitle` may then be absent when nothing fits after the title's rest. The title is never split:
a launcher may shrink it one text step before it ellipsizes.

Button Bundle (`GlanceButton`, up to two per card, drawn as Origami's tonal pills):

| Key | Type | |
| --- | --- | --- |
| `id` | String | **v1 final.** Stable id, unique within its card, the same on every render while the card shows that button. Always starts `button.`: `button.action1` / `button.action2` (a posted card's buttons), `button.media.play` / `.pause` / `.next` (the phone's own media session), `button.cast.play` / `.pause` / `.next`, `button.ha.media_play_pause` / `button.ha.media_next_track`, `button.timer.stop` / `.pause` / `.resume` / `.cancel` / `.reset` / `.add_time` / `.restart` / `.other` (a phone timer's clock app action). Treat it as opaque |
| `label` | String | the button's text |
| `url` | String? | https url a posted card's button POSTs to; null on a house player's button |
| `confirm` | boolean | the sender asked for "Are you sure?" before pressing |
| `house` | boolean | a Now Playing button (the phone's session, Cast or Home Assistant: play, pause, next) or a phone timer's button: no url, Enhanced Glance sends it |
| `primary` | boolean? | additive (1 Jan 2027): the one button to press, a ringing phone timer's **Stop**; draw it with more weight (Enhanced Glance's widget sets it in bold; a filled pill suits a launcher). Absent = false |
| `role` | String? | additive (1 Jan 2027), phone timer buttons only: `stop` / `pause` / `resume` / `cancel` / `reset` / `add_time` / `restart` / `other` / `open` (a ringing timer whose notification has nothing that stops it: opens the clock app's ringing screen), for an icon or accessibility text. Pressed like any other button |
| `pendingIntent` | PendingIntent | opens Enhanced Glance's own confirm dialog when `confirm` is set, then presses; send it while you are in front. Kept for compatibility |

The date card is a normal target with `featureType = FEATURE_WEATHER`, an empty title and the
temperature as subtitle; draw it as Origami draws its date card.

## 5. Taps, actions and buttons

Every tap, card action and button is addressed by `(targetId, actionId)` and can be run through
`performAction`. How an activity gets started matters on Android 14+, which blocks activity starts
from an app in the background (Enhanced Glance is, while the launcher is in front).

**Card taps (they open an activity). Recommended: the launcher sends the PendingIntent.** You are
in front, so the start is yours to allow. Take `pendingIntent` from the action Bundle (or ask
`getActionIntent(targetId, actionId)` for a fresh one) and send it with your own options and the
background-activity-start opt-in:

```kotlin
val options = ActivityOptions.makeScaleUpAnimation(view, 0, 0, view.width, view.height).apply {
    if (Build.VERSION.SDK_INT >= 36) {
        setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS)
    } else if (Build.VERSION.SDK_INT >= 34) {
        @Suppress("DEPRECATION")
        setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
    }
}
pendingIntent.send(context, 0, null, null, null, null, options.toBundle())
```

**Alternative: let Enhanced Glance start it** with `performAction` or, to keep your launch
animation, `performActionWithOptions(targetId, actionId, options.toBundle())`. This only works on
Android 14+ while the launcher is visible **and** bound the service with
`Context.BIND_ALLOW_ACTIVITY_STARTS` (that flag lends the launcher's right to start activities to
the bound app). Without it Android drops the start silently and the call still returns `true`.
Use it as the fallback when your own `send` throws (`PendingIntent.CanceledException`: the card
changed), not as the first choice.

**Buttons (they don't open anything; they POST, drive a speaker, or fire a clock app's own
timer action).** Route them by id:

- No `confirm`: `performAction(targetId, button.id)`. Enhanced Glance presses it and shows the
  result as a toast ("Done" / "Couldn't reach …").
- `confirm` set, **launcher draws its own confirm** (Origami's dialog: title `"<label>?"`, the
  label as the positive button, Cancel): call `performAction(targetId, button.id)` only after the
  user confirms. `performAction` presses without asking, so never call it for an unconfirmed
  `confirm` button.
- `confirm` set, **let Enhanced Glance ask**: send the button's `pendingIntent` (or the one
  `getActionIntent(targetId, button.id)` returns, `kind = "button"`) as above. It opens Enhanced
  Glance's own small confirm dialog, then presses. It's an activity, so send it while you are in
  front, with the opt-in.

A phone timer's button (`button.timer.*`, `house`, no `confirm`) fires the clock app's own
notification action PendingIntent (Stop, Pause, Resume, Cancel...) from Enhanced Glance's
notification listener, looked up again at press time, so a timer that moved on is never sent the
wrong action ("That timer has already changed" toast). The clock apps' actions start a service or
broadcast, which needs nothing from the launcher; an action that would open one of the clock app's
screens is best sent through the button's `pendingIntent` (in front, with the opt-in).

A launcher should not POST a button's `url` itself: house buttons have none, and Enhanced Glance
debounces, de-duplicates in-flight requests and reports the result.

`performAction` returns `false` when the card or action is gone (the cards changed since your last
`getTargets()`); reload and redraw then.

## 6. Card order

**The app's card order is authoritative.** `targets` is already ranked: which card is in front
(with the ranker's hysteresis, so the front doesn't flicker), what follows, and which sources are on
at all. A launcher:

- must draw the cards in list order (`rank` 0, 1, 2, …) and must not re-rank, re-sort, pin or
  promote cards by its own rules;
- may show fewer than all (a prefix of the list, e.g. "one card at a time" shows `rank` 0), and may
  page or rotate through them in order;
- should hide or disable its own ranking settings (card priorities, front-card rules, per-source
  toggles that decide order) while Enhanced Glance is the provider. Those settings live in
  Enhanced Glance's own settings screen; link to it instead.

**Opening Enhanced Glance's settings.** `SettingsActivity` (the settings home, also the app's
launcher icon) is exported and answers `android.intent.action.APPLICATION_PREFERENCES` with
category `DEFAULT`. A launcher opens it with:

```kotlin
startActivity(
    Intent(Intent.ACTION_APPLICATION_PREFERENCES)
        .setPackage("dev.dawnofwar911.enhancedglance")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
)
```

No permission is needed. Origami uses this since its PR #42 (`cfcb107`). The plain launch intent
(`getLaunchIntentForPackage`) opens the same screen.

If a pager insists on sorting by `score`, a stable descending sort keeps the order, because scores
never rise down the list.

## 7. Versioning

- `getVersion()`, the `version` key and the `API_VERSION` meta-data say what the app speaks. This
  document is version 2 (v1 final plus `setHostSpace` and the `wide` payload).
- New methods are only added at the end of the AIDL with new transaction codes; existing codes
  never change meaning. A launcher built against v1 keeps working with later versions.
- New Bundle keys and meta-data may appear at any time; ignore keys you don't know. Keys are never
  repurposed or removed. A breaking change would get a new action name (`…GLANCE_PROVIDER_V2`),
  not a silent change.
- Don't call a method newer than the provider's `getVersion()`: an older binder doesn't know its
  transaction code (the call returns `false` / `null`).

## 8. Lifecycle and battery

- Bind while the At a Glance is in view (`onStart`/`onResume`), unbind in `onStop`. The service is
  a plain bound service, no foreground service: Enhanced Glance's process lives while you're bound
  and its normal alarms and jobs keep the cards fresh. Bind with `BIND_AUTO_CREATE or
  BIND_NOT_FOREGROUND`, plus `BIND_ALLOW_ACTIVITY_STARTS` on Android 14+ if you use
  `performAction` for taps (section 5).
- On connect: `registerListener`, then `getTargets()` once, then `requestUpdate()`.
- While at least one launcher is bound, Enhanced Glance treats the At a Glance as on screen (its
  "poll window", Origami's `LauncherVisibility`): Google Home speaker timers and the house Now
  Playing cards (Cast, Home Assistant) poll live, as they do on Origami's home screen. Unbinding
  when the At a Glance leaves the screen is what stops that polling.
- After any launcher asks for cards, Enhanced Glance keeps rendering for about two days even with no
  widget placed; then it goes quiet until a launcher asks again.

## 9. Kotlin client snippet

Discovery by action and meta-data, button routing by id, taps sent by the launcher with the
`performAction` fallback.

```kotlin
class GlanceClient(private val context: Context, private val onCards: (List<Bundle>) -> Unit) {
    companion object {
        const val ACTION = "dev.dawnofwar911.enhancedglance.action.GLANCE_PROVIDER"
        const val META_VERSION = "dev.dawnofwar911.enhancedglance.API_VERSION"
        const val META_PERMISSION = "dev.dawnofwar911.enhancedglance.PERMISSION"
        const val META_PACKAGE = "dev.dawnofwar911.enhancedglance.PACKAGE"
        const val RELEASE_PACKAGE = "dev.dawnofwar911.enhancedglance"
    }

    /** One installed provider, from its service meta-data. */
    data class Provider(val component: ComponentName, val permission: String, val version: Int)

    @Volatile private var provider: IGlanceProvider? = null
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private val listener = object : IGlanceListener.Stub() {
        override fun onTargetsChanged(generation: Long) = io.execute { load() }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            provider = IGlanceProvider.Stub.asInterface(binder)
            io.execute {
                runCatching {
                    provider?.registerListener(listener)
                    load()
                    provider?.requestUpdate()
                }
            }
        }
        override fun onServiceDisconnected(name: ComponentName) { provider = null }
    }

    /** Every package exposing the action (release, debug, test ids); release first. */
    fun discover(): List<Provider> = context.packageManager
        .queryIntentServices(Intent(ACTION), PackageManager.GET_META_DATA)
        .mapNotNull { it.serviceInfo }
        .map { si ->
            val meta = si.metaData
            val pkg = meta?.getString(META_PACKAGE) ?: si.packageName
            Provider(
                component = ComponentName(pkg, si.name),
                permission = meta?.getString(META_PERMISSION) ?: si.permission ?: "$pkg.permission.READ_GLANCE",
                version = meta?.getInt(META_VERSION, 1) ?: 1,
            )
        }
        .sortedByDescending { it.component.packageName == RELEASE_PACKAGE }

    fun hasPermission(p: Provider) = context.checkSelfPermission(p.permission) == PackageManager.PERMISSION_GRANTED

    fun start(p: Provider): Boolean {
        if (!hasPermission(p)) return false // requestPermissions(arrayOf(p.permission), …)
        var flags = Context.BIND_AUTO_CREATE or Context.BIND_NOT_FOREGROUND
        if (Build.VERSION.SDK_INT >= 34) flags = flags or Context.BIND_ALLOW_ACTIVITY_STARTS
        return try {
            context.bindService(Intent(ACTION).setComponent(p.component), connection, flags)
        } catch (e: SecurityException) {
            false // permission revoked: ask again
        }
    }

    fun stop() {
        runCatching { provider?.unregisterListener(listener) }
        runCatching { context.unbindService(connection) }
        provider = null
    }

    private fun load() {
        val feed = runCatching { provider?.getTargets() }.getOrNull() ?: return
        feed.classLoader = context.classLoader
        // Already in the app's order: never re-sort (section 6).
        val targets = BundleCompat.getParcelableArrayList(feed, "targets", Bundle::class.java).orEmpty()
        main.post { onCards(targets) }
    }

    /** A card tap: send the PendingIntent ourselves (we're in front), else ask the app. */
    fun tap(targetId: String, action: Bundle, options: ActivityOptions = ActivityOptions.makeBasic()) {
        if (Build.VERSION.SDK_INT >= 36) {
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS)
        } else if (Build.VERSION.SDK_INT >= 34) {
            @Suppress("DEPRECATION")
            options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        }
        val pi = BundleCompat.getParcelable(action, "pendingIntent", PendingIntent::class.java)
        val sent = pi != null && runCatching { pi.send(context, 0, null, null, null, null, options.toBundle()) }.isSuccess
        if (!sent) {
            val actionId = action.getString("id") ?: return
            io.execute { runCatching { provider?.performActionWithOptions(targetId, actionId, options.toBundle()) } }
        }
    }

    /**
     * A button: route it by its stable id. For a confirm button, call this only after the
     * launcher's own "<label>?" dialog was accepted (or send its pendingIntent to let the app ask).
     */
    fun press(targetId: String, button: Bundle) {
        val id = button.getString("id") ?: return
        io.execute { runCatching { provider?.performAction(targetId, id) } }
    }
}

// Mapping one card to Origami's model:
fun Bundle.toTarget(): SmartspaceTarget = SmartspaceTarget(
    id = getString("id")!!,
    headerAction = getBundle("headerAction")?.toAction(),
    baseAction = getBundle("baseAction")?.toAction(),
    score = getFloat("score"),
    featureType = runCatching { SmartspaceTarget.FeatureType.valueOf(getString("featureType")!!) }
        .getOrDefault(SmartspaceTarget.FeatureType.FEATURE_UNDEFINED),
    bold = getBundle("bold")?.toBold(),
    glanceButtons = BundleCompat.getParcelableArrayList(this, "glanceButtons", Bundle::class.java).orEmpty()
        // Keep the id with the button (or alongside it) so the press can be routed by id.
        .map { GlanceButton(it.getString("label")!!, it.getString("url"), it.getBoolean("confirm")) },
)

fun Bundle.toAction() = SmartspaceAction(
    id = getString("id")!!,
    icon = BundleCompat.getParcelable(this, "icon", Icon::class.java),
    title = getCharSequence("title") ?: "",
    subtitle = getCharSequence("subtitle"),
    contentDescription = getCharSequence("contentDescription"),
    pendingIntent = BundleCompat.getParcelable(this, "pendingIntent", PendingIntent::class.java),
)

fun Bundle.toBold() = GlanceBold.Info(
    eyebrow = getCharSequence("eyebrow"),
    headline = getCharSequence("headline"),
    support = getCharSequence("support"),
    progress = if (containsKey("progress")) getFloat("progress") else null,
    visuals = BundleCompat.getParcelableArrayList(this, "visuals", Icon::class.java).orEmpty(),
    visualStyle = runCatching { GlanceBold.VisualStyle.valueOf(getString("visualStyle")!!) }
        .getOrDefault(GlanceBold.VisualStyle.PLAIN),
    numeric = getBoolean("numeric"),
    countdownEndsAt = if (containsKey("countdownEndsAt")) getLong("countdownEndsAt") else null,
    progressStartAt = if (containsKey("progressStartAt")) getLong("progressStartAt") else null,
    progressEndAt = if (containsKey("progressEndAt")) getLong("progressEndAt") else null,
)
```

Origami then feeds the list to its existing `BcSmartspaceView` pager in the order given, as it does
with its own `SmartspaceProvider.targets`.

## 10. Smartspacer path (for reference)

Enhanced Glance is also a Smartspacer plugin (`com.kieronquinn.smartspacer:sdk-plugin:1.1.2`, the
same `sdk-core` 1.1.2 as `sdk-client` 1.3):

- Target provider `dev.dawnofwar911.enhancedglance.smartspacer.target`: the same ranked cards, front
  card first, minus the date card. Basic template; a live or finished football match with both
  crests becomes the Head-to-Head template. Taps are Enhanced Glance's PendingIntents.
- Complication `dev.dawnofwar911.enhancedglance.smartspacer.weather`: the weather icon and
  temperature beside Smartspacer's own date.
- Smartspacer is told (`notifyChange`) whenever a render changes the cards.

That path shows title, subtitle and icon only: no bold 2-row layout, progress or live countdowns.
The header `titleFormat` / `countdownEndsAt` keys (section 4) are native-API only: Smartspacer's
`Text` has no countdown, so its timer cards show the end time as before.

## 11. Launcher host key (removed)

**Removed: Enhanced Glance accepts no launcher key.** `set_host_key` let a launcher hand Enhanced
Glance its own GLANCE_POST key (Origami did, after each bind, trusted by its `origami-release`
signing certificate through `hasSigningCertificate`; other launchers were asked about in settings),
and Origami relayed the Cards API broadcasts sent to it to Enhanced Glance with that key. Home
Assistant and Tasker now post to Enhanced Glance directly with its own key, so both halves are gone:
Origami PR #40 (`d2d370f`) deletes its relay and no longer sends a key, and Enhanced Glance has no
handler for it.

- `performActionWithOptions("__host__", "set_host_key", …)` now returns `false`, as any unknown
  `"__host__"` action does, and nothing is stored. A launcher needn't check versions first.
- The only ways to post are those in [GLANCE_API.md](GLANCE_API.md): Enhanced Glance's own key
  (with "Allow apps to post" on), a trusted package (Android 14+, identity shared), or the
  `POST_GLANCE` permission. Both action names (`dev.dawnofwar911.enhancedglance.action.*` and
  Origami's legacy `dev.dawnofwar911.foldlauncher.action.*`) still work, sent to Enhanced Glance.
- The "Use Origami's key" setting, the key request dialog and the "Launchers allowed to share their
  key" list are gone. On the first start after the upgrade Enhanced Glance clears any stored
  launcher key, its name and switch, and the launcher trust answers, once (a prefs version in the
  cards store marks it done).
- Binding is unaffected: a launcher holding `READ_GLANCE` binds `GlanceProviderService` for cards,
  actions and visibility exactly as in sections 1-10. Origami's own check that the provider it
  binds is Enhanced Glance (its pin of Enhanced Glance's signing certificate) is separate and
  unchanged.
- Cards already posted through the relay keep their source `launcher` until they expire or are
  removed.

## 12. Settings import (removed)

**Removed: the one-time Origami hand-over is done.** `import_settings` moved Origami's built-in
Glance settings and credentials into Enhanced Glance once, in December 2026, when Origami removed
its built-in At a Glance. The hand-over ran on the phone it was for, Origami no longer sends it
(its exporter is deleted), and Enhanced Glance no longer has the entry point: a
`performActionWithOptions("__host__", "import_settings", …)` call now returns `false`, as any
unknown `"__host__"` action does, and nothing is read or written. A caller that passed a
`ResultReceiver` gets no reply. (While it existed, the `result` receiver had to be a plain
`android.os.ResultReceiver`, made with `ResultReceiver.CREATOR.createFromParcel` after
`writeToParcel`, never an anonymous `object : ResultReceiver(handler) {}` subclass, which the
receiving process can't unparcel.)

## 13. Wide At a Glance (v2, glance-wide v1)

The full contract is Origami's [`docs/contracts/glance-wide-v1.md`](https://github.com/dawnofwar911/origami/blob/main/docs/contracts/glance-wide-v1.md);
keys are origami-core `GlanceWide` / `GlanceHost` (v0.3.0) and the shared fixtures are in
origami-core `fixtures/glance-wide-v1/` (this repo's `core/` submodule). Enhanced Glance decides
**what** (cards, order, layout A / B / C, tiles next or pinned, panels, charts); the launcher decides
**where and how big** and draws the payload with its own views.

- **setHostSpace** (code 9): kept per caller (binder uid), in memory only (a launcher sends it again
  on every connect). The work runs on a worker thread (`GlanceWideBundles.onHostSpace`); when the
  wide payload it gets would change, the generation is bumped and the listeners are called.
- **getTargets**: top-level `version` is 2. While the caller's space has `wideAllowed` and an
  `inner` or `main` surface at least 600 dp wide, the feed carries `wide` (one layout per such
  surface, active or not, so the inner layout is ready before an unfold; never the cover) and each
  card with a panel or a pinned source carries its own `wide` (`detail`, `panel`, `pinned`). The
  layout is the widget's own setting through `GlanceWide.kindFor` (Dashboard under 250 dp tall is
  Card + tiles; a launcher's 1-row Glance is still wide); `tileCount` 0 / 3 / 4, `tileMode` from
  Tiles show, `heroShare` 0.6 (B) / 0.625 (C), `room` compact for B and full for A and C. Panels are
  cut to the contract's limits (8 rows, 4 stats and chips, 12 hours, 6 steps, 48 bars, 12 labels,
  80 characters) rather than to a layout's room; the host caps each layout to its room. Forecast
  hours carry a resource `icon` and its `iconName`. The payload is kept under 64 KB (panels dropped
  from the back of the order if it ever were not). `tileTitle` / `tileSubtitle` are not sent: the
  header lines are the tiles' text (the host turns the empty date-card title into the live date).
- **Tiles in one order, panels that fit** (2 Jan 2027; no new keys): every card carries the same
  `tileIds` (`GlanceWideWire.tileIds`: the cards in page order, the pinned sources first with Tiles
  show › Pinned, at most 8) whenever a layout has tiles, so the host's rule (skip the card in front,
  keep the order) lists the other cards in one order while paging instead of the `next` fill's
  rotation. A card's panel is left out when the card's headline or eyebrow (beside its visuals) would
  be cut beside it but fits the hero alone, and a `stats` panel when its figures don't fit their
  columns whole; a chart then drops only its figures (`GlanceWideWire.fitWidth`, measured with the
  system font at the host's sizes: card 55 % of B's hero / half in A and C, 40 dp inset, 64 dp
  visuals, headline 24 sp bold block or 16 sp 1-row, figures 22 sp bold x the panel's text scale).
- **Room and tiles from the real size** (additive, 2 Jan 2027; no new keys): `room` and `tileCount`
  are worked out from the surface's `widthDp` / `heightDp` / `fontScale` (`GlanceWideWire.roomFor`,
  `tileCountFor`) rather than fixed per layout. The panel's size is the host's geometry (section
  5.3: A half the width; B 45 % of the hero's 60 %; C half the width of the hero's 62.5 % of the
  height, 12 dp gaps); from it: hours = width / 44 dp (2..12), stats = width / 68 dp (1..4), chips
  = width / 80 dp (1..4), bars = width / 4 dp (12..48), rows = (height - 18) / 26 dp but never
  fewer than the v1 room (up to 8; the host shows the rows that fit, whole), chartStats 2 only on a
  panel at least 120 dp tall. B's `tileCount` is how many 40 dp tiles the height stacks (1..3; a
  1-row ~88 dp Glance gets 2); A 0, C 4. At fixture 01's 828 x 236 dp B keeps the compact width
  figures (3 stats, 4 hours, 2 chips) with 8 rows, 48 bars and 2 chart figures; fixture 01's `room`
  (the v1 defaults) is the only key `GlanceWideWireTest` doesn't compare. Sizes in dp at font scale 1.
- **Panel contents**: sources put up to `GlanceWide.MAX_PANEL_ROWS` (8) rows and 4 countdown figures in
  a panel and the forecast up to 12 hours, each layout showing what its room holds. The forecast
  (`hourly`) carries a `caption` (today's conditions and high / low; `caption` is optional on every
  panel type, section 4.3) only when every wide layout's panel is at least 120 dp tall
  (`GlanceWideWire.fitHeight`), so a 1-row Glance keeps the hours alone.
- **Preview cards**: launchers get the samples in one fixed order for the whole preview
  (`GlancePreview.forLauncher`, `SmartspaceProvider.Result.launcherTargets`), not a new front card
  every 4 s (the widget still cycles): re-ordering made a host rebuild every card each frame.
- **Hosted by Origami**: `OrigamiGlanceHost` calls Origami's `getHost` on every resume of this
  app's screens and on `GLANCE_HOST_CHANGED`. Hosted = Origami is home and `getHost` answers
  version 1 with `hosting` (`GlanceHostRule`, tested). While hosted and no Enhanced Glance widget is
  placed, Appearance hides the widget-only options (height, plate, plate opacity, text colour,
  paging, rotation, tile plates) and the health check drops "No widget"; with a widget placed too
  they stay, grouped under "Enhanced Glance widget" (docs/SETTINGS.md).
- **Tests**: `GlanceWideFixturesTest` runs every fixture case with this app's rules;
  `GlanceWideWireTest` encodes the real payload to the fixtures' JSON shape and checks the limits.

## 14. Glance settings across Origami and Enhanced Glance (glance-settings v1)

The full contract is Origami's `docs/contracts/glance-settings-v1.md` (Origami PR #68); keys are
origami-core `GlanceSettings` (v0.4.0) and the shared fixtures origami-core `fixtures/glance-settings-v1/`,
both used straight from the `core` submodule (the app's code imports `dev.dawnofwar911.core.protocol.GlanceSettings`;
`GlanceSettingsRulesTest` reads `core/fixtures/glance-settings-v1`). Additive: no AIDL change, glance-wide v1
unchanged, launcher API stays 2. Enhanced Glance still decides **what** (the layout), Origami
**where and how big**; while Origami hosts there is one place for both, Origami's Glance & Feed page.

- **Provider** `content://<applicationId>.glancesettings`, exported, `call()` only
  (`GlanceSettingsProvider`; rules in `GlanceSettingsRules`, pure, JVM-tested). First the caller
  check: `Binder.getCallingUid()` → `getPackagesForUid` → must be `dev.dawnofwar911.foldlauncher`
  with `hasSigningCertificate` for Origami's release key (`SigningPins.ORIGAMI_CERT_SHA256`,
  origami-release-2; the retired public fold-ci key is not accepted). Anything else gets `null`.
  - `getSettings` (extras `version` 1, `host`): `version` 1, `contract` `glance-settings`,
    `contractVersion` 1, `revision` (long), `sections`. Section `layout`: `glance_wide_layout`
    (choice, `screen` inner; `card` / `tiles` need `minWidthDp` 600, `dashboard` 600 × 250 dp with
    `fallback` `tiles`, the same thresholds as `GlanceWide.kindFor`), `glance_wide_tiles` (choice,
    `next` / `pinned`, inner), `glance_wide_pinned` (link, target `pinned`). Section `content`: links
    `cards` (target `cards`) and `header` (target `header`). Texts in the app's language.
  - `setSetting` (extras `key`, `value`, `revision`): a choice's option is written to the same pref
    Appearance writes (and the widget redrawn); reply `ok` plus the whole refreshed schema. Errors:
    `unknown_key`, `bad_value` (not an option, or not a String) with nothing written, `not_allowed`
    (a link). A stale `revision` isn't an error (last write wins); the same value again is `ok` with
    the revision unchanged.
- **Timing** (`GlanceSettingsStore`): every call answers in well under 1 s (Origami waits at most
  2.5 s). The values come from memory, kept current from the store; setSetting updates that memory
  and the revision and answers; the store write and the widget / feed redraw run afterwards on a
  background thread, the redraw once, 500 ms after the last change. Nothing slow (disk, network, a
  widget update) runs on the binder thread. Each call, and each refused caller with its reason
  (`not_origami_package`, `origami_signing_pin_mismatch`), is a `GlanceSettings` line in the debug
  report.
- **Backing while hosted**: Origami's plate (when on, frosted or not) is the one backing behind the
  cards and its small cards the one blur. Enhanced Glance sends no plate, blur, scrim or tile plate
  of its own in anything Origami draws (card Bundles, `wide` layouts, panels, tiles;
  `GlanceHostRule.backing`, `GlanceHostedBackingTest`). The widget's Plate / Tile plates settings
  apply to Enhanced Glance's own home screen widget only.
- **Revision and broadcast** (`GlanceSettingsSync`): the revision is bumped whenever the layout or
  Tiles show changes (Appearance or setSetting) and kept in a small private file;
  `dev.dawnofwar911.enhancedglance.action.GLANCE_SETTINGS_CHANGED` (extra `revision`) goes to
  Origami's package only, 500 ms after the last change.
- **Deep link**: `SettingsActivity` answers `dev.dawnofwar911.enhancedglance.action.OPEN_GLANCE_SETTINGS`
  (category `DEFAULT`) with extra `section`: `layout` / `pinned` → Appearance, `cards` → Cards,
  `header` → Date & time, `units` → Units & formats; anything else → the settings home.
- **Origami's host settings**: `OrigamiGlanceHost` reads `settingsVersion` (≥ 1) and `hostSettings`
  (version 1) from `getHost`, plus the measured `inner` surface; an older Origami without them is
  feature-detected (`GlanceSettingsRules.hostSettings` = null) and gets glance-wide v1 behaviour.
  Hosted (Origami home **and** `hosting`, unchanged) with host settings: one **Size and backdrop**
  link row (settings home: "Height, width, background · Origami"; top of Layout: "Set in Origami";
  no mirrored values) that opens Origami's page (`dev.dawnofwar911.origami.action.OPEN_GLANCE_SETTINGS`,
  `section` size / look / placement / layout; since Origami's settings stage E, PR #74, all four open
  Origami's one **Size and position** page, so the section only matters to an older Origami); Layout's
  wide layouts are radio rows (heading "Wide layout", grey "Inner screen") with a grey fit mark
  computed with the contract's section 5 rule (`fitLayout`, `grow`, `shownNow`: "Needs 3 rows on
  the inner screen", "Needs Full width in Origami", "Resize the Glance on the home screen", and
  "Showing Card + tiles until then" on the chosen one) and **Make bigger**: `startActivityForResult(REQUEST_GLANCE_SIZE)` with `minWidthDp` / `minHeightDp` (floats)
  and `reason` (the layout's name). This app never resizes anything. The result
  (`GlanceSizeRequest.outcome`, JVM-tested in `GlanceSizeRequestTest`):
  - `RESULT_CANCELED` with boolean extra `origami_opened_size_page` = true (Origami stage E, PR #74;
    the name is not in origami-core, `GlanceSizeRequest.EXTRA_OPENED_SIZE_PAGE`): Origami opened its
    Size and position page with the size it suggests; nothing has changed yet. **Not a decline**: no
    message; the row's button becomes **Finish in Origami** (reopens the page) and the app waits for
    `GLANCE_HOST_CHANGED` (and reads `getHost` on resume). After each fresh read
    (`GlanceSizeRequest.afterHostChange`): the layout now fits → it is selected; Origami's size
    unchanged → keep waiting; size changed but still doesn't fit → stop waiting, select nothing.
  - Plain `RESULT_CANCELED` (no extra): declined, already big enough, can't fit, or EG isn't the
    source; nothing changes and nothing is said.
  - `RESULT_OK` (an older Origami that resized in its own dialog): the layout is selected and
    `getHost` read again.
- **Wide follows Width** (Origami stage E): Origami's separate "Wide layouts" switch is gone; the
  host key `glance_wide_inner`, sent as `wideAllowed` (`GlanceHost.KEY_WIDE_ALLOWED` /
  `GlanceSettings.KEY_WIDE_ALLOWED`), now follows Origami's Width (Full width = wide allowed; Move
  anywhere keeps the stored value). Same key and meaning on the wire, so no change here beyond the
  wide-off hint: while `wideAllowed` is false, Wide layout is one row, "Needs Full width in Origami",
  that opens Origami's Size and position page.
  Hosted by an older Origami: as before, plus "Set the Glance size in Origami" (its
  `APPLICATION_PREFERENCES`). Not hosted: standalone, as before (one hint line when Origami is
  installed but not home).
- **Deep links in** (`OPEN_GLANCE_SETTINGS` to this app, `GlanceSettingsRules.routeFor`): section
  `layout` (Origami's "Content and layout" link) and the layout keys open the **Layout** page,
  `header` Layout › Date & time, `cards` / `content` Cards, `units` Look and units › Units & formats.
  Section names are unchanged; only this app's pages moved (Jan 2027).
- **Tests**: `GlanceSettingsRulesTest`: the schema equals `get-settings.json` (A1), setSetting
  `tiles` / `hexagon` as `set-setting.json` (A2), every `fit-cases.json` case and request (A3), and
  the caller check for both methods (A4), plus host settings feature detection and deep-link sections.

## Changelog

### Origami settings stage E: Size and position (2026-12-31)

- `REQUEST_GLANCE_SIZE`: `RESULT_CANCELED` + `origami_opened_size_page` = true means Origami opened
  its Size and position page; Enhanced Glance shows **Finish in Origami** and picks up the new size
  from `GLANCE_HOST_CHANGED` (selecting the layout once it fits); a plain `RESULT_CANCELED` stays a
  decline. `OPEN_GLANCE_SETTINGS` sections size / look / placement / layout all open Origami's Size
  and position page; Enhanced Glance's link row is "Size and position · Set in Origami · Open".
  `wideAllowed` (`glance_wide_inner`) now follows Origami's Width (Full width = allowed); wide-off
  hint "Set Width to Full width in Origami". Section 14. Origami PR #74; no origami-core change, no
  AIDL change; launcher API stays 2.

### glance-settings timing and backing (2026-12-31)

- `getSettings` / `setSetting` answer in well under 1 s (store write and redraw deferred, redraw
  debounced 500 ms); hosted payload rule "no backing of Enhanced Glance's own" written down and
  tested; `GlanceSettings` debug-report lines (section 14). No contract or AIDL change; launcher
  API stays 2.

### Subtitle parts (2026-12-31)

- Action `subtitleParts` and bold `supportParts` (additive, optional): the subtitle / support line
  as whole parts with a priority and an optional short form, so a launcher can fit it to its width
  without cutting a word (section 4, **Fitting a subtitle**). While a card has parts, `subtitle` /
  `support` are pre-fitted for a narrow Glance. No AIDL change; launcher API stays 2.

### glance-settings v1 (2026-12-31)

- New provider `<applicationId>.glancesettings` (`getSettings` / `setSetting`), broadcast
  `GLANCE_SETTINGS_CHANGED` to Origami, deep link `OPEN_GLANCE_SETTINGS`, and Origami's
  `hostSettings` read from `getHost` for the hosted settings (section 14). No AIDL change; launcher
  API stays 2; glance-wide v1 unchanged. Constants copied locally until origami-core v0.4.0 is tagged.

### v2: setHostSpace + wide (2026-12-31)

- Method 9 `setHostSpace(Bundle)`, `getVersion()` / `API_VERSION` meta-data / top-level `version`
  2, and the glance-wide v1 payload in `getTargets()` (section 13). origami-core v0.3.0. Everything
  in v1 is unchanged; a v1 launcher never calls code 9 and never gets `wide`.

### Settings entry point (2026-12-30)

- `SettingsActivity` answers `ACTION_APPLICATION_PREFERENCES` (category `DEFAULT`, package-scoped),
  so a launcher can open Enhanced Glance's settings home (section 6). Additive; no AIDL change.

### set_host_key removed (2026-12-29)

- **`set_host_key` removed** (section 11): Enhanced Glance no longer accepts any launcher key, and
  Origami (PR #40, `d2d370f`) no longer relays its Cards API or sends a key. The `"__host__"` action
  returns `false` like any unknown one. A stored launcher key and its settings are cleared once on
  upgrade. Posting takes Enhanced Glance's own key, a trusted package or `POST_GLANCE` only. No AIDL
  or binding change.

### import_settings removed, retired fold-ci certificate refused (2026-12-29)

- **`import_settings` removed** (section 12): the one-time Origami hand-over is done and Origami no
  longer calls it. The `"__host__"` action now returns `false` like any unknown one.
- **`set_host_key` no longer accepts Origami's retired `fold-ci` certificate** (section 11): only
  `origami-release` (v3 lineage) is trusted without asking.

### Launcher-key relay without "Allow apps to post", header emphasis (2026-12-29)

- The open receiver takes a broadcast carrying the launcher's `set_host_key` key even while "Allow
  apps to post" is off (section 11), so Origami's relayed Cards API works with the defaults.
- Header action `emphasis` (additive): ArrayList<String> of substrings to emphasise; the F1 card
  sends its followed drivers in the top 3 or podium. Title, subtitle and bold support may also carry
  bold `StyleSpan`s (they are CharSequences, sent with `putCharSequence`).

### Header countdown keys, import_settings (2026-12-29)

Additive, no AIDL change; v1 clients are unaffected.

- **Header action `titleFormat` + `countdownEndsAt`** while a phone or speaker timer runs, so a
  1-row card can tick its title every second (section 4). The Smartspacer path is unchanged.
- **`import_settings`**: `performActionWithOptions("__host__", "import_settings", options)` moves
  Origami's Glance settings and credentials into Enhanced Glance; fills only what is unset or at
  its default unless `overwrite`; reports per key through a `ResultReceiver`; Origami (by signing
  certificate) only. Removed since (section 12).

### Header keys in origami-core, Origami key rotated again (2026-12-30)

No API change. `titleFormat`, `countdownEndsAt` and `emphasis` are now also constants in
origami-core v0.1.2 (`GlanceBundles`), with the same values. Origami's release certificate is now
`origami-release-2` (`56:D4:D1:B3:…:B4:97`); Enhanced Glance does not check Origami's certificate
for anything (binding needs `READ_GLANCE`), so nothing changes for launchers.

### set_host_key trusts Origami's rotated key (2026-12-29)

No API change. `set_host_key` now trusts Origami's new release certificate
(`71:16:A6:5A:…:0F:FF`, APK Signature Scheme v3 rotation, Origami PR #34) via
`hasSigningCertificate`, and accepted the retired `fold-ci` certificate temporarily (no longer
accepted since; section 11).

### set_host_key caller check, stable button ids (2026-12-29)

Additive, no AIDL change.

- **`set_host_key` is restricted.** `READ_GLANCE` alone no longer stores a key: Origami signed
  with its CI certificate is trusted; any other caller's key waits for a one-time confirmation in
  Enhanced Glance's settings and the call returns `false` until then. Section 11.
- **Button PendingIntents carry the button's id.** The `pendingIntent` on a button Bundle and the
  one `getActionIntent` returns for a button now name the button by its stable `id`, not its
  position, so a card that changed between the read and the tap can't press another button.
- **Change notifications cover pictures and buttons.** The generation now also bumps when an
  icon or bold visual changes what it shows (a new weather icon at the same temperature, album
  art replacing the placeholder) and when a button's url, confirm or target changes.

### v1 final + set_host_key (2026-12-29)

Additive, no AIDL change; v1 clients are unaffected.

- **`set_host_key`**: `performActionWithOptions("__host__", "set_host_key", options)` with
  `dev.dawnofwar911.glance.host_key` (String, empty = clear) and `dev.dawnofwar911.glance.host_name`
  (String) stores the launcher's GLANCE_POST key. Returns `true` when stored; `READ_GLANCE`
  callers only. While stored and "Use the launcher's key" is on (default), GLANCE_POST /
  GLANCE_REMOVE broadcasts (both action names) are accepted with the launcher's key as well as
  Enhanced Glance's own key. Section 11.

### v1 final (2026-12-29)

All changes are additive; a client written against the v1 draft keeps working unchanged.

- **Button ids.** Every button Bundle carries `id`, stable and unique within its card
  (`button.action1`, `button.media.pause`, `button.cast.pause`, `button.ha.media_play_pause`, …). `performAction`
  routes taps (`"header"`/`"base"`), card actions (their `id`) and buttons (their `id`), including
  the confirm flow (launcher confirms, then `performAction`). `"button:<n>"` still works.
- **Activity starts on Android 14+.** New `performActionWithOptions` (code 7) takes the launcher's
  `ActivityOptions`; new `getActionIntent` (code 8) returns the PendingIntent for the launcher to
  send. `performAction` starts activities only with the launcher's `BIND_ALLOW_ACTIVITY_STARTS`
  grant. Recommended pattern documented (section 5). The `pendingIntent` fields stay.
- **Discovery by meta-data.** The service declares `PERMISSION` and `PACKAGE` meta-data beside
  `API_VERSION`; launchers discover any package exposing `GLANCE_PROVIDER` instead of hard-coding
  `dev.dawnofwar911.enhancedglance`. The permission is `${applicationId}.permission.READ_GLANCE`
  (the service now enforces its own package's name), so debug/test applicationIds work.
- **Card order is authoritative** (section 6). New target key `rank`; `score` is now guaranteed
  non-increasing down the list.

### v1 draft (2026-12, PR #3)

First version: `IGlanceProvider` codes 1–6, `IGlanceListener`, the target/action/bold/button
schema, `READ_GLANCE`, Smartspacer target and weather complication.
