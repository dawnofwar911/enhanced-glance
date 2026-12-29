# Enhanced Glance launcher API (version 1)

Enhanced Glance publishes its ranked At a Glance cards to launchers, so a launcher can draw them in
its own At a Glance (a sideways pager, live countdowns) instead of hosting the widget. There are
two ways in:

| | Smartspacer | Native API (this document) |
| --- | --- | --- |
| Needs | the Smartspacer app + its client SDK in the launcher | nothing but this app |
| Launcher draws with | Smartspacer's `BcSmartspaceView` | its own view (Origami: `BcSmartspaceView` + `GlanceBoldView`) |
| Card data | Smartspacer templates (title, subtitle, icon, head-to-head) | the full card: bold 2-row info, crests, progress, countdowns, buttons |

This document is the contract for the native API. Origami implements against it.

## 1. Discovery

Enhanced Glance exports a bound service with this intent action:

```
dev.dawnofwar911.enhancedglance.action.GLANCE_PROVIDER
```

The service also carries meta-data `dev.dawnofwar911.enhancedglance.API_VERSION` (integer, `1`),
so a launcher can read the version without binding.

A launcher finds providers with `PackageManager.queryIntentServices(Intent(ACTION), GET_META_DATA)`.
On Android 11+ it must declare the query in its manifest:

```xml
<queries>
    <intent>
        <action android:name="dev.dawnofwar911.enhancedglance.action.GLANCE_PROVIDER" />
    </intent>
</queries>
```

The same `<queries>` entry also makes Enhanced Glance's package visible, which the launcher needs
to load the cards' resource icons (`Icon.createWithResource(dev.dawnofwar911.enhancedglance, …)`).

Package: `dev.dawnofwar911.enhancedglance`. Service class (for reference; bind by action + package):
`dev.dawnofwar911.enhancedglance.launcher.GlanceProviderService`.

## 2. Permission

```
dev.dawnofwar911.enhancedglance.permission.READ_GLANCE   (protectionLevel dangerous)
```

The cards hold personal data (event titles, alarm times), so binding is guarded by a runtime
permission the user grants the launcher once, labelled "Read your Enhanced Glance cards". The
service enforces it at bind time (`android:permission`) and again on every call
(`enforceCallingOrSelfPermission`), so a binder passed on to another app is useless to it.

Launcher side:

```xml
<uses-permission android:name="dev.dawnofwar911.enhancedglance.permission.READ_GLANCE" />
```

then `requestPermissions(arrayOf(PERMISSION), …)` when the user picks Enhanced Glance as the At a
Glance provider. The permission only exists while Enhanced Glance is installed, so request it after
discovery finds the service (if Enhanced Glance is installed after the launcher, the request still
works at runtime). Without it, `bindService` throws `SecurityException`; treat that as "ask for the
permission".

## 3. AIDL

Copy both files **unchanged, same package** into the launcher (`src/main/aidl/dev/dawnofwar911/enhancedglance/api/`)
and enable `buildFeatures { aidl = true }`. The interface descriptor and the explicit transaction
codes are the contract.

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
| `getTargets()` | The ranked cards as a Bundle (schema below). Front card first. If Enhanced Glance's process was just started it renders from its caches first (at most ~4 s), so call it off the main thread. |
| `registerListener(l)` | `l.onTargetsChanged(generation)` is called whenever the cards change (anything a launcher would draw). The listener carries no cards: call `getTargets()` then. Listeners die with the binding (RemoteCallbackList). |
| `unregisterListener(l)` | Stop notifications. |
| `performAction(targetId, actionId)` | Runs a card's action inside Enhanced Glance. `actionId` is `"header"`, `"base"`, the action's own `id`, or `"button:<n>"` for a card's button (see the Button Bundle in section 4). Returns `false` if the card or action is gone. Fallback only: prefer sending the action's `pendingIntent` yourself (you are in front; Android may block a launch from a bound app). |
| `requestUpdate()` | Asks for a fresh render from caches now (the launcher came into view, the screen turned on). Replaces Origami's `LauncherVisibility` hook. Changes arrive through the listener. |

All calls are synchronous binder calls except `onTargetsChanged` (oneway). Call them off the main
thread.

## 4. Schema

`getTargets()` returns:

| Key | Type | |
| --- | --- | --- |
| `version` | int | API version of this Bundle (`1`) |
| `generation` | long | Bumped on every change; matches `onTargetsChanged` |
| `targets` | `ArrayList<Bundle>` | The cards, **front card first, then by score**, exactly as the widget pages them |

Each target Bundle mirrors Origami's `SmartspaceTarget` (`app.lawnchair.smartspace.model`):

| Key | Type | Origami field |
| --- | --- | --- |
| `id` | String | `id` |
| `score` | float | `score` (the front card is already lifted above the rest, as `GlanceRanker` does) |
| `featureType` | String | `featureType.name`, e.g. `FEATURE_CALENDAR`; `FeatureType.valueOf()`, fall back to `FEATURE_UNDEFINED` for names you don't know |
| `headerAction` | Bundle? | `headerAction` (action, below) |
| `baseAction` | Bundle? | `baseAction` |
| `bold` | Bundle? | `bold: GlanceBold.Info` (below) |
| `glanceButtons` | `ArrayList<Bundle>`? | `glanceButtons: List<GlanceButton>` |

Action Bundle (`SmartspaceAction`):

| Key | Type | |
| --- | --- | --- |
| `id` | String | |
| `title` | CharSequence | may be empty (the date card) |
| `subtitle` | CharSequence? | e.g. the temperature on the date card |
| `contentDescription` | CharSequence? | |
| `icon` | `android.graphics.drawable.Icon`? | resource icons (in Enhanced Glance's package, single-colour glyphs: tint them; the weather icons are in colour) or bitmaps |
| `pendingIntent` | PendingIntent? | immutable, owned by Enhanced Glance; send it on tap. Absent when the card has no tap |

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
| `label` | String | the button's text |
| `url` | String? | https url a posted card's button POSTs to; null on a house player's button |
| `confirm` | boolean | the sender asked for "Are you sure?" before pressing |
| `house` | boolean | a house Now Playing button (Cast / Home Assistant play, pause, next): no url, Enhanced Glance sends it |
| `pendingIntent` | PendingIntent | opens Enhanced Glance's own confirm dialog when `confirm` is set, then presses; send it while you are in front |

Pressing a button, either way:

- **Send its `pendingIntent`** (simplest): Enhanced Glance asks first when `confirm` is set
  (`"<label>?"` with the label and Cancel) and presses it.
- **Draw your own confirm** (Origami's dialog) when `confirm` is set, then call
  `performAction(targetId, "button:<n>")` with the button's index (`"button:0"`, `"button:1"`).
  This presses without asking, so never call it for a `confirm` button the user hasn't confirmed.
  Returns `false` if the card or button is gone. The result shows as a toast from Enhanced Glance
  ("Done" / "Couldn't reach …").

The date card is a normal target with `featureType = FEATURE_WEATHER`, an empty title and the
temperature as subtitle; draw it as Origami draws its date card.

## 5. Versioning

- `getVersion()` and the `version` key say what the app speaks. This document is version 1.
- New methods are only added at the end of the AIDL with new transaction codes; existing codes
  never change meaning. A launcher built against v1 keeps working with later versions.
- New Bundle keys may appear at any time; ignore keys you don't know. Keys are never repurposed.
  A breaking change would get a new action name (`…GLANCE_PROVIDER_V2`), not a silent change.
- Don't call a method newer than the provider's `getVersion()`: an older binder doesn't know its
  transaction code and the result is undefined.

## 6. Lifecycle and battery

- Bind while the At a Glance is in view (`onStart`/`onResume`), unbind in `onStop`. The service is
  a plain bound service, no foreground service: Enhanced Glance's process lives while you're bound
  and its normal alarms and jobs keep the cards fresh. Binding with `BIND_AUTO_CREATE or
  BIND_NOT_FOREGROUND` is enough.
- On connect: `registerListener`, then `getTargets()` once, then `requestUpdate()`.
- While at least one launcher is bound, Enhanced Glance treats the At a Glance as on screen (its
  "poll window", Origami's `LauncherVisibility`): Google Home speaker timers and the house Now
  Playing cards (Cast, Home Assistant) poll live, as they do on Origami's home screen. Unbinding
  when the At a Glance leaves the screen is what stops that polling.
- After any launcher asks for cards, Enhanced Glance keeps rendering for about two days even with no
  widget placed; then it goes quiet until a launcher asks again.

## 7. Kotlin client snippet

```kotlin
class GlanceClient(private val context: Context, private val onCards: (List<Bundle>) -> Unit) {
    companion object {
        const val ACTION = "dev.dawnofwar911.enhancedglance.action.GLANCE_PROVIDER"
        const val PACKAGE = "dev.dawnofwar911.enhancedglance"
        const val PERMISSION = "dev.dawnofwar911.enhancedglance.permission.READ_GLANCE"
    }

    private var provider: IGlanceProvider? = null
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

    fun isAvailable() = context.packageManager
        .queryIntentServices(Intent(ACTION).setPackage(PACKAGE), 0).isNotEmpty()

    fun start(): Boolean {
        if (context.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) return false
        return context.bindService(
            Intent(ACTION).setPackage(PACKAGE),
            connection,
            Context.BIND_AUTO_CREATE or Context.BIND_NOT_FOREGROUND,
        )
    }

    fun stop() {
        runCatching { provider?.unregisterListener(listener) }
        runCatching { context.unbindService(connection) }
        provider = null
    }

    private fun load() {
        val feed = runCatching { provider?.getTargets() }.getOrNull() ?: return
        feed.classLoader = context.classLoader
        val targets = BundleCompat.getParcelableArrayList(feed, "targets", Bundle::class.java).orEmpty()
        main.post { onCards(targets) }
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

Origami then feeds the list to its existing `BcSmartspaceView` pager (it sorts by `score`; the
front card already has the highest), as it does with its own `SmartspaceProvider.targets`.

## 8. Smartspacer path (for reference)

Enhanced Glance is also a Smartspacer plugin (`com.kieronquinn.smartspacer:sdk-plugin:1.1.2`, the
same `sdk-core` 1.1.2 as `sdk-client` 1.3):

- Target provider `dev.dawnofwar911.enhancedglance.smartspacer.target`: the same ranked cards, front
  card first, minus the date card. Basic template; a live or finished football match with both
  crests becomes the Head-to-Head template. Taps are Enhanced Glance's PendingIntents.
- Complication `dev.dawnofwar911.enhancedglance.smartspacer.weather`: the weather icon and
  temperature beside Smartspacer's own date.
- Smartspacer is told (`notifyChange`) whenever a render changes the cards.

That path shows title, subtitle and icon only: no bold 2-row layout, progress or live countdowns.
