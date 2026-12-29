# Enhanced Glance launcher API (version 1, final)

Enhanced Glance publishes its ranked At a Glance cards to launchers, so a launcher can draw them in
its own At a Glance (a sideways pager, live countdowns) instead of hosting the widget. There are
two ways in:

| | Smartspacer | Native API (this document) |
| --- | --- | --- |
| Needs | the Smartspacer app + its client SDK in the launcher | nothing but this app |
| Launcher draws with | Smartspacer's `BcSmartspaceView` | its own view (Origami: `BcSmartspaceView` + `GlanceBoldView`) |
| Card data | Smartspacer templates (title, subtitle, icon, head-to-head) | the full card: bold 2-row info, crests, progress, countdowns, buttons |

This document is the contract for the native API. Origami implements against it.

**Status: v1 final** (2026-12-29). The wire format is frozen: from here on it only grows by
additions (section 7). The changelog is at the end.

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
| `getVersion()` | The API version the app speaks (`1`). |
| `getTargets()` | The cards as a Bundle (schema below), in the app's order, front card first. If Enhanced Glance's process was just started it renders from its caches first (at most ~4 s), so call it off the main thread. |
| `registerListener(l)` | `l.onTargetsChanged(generation)` is called whenever the cards change (anything a launcher would draw). The listener carries no cards: call `getTargets()` then. Listeners die with the binding (RemoteCallbackList). |
| `unregisterListener(l)` | Stop notifications. |
| `performAction(targetId, actionId)` | Runs a card's tap, action or button inside Enhanced Glance (section 5). Returns `false` if the card or action is gone. |
| `requestUpdate()` | Asks for a fresh render from caches now (the launcher came into view, the screen turned on). Replaces Origami's `LauncherVisibility` hook. Changes arrive through the listener. |
| `performActionWithOptions(targetId, actionId, options)` | `performAction` with the launcher's own `ActivityOptions.toBundle()` (launch animation, display). Enhanced Glance adds its background-activity-start opt-in on top. `null` options = `performAction`. |
| `getActionIntent(targetId, actionId)` | The PendingIntent behind a tap, action or button, for the launcher to send itself: `{"pendingIntent": PendingIntent, "kind": "activity" \| "button"}`, or `null` if the card or action is gone or has nothing to send. |

One `(targetId, actionId)` pair is not a card: `performActionWithOptions("__host__", "set_host_key",
options)` hands Enhanced Glance the launcher's own GLANCE_POST key (section 11).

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

**Ticking a 1-row title** (Origami's default height): when the header has both keys, draw
`String.format(titleFormat, GlanceTimers.formatRemaining(countdownEndsAt - now))` once a second
(`"4:32"`, `"1:02:03"`; Origami's `GlanceTimers.formatRemaining` is the same function) until
`countdownEndsAt`, then fall back to `title`. `title` always carries the value at render time, so a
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
| `progress` | float | 0..1; absent = no track |
| `visuals` | `ArrayList<Icon>` | up to two (crests, a flag) |
| `visualStyle` | String | `PLAIN`, `ROUNDED` or `TONAL` (`GlanceBold.VisualStyle`) |
| `numeric` | boolean | tabular / rolling digits |
| `countdownEndsAt` | long | epoch ms; the view counts down by itself |
| `progressStartAt`, `progressEndAt` | long | epoch ms; the track fills by itself |

`sample` is never sent (it's for in-app previews).

Button Bundle (`GlanceButton`, up to two per card, drawn as Origami's tonal pills):

| Key | Type | |
| --- | --- | --- |
| `id` | String | **v1 final.** Stable id, unique within its card, the same on every render while the card shows that button. Always starts `button.`: `button.action1` / `button.action2` (a posted card's buttons), `button.media.play` / `.pause` / `.next` (the phone's own media session), `button.cast.play` / `.pause` / `.next`, `button.ha.media_play_pause` / `button.ha.media_next_track`. Treat it as opaque |
| `label` | String | the button's text |
| `url` | String? | https url a posted card's button POSTs to; null on a house player's button |
| `confirm` | boolean | the sender asked for "Are you sure?" before pressing |
| `house` | boolean | a Now Playing button (the phone's session, Cast or Home Assistant: play, pause, next): no url, Enhanced Glance sends it |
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

**Buttons (they don't open anything; they POST or drive a speaker).** Route them by id:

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
  Enhanced Glance's own settings screen; link to it (its launch intent) instead.

If a pager insists on sorting by `score`, a stable descending sort keeps the order, because scores
never rise down the list.

## 7. Versioning

- `getVersion()`, the `version` key and the `API_VERSION` meta-data say what the app speaks. This
  document is version 1, final.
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

## 11. One GLANCE_POST key for both (set_host_key)

Tasker and Home Assistant post cards with a broadcast that carries the user's key
(`GLANCE_POST` / `GLANCE_REMOVE`, Origami's action names `dev.dawnofwar911.foldlauncher.action.*`
or Enhanced Glance's `dev.dawnofwar911.enhancedglance.action.*`, extra `key`). Origami and
Enhanced Glance each have their own key. So that one automation needs only one key, the launcher
hands its key to Enhanced Glance over the native API. No AIDL change: it is a
`performActionWithOptions` call with a reserved target.

```kotlin
// After binding (and registerListener), and again whenever the launcher's key changes:
provider.performActionWithOptions("__host__", "set_host_key", Bundle().apply {
    putString("dev.dawnofwar911.glance.host_key", key)   // "" clears it
    putString("dev.dawnofwar911.glance.host_name", "Origami")
})
```

| Key | Type | Meaning |
| --- | --- | --- |
| `dev.dawnofwar911.glance.host_key` | String | The launcher's GLANCE_POST key. Empty clears the stored one. Trimmed; longer than 256 characters is refused. |
| `dev.dawnofwar911.glance.host_name` | String | The launcher's name for Enhanced Glance's settings ("Using Origami's key"). Up to 40 characters. |

- **Returns** `true` when stored (or cleared); `false` when the options or the key extra are
  missing, the key is too long, `actionId` under `"__host__"` is anything else, the caller is
  not trusted (below), or the key is waiting for the user's answer. A provider older than this
  change also returns `false` (`"__host__"` is no card), so a launcher needn't check versions
  first. A launcher simply sends it again after each bind, as Origami does.
- **Who may call it**: `READ_GLANCE` is needed, as for every method, but is not enough, since a
  stored key lets broadcasts carrying it post cards. The caller is checked with
  `Binder.getCallingUid()`:
  - **Trusted without asking**: Origami, package `dev.dawnofwar911.foldlauncher` (the package
    of the calling UID is checked), signed with its release certificate `origami-release`
    (alias `origami`, CN=Origami, O=dawnofwar911), SHA-256
    `71:16:A6:5A:30:DD:2C:CF:3C:D3:69:6C:65:73:F3:73:C7:A5:B5:FF:46:4D:81:6F:58:47:68:92:A6:DE:0F:FF`.
    Origami signs with it through APK Signature Scheme v3 key rotation (Origami PR #34,
    `fold/signing/README.md` there): v1/v2 stay on the retired `fold-ci` key, v3 is signed by
    `origami-release` with a lineage from `fold-ci`. The check is
    `PackageManager.hasSigningCertificate(package, sha256, CERT_INPUT_SHA256)`, which follows that
    lineage; raw signatures, `apkContentsSigners` and the v2 certificate are never compared.
    The list is `HostKeyPolicy.TRUSTED`.
  - **Temporarily also trusted**: the retired, public `fold-ci` certificate (`fold/signing/fold-ci.p12`,
    alias `fold`, CN=Fold Launcher CI), SHA-256
    `C7:77:03:D6:AC:E6:DE:1F:3A:4D:9F:18:7D:47:64:98:70:20:54:F7:AC:03:49:F4:EB:3D:E2:6B:D9:EA:DB:2E`,
    so Origami builds from before the rotation keep working. Its keystore and password are public,
    so this is accepted only behind `HostKeyPolicy.ACCEPT_LEGACY_ORIGAMI_CI_CERT` /
    `ORIGAMI_LEGACY_CI_SHA256`. **Removal plan**: Origami's rotation (PR #34) is on main since
    `4c6afaf` (2026-12-29); once at least one more Origami release after it has shipped, set the
    switch to `false`, delete the constant, and remove it from this section, `docs/PARITY.md` and
    `HostKeyPolicyTest`.
  - **Any other caller** (another launcher, an Origami build with a different key or package
    such as `.debug`): the key is held, the call returns `false`, and the next time Enhanced
    Glance's settings open they ask once: "*App* wants to share its Glance key. Allow?". Allow
    stores the key and remembers the app by package and signing certificate, so its later calls
    store straight away; Don't allow remembers the no, and its later calls return `false` without
    asking. A newer request from an unanswered app replaces the held one.
  - **Clearing** (`""`): a trusted or allowed caller, or the app whose key is stored now. Nobody
    else can clear another app's key.
- **Storage**: in Enhanced Glance's private app storage, kept the same way as its own key (which is
  stored unencrypted in private preferences); never logged.
- **Which keys work** (the open receiver, both action names, post and remove; `GlancePostPolicy`):
  - The **launcher's key** works while one is stored and the setting **"Use Origami's key"** is on
    (on by default), **even while "Allow apps to post to At a Glance" is off** (its default,
    2026-12-29). This is Origami's relay: Origami's own Cards API receiver (Tasker / Home
    Assistant broadcasts sent to `dev.dawnofwar911.foldlauncher`) forwards each allowed
    `GLANCE_POST` / `GLANCE_REMOVE` unchanged to Enhanced Glance (`setPackage`, same action, same
    extras) with its key in `key`. The key only gets here through `set_host_key` from a trusted
    or user-approved launcher, so holding it is the launcher's trust. Keys are compared in
    constant time. A card posted this way is marked with the source `launcher`.
  - Enhanced Glance's **own key** works while "Allow apps to post" is on (source `key`).
  - On Android 14+, a package on the trusted list that shared its identity works while "Allow
    apps to post" is on (source: that package). Per-package trust is unchanged for direct posts.
  - The permission receiver (`POST_GLANCE`) needs no key, as before (source `permission`).
  - Origami's relay adds no sender-package extra (checked against Origami PR #38,
    `fold/remove-builtins` at `df23c67`): the forwarded extras are exactly the original
    broadcast's plus `key`.
- **Settings** (Cards from other apps): with a launcher key stored, "Using Origami's key" shows the
  key (tap to copy, as in Origami), with a switch to use Enhanced Glance's own key instead; Enhanced
  Glance's own key stays listed below it ("This app's own key").
- The stored key stays after the launcher unbinds; the launcher clears it by sending `""`.

## 12. Settings import from Origami (import_settings)

Origami is removing its built-in At a Glance. So that the move needs no re-entering, Origami hands
its Glance settings and the credentials it kept to Enhanced Glance in one call over the native API.
No AIDL change: a `performActionWithOptions` call with the reserved target, like `set_host_key`.

```kotlin
val options = Bundle().apply {
    putInt("dev.dawnofwar911.glance.import.version", 1)
    putBundle("dev.dawnofwar911.glance.import.prefs", Bundle().apply {
        putBoolean("enable_smartspace_f1", true)                       // Origami's PM2 key names
        putString("smartspace_football_teams", teamsJson)
        putFloat("smartspace_octopus_cheap_pence", 12.5f)
        putStringArrayList("smartspace_house_ignored", arrayListOf("media_player.yoto"))
    })
    putString("dev.dawnofwar911.glance.import.octopus_api_key", apiKey)  // decrypted by Origami
    putString("dev.dawnofwar911.glance.import.octopus_account", account)
    putString("dev.dawnofwar911.glance.import.ha_url", haUrl)
    putString("dev.dawnofwar911.glance.import.ha_token", haToken)
    putString("dev.dawnofwar911.glance.import.google_home_master_token", masterToken)
    putString("dev.dawnofwar911.glance.import.google_home_android_id", androidId)
    putString("dev.dawnofwar911.glance.import.google_home_email", email)
    putBoolean("dev.dawnofwar911.glance.import.api_allow_open", allowOpen)
    putString("dev.dawnofwar911.glance.import.api_trusted_packages", trustedCsv)
    putParcelable("dev.dawnofwar911.glance.import.result", object : ResultReceiver(handler) {
        override fun onReceiveResult(code: Int, report: Bundle?) { /* code 1 = imported, 0 = refused */ }
    })
}
val ok = provider.performActionWithOptions("__host__", "import_settings", options)
```

### Options

Every key is optional. All start `dev.dawnofwar911.glance.import.`:

| Key (after the prefix) | Type | Meaning |
| --- | --- | --- |
| `version` | int | Schema version of the options, `1`. Informational |
| `prefs` | Bundle | Origami's Glance settings, by Origami's own key names (below). Values: `boolean`, `int`, `long`, `float` (or `double`), `String`, and `ArrayList<String>` / `String[]` for the string sets |
| `prefs_json` | String | The same as a JSON object (string sets as JSON arrays of strings), for an exporter that already has JSON. On a clash `prefs` wins |
| `overwrite` | boolean | Default `false`. `true` lets imported values replace values the user already changed in Enhanced Glance |
| `octopus_api_key`, `octopus_account` | String | Octopus Energy API key and account number (`A-…`; cleaned as the settings screen cleans it) |
| `ha_url`, `ha_token` | String | Home Assistant base URL (scheme, host and port kept, as the settings screen does) and long-lived access token |
| `google_home_master_token`, `google_home_android_id`, `google_home_email` | String | Google Home sign-in: master token and Android id are one credential (both or neither); email is optional |
| `api_allow_open` | boolean | GLANCE_POST "Allow apps to post to At a Glance" (Origami's `fold_glance_api` `allow_open`) |
| `api_trusted_packages` | String | GLANCE_POST trusted packages, comma- or space-separated (Origami's `trusted_packages`) |
| `result` | `android.os.ResultReceiver` | Receives the report (below). Without it the import still runs |

**Settings keys accepted in `prefs`** (each with Enhanced Glance's default, which is Origami's):
`enable_smartspace_battery_status`, `enable_smartspace_calendar_events`,
`enable_smartspace_next_alarm`, `smartspace_alarm_app`, `enable_smartspace_app_cards`,
`enable_smartspace_f1`, `enable_smartspace_football`, `smartspace_football_team_id`,
`smartspace_football_league`, `smartspace_football_teams`, `enable_smartspace_rain`,
`enable_smartspace_flights`, `smartspace_single_line`, `enable_smartspace_torch`,
`enable_smartspace_now_playing`, `enable_smartspace_house_now_playing`,
`smartspace_house_source_cast`, `smartspace_house_source_home_assistant`,
`smartspace_house_ignored` (set), `smartspace_house_allowed` (set), `enable_smartspace_phone_timers`,
`enable_smartspace_google_home_timers`, `enable_smartspace_wallet_passes`,
`enable_smartspace_parcels`, `enable_smartspace_headphone_battery`, `enable_smartspace_octopus`,
`smartspace_octopus_cheap_pence` (float), `smartspace_octopus_peak_pence` (float),
`enable_smartspace_birthdays`, `enable_smartspace_weather_warnings`,
`smartspace_weather_warning_region`, `enable_smartspace_leave_by`,
`smartspace_leave_by_buffer_minutes` (int), `smartspace_leave_by_mode`,
`enable_smartspace_onboarding`, `pref_hasOpenedSettings`, `smartspace_show_date`,
`smartspace_show_time`, `smartspace_time_format`, `smartspace_calendar`,
`pref_foldGlanceBoldPlate`. The list is `GlancePrefs.importable`. Enhanced Glance's own settings
(`glance_*`, `enable_smartspace_weather`) are never imported; launcher-only keys (`enable_smartspace`,
`smartspace_mode`, `glance_placement`, `glance_height_rows`, `smartspace_max_count`, glass) are
reported as `unknown` and ignored.

### What is written (idempotent, the user's own values win)

- A setting is written only when Enhanced Glance has it **unset or at its default**, or when
  `overwrite` is `true`. A value the user changed in Enhanced Glance is kept and reported as `kept`.
  A value equal to what Enhanced Glance already uses is not written (`unchanged`), so a default is
  never stored as if the user had chosen it.
- A credential part (Octopus key, Octopus account, Home Assistant URL, Home Assistant token) is
  filled only when Enhanced Glance's is **empty**, or with `overwrite`. The Google Home sign-in is
  written only when Enhanced Glance is signed out, or with `overwrite`. Credentials go into the same
  Android Keystore-encrypted no-backup files the settings screen writes; they are never logged.
- `api_allow_open` is written only when the setting was never set in Enhanced Glance;
  `api_trusted_packages` only when Enhanced Glance's list is empty (or with `overwrite`).
- Sending the same import again changes nothing (everything is `unchanged`), so Origami may simply
  send it after every bind until it has seen `code 1`, or offer it again from its switch-over flow.
- Not imported: Origami's own GLANCE_POST key (it keeps using `set_host_key`, section 11), posted
  cards (they expire), the card cache, previews.

### Returns and the report

`performActionWithOptions` returns `true` when the import ran, `false` when the caller is not
trusted, the options are missing, or a provider older than this change answers (`"__host__"` is no
card there). The `result` receiver then gets:

- code `1` (imported) with a Bundle: `version` (int, `1`) and `applied`, `unchanged`, `kept`,
  `unknown`, `invalid` (each `ArrayList<String>`): the settings keys and the credential names
  `octopus.api_key`, `octopus.account`, `home_assistant.url`, `home_assistant.token`,
  `google_home.account`, `glance_api.allow_open`, `glance_api.trusted_packages`. Names only, never
  values. A name appears only when it was sent.
- code `0` (refused) with a Bundle holding only `version`.

The last import (time, caller, `overwrite`, the names per outcome) is also in Enhanced Glance's
debug report.

### Who may call it

Only a **trusted launcher**: `READ_GLANCE`, plus the same certificate check as `set_host_key`
(section 11): the calling UID's package is in `HostKeyPolicy.TRUSTED` and
`PackageManager.hasSigningCertificate(package, sha256, CERT_INPUT_SHA256)` matches, i.e. Origami
signed with `origami-release` (v3 lineage), or the retired `fold-ci` certificate while
`ACCEPT_LEGACY_ORIGAMI_CI_CERT` is on (same removal plan). Unlike `set_host_key` there is **no
"ask the user" path**: the call carries credentials, so any other caller is refused (`false`,
code `0`).

## Changelog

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
  certificate) only. Section 12.

### set_host_key trusts Origami's rotated key (2026-12-29)

No API change. `set_host_key` now trusts Origami's new release certificate
(`71:16:A6:5A:…:0F:FF`, APK Signature Scheme v3 rotation, Origami PR #34) via
`hasSigningCertificate`, and accepts the retired `fold-ci` certificate only temporarily
(`HostKeyPolicy.ACCEPT_LEGACY_ORIGAMI_CI_CERT`, removal plan in section 11).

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
