# Enhanced Glance cards API

Enhanced Glance lets other apps put their own cards on At a Glance: "Bins out tonight",
"Washing machine done", "Front door unlocked". A card is added or replaced with one broadcast
and removed with another. Cards are kept across restarts until they expire or are removed. They
show on Enhanced Glance's widget and on any launcher that uses Enhanced Glance (Origami, or
Smartspacer).

Enhanced Glance is the single source of truth for this API and for Glance behaviour. It began as a
port of Origami's cards API; Origami's built-in At a Glance has since been removed (Origami #38,
#39), so this app is where the cards live and this document is the spec. What Enhanced Glance shares
with launchers is listed in [CONTRACT.md](CONTRACT.md).

Turn **Enhanced Glance → What to show → Cards from other apps** on (it is on by default) to show them.

## Moving from Origami

Automations written for Origami's built-in Glance send to `dev.dawnofwar911.foldlauncher`. Change
them to this app:

- **Package**: `dev.dawnofwar911.foldlauncher` → `dev.dawnofwar911.enhancedglance` (Tasker's
  Package field, `am broadcast -p …`, Home Assistant's `intent_package_name`).
- **Action**: Origami's action names (`dev.dawnofwar911.foldlauncher.action.GLANCE_POST` /
  `GLANCE_REMOVE`) are still accepted when sent to this app; the examples below use this app's own
  names (`dev.dawnofwar911.enhancedglance.action.GLANCE_POST` / `GLANCE_REMOVE`).
- **Key**: use Enhanced Glance's **own** key (copy it from Cards from other apps) and turn on
  **Allow apps to post** there. Your Origami key does **not** work here: Origami no longer has a
  Cards API, relays nothing and hands no key over (`set_host_key` was removed on both sides, Origami
  #40), and Enhanced Glance clears any Origami key it stored before.
- **Permission**: an app that held `dev.dawnofwar911.foldlauncher.permission.POST_GLANCE` needs
  `dev.dawnofwar911.enhancedglance.permission.POST_GLANCE` instead (or the key).

The copy-example rows in Cards from other apps fill in this app's package, action and your key.

## Broadcasts

Send them to the package `dev.dawnofwar911.enhancedglance`.

### Post (add or replace) a card

Action: `dev.dawnofwar911.enhancedglance.action.GLANCE_POST`

| Extra | Type | Needed | Meaning |
|---|---|---|---|
| `id` | string | yes | Your name for the card. Posting the same `id` again replaces it. Up to 64 characters. |
| `title` | string | yes | The card's main line. Up to 60 characters. |
| `subtitle` | string | no | A second line. Up to 80 characters. |
| `icon` | string | no | One of `info` (default), `event`, `timer`, `flight`, `parcel`, `alarm`, `headphones`, `ticket`, `home`, `bell`. |
| `priority` | string | no | `low`, `normal` (default) or `high`. See below. |
| `expires_in_s` | number or string | no | Seconds until the card goes by itself (1 s to 7 days). Without it the card stays until removed. |
| `tap_uri` | string | no | A link opened on tap (`https://…`, `geo:…`, `homeassistant://navigate/…`). `intent:`, `content:`, `file:` links, and links into Enhanced Glance itself, are ignored. |
| `key` | string | see below | Your key from Settings → Cards API, for apps without the permission. |
| `action1_label` | string | no | Text of a small button on the card ("Arm"). Up to 20 characters. See [Buttons](#buttons). |
| `action1_url` | string | with a label | `https://` url Enhanced Glance POSTs to when the button is pressed. Other schemes are ignored. |
| `action1_confirm` | boolean or string | no | `true` (or `"true"`, `"1"`) asks "Arm?" before sending. Default false. |
| `action2_label`, `action2_url`, `action2_confirm` | | no | A second button, the same way. |

Priority decides where the card sits among the built-in cards:

| Priority | Score | Sits |
|---|---|---|
| `low` | 2 | With now playing; in front only when nothing else is on. |
| `normal` | 6 | Above parcels and upcoming events, below an event starting soon. |
| `high` | 10.3 | In front of almost everything, boarding passes (10.2) included; only running timers (10.5) and the torch (11) beat it. |

At most 10 posted cards are kept; posting an 11th drops the oldest.

### Buttons

A card can carry up to two small buttons, shown after the subtitle (or in a row under it when
they don't fit). Pressing one makes Enhanced Glance send, in the background with no browser:

```
POST <actionN_url>
Content-Type: application/json

{}
```

with a 10 second timeout. A 2xx answer shows a brief "Done" toast; anything else (or no answer)
shows "Couldn't reach Home Assistant" for a Home Assistant url (`…nabu.casa` or `/api/webhook/…`)
and "Couldn't send" otherwise. The card stays as it is: remove or replace it from your side once
the action has happened (Home Assistant usually does this from the same automation).

- The url must be `https://`; a button with any other url (or no label) is dropped, and the
  app logs why (`adb logcat -s GlanceApi`).
- With `actionN_confirm` true, a small dialog asks first: title is the label plus "?", with the
  label as the confirm button and Cancel. Use it for anything you wouldn't want a pocket tap to do.
- A second tap while a request is in flight, or within a second, is ignored.
- Buttons don't open the card's `tap_uri`; tapping the rest of the card still does.
- Anyone who can see the card can press its buttons, and the url (with any secret in it, such as a
  webhook id) is stored on the phone. Use a webhook that does one specific thing.

### Remove a card

Action: `dev.dawnofwar911.enhancedglance.action.GLANCE_REMOVE`, extra `id` (and `key`, as for posting).

## Who may post

Two receivers take these broadcasts; a broadcast is accepted when either lets it in.

1. **Apps holding the permission** `dev.dawnofwar911.enhancedglance.permission.POST_GLANCE`.
   It is a *dangerous* permission: an app has to list it in its own manifest
   (`<uses-permission android:name="dev.dawnofwar911.enhancedglance.permission.POST_GLANCE" />`),
   ask for it at runtime, and the user has to say yes. Apps that don't hold it are refused by
   Android before Enhanced Glance sees the broadcast. If the app was installed before Enhanced
   Glance, reinstall it so Android knows the permission exists.

2. **Apps sending your key**, once **Allow apps to post to At a Glance** is on
   (Enhanced Glance → Settings → Cards API). Copy the key from the same screen and add it
   as the `key` extra. Make a new key there at any time; the old one stops working at once.
   On Android 14+ you can also list trusted apps (Settings → Cards API → **Trusted apps**, where
   each can be revoked); a broadcast from one of them is
   accepted without the key, but only if that app shares its identity with the broadcast
   (`BroadcastOptions.setShareIdentityEnabled(true)`), which most apps, including Tasker and
   Home Assistant, don't do.

**Why the key exists.** Tasker and the Home Assistant companion app send broadcasts as
themselves, and an app can only hold a permission it declared in its own manifest when it was
built. Neither declares Enhanced Glance's permission, so neither can ever be granted it, and
Android doesn't tell the receiver who sent a broadcast unless the sender opts in (Home Assistant
calls a plain `context.sendBroadcast(intent)`). The key is what actually works for them: it is
off by default, only you can turn it on, and only someone with the key can post.

**No launcher key.** The cards API lives only in Enhanced Glance, and these three are the only
ways to post: this app's own key (with **Allow apps to post** on), a trusted package (Android 14+,
identity shared, also with **Allow apps to post** on), or the `POST_GLANCE` permission. Enhanced
Glance used to accept a key handed over by Origami (`set_host_key`) and Origami relayed its own
Cards API broadcasts with it; both are gone, and the stored launcher key, its switch and the
launcher trust answers are cleared once on upgrade. Both action names (`dev.dawnofwar911.enhancedglance.action.GLANCE_POST`
/ `GLANCE_REMOVE` and Origami's legacy `dev.dawnofwar911.foldlauncher.action.GLANCE_POST` /
`GLANCE_REMOVE`) still work, sent to this app's package.

## Tasker

Task → **Action → System → Send Intent**:

- Action: `dev.dawnofwar911.enhancedglance.action.GLANCE_POST`
- Extra: `id:bins`
- Extra: `title:Bins out tonight`
- Extra: `key:<your key>`
- Package: `dev.dawnofwar911.enhancedglance`
- Target: **Broadcast Receiver**

Send Intent has three Extra fields. For more extras (`subtitle`, `priority`, `expires_in_s`)
use a **Code → Run Shell** action instead (no root needed; it should run as Tasker, which is
what the key is for):

```
am broadcast -p dev.dawnofwar911.enhancedglance \
  -a dev.dawnofwar911.enhancedglance.action.GLANCE_POST \
  --es id bins --es title "Bins out tonight" --es subtitle "Green bin" \
  --es priority high --es expires_in_s 43200 --es key <your key>
```

To remove it: Send Intent with action `dev.dawnofwar911.enhancedglance.action.GLANCE_REMOVE`,
extras `id:bins` and `key:<your key>`.

### A button that runs a Tasker task

Enhanced Glance POSTs to an https url, so the button needs something listening there. Tasker's
**HTTP Request** event (Tasker 6.2+) listens on the phone over plain http, which buttons don't
accept, so point the button at an https endpoint that reaches Tasker or does the work itself, for
example a Home Assistant webhook (below), or an https tunnel/reverse proxy in front of Tasker's
HTTP Request server (path `/arm`, method POST). Then post the card from Tasker:

```
am broadcast -p dev.dawnofwar911.enhancedglance \
  -a dev.dawnofwar911.enhancedglance.action.GLANCE_POST \
  --es id alarm --es title "Alarm is off" --es icon home \
  --es action1_label Arm --es action1_url "https://<your-https-endpoint>/arm" \
  --ez action1_confirm true --es key <your key>
```

In the HTTP Request profile's task, finish with **Net → HTTP Response** (status 200) so the
app shows "Done", then remove the card (or post the new state under the same `id`).

## Home Assistant

The Android companion app's `command_broadcast_intent` notification command sends a broadcast to
any app ([docs](https://companion.home-assistant.io/docs/notifications/notification-commands/#broadcast-intent)).
Extras go in `intent_extras` as `name:value` pairs split by commas. Text with commas, colons or
semicolons must be URL-encoded with the `:urlencoded` type (Jinja's `urlencode` filter does it).

```yaml
automation:
  - alias: Bins card on Enhanced Glance
    triggers:
      - trigger: time
        at: "19:00:00"
    conditions:
      - condition: time
        weekday: [tue]
    actions:
      - action: notify.mobile_app_<your_device_id>
        data:
          message: command_broadcast_intent
          data:
            intent_package_name: dev.dawnofwar911.enhancedglance
            intent_action: dev.dawnofwar911.enhancedglance.action.GLANCE_POST
            intent_extras: >-
              id:bins,title:Bins out tonight,subtitle:Green bin,icon:home,priority:high,expires_in_s:43200,key:<your key>
```

A title from a template, with any punctuation in it:

```yaml
            intent_extras: >-
              id:washer,title:{{ ("Washer done: " ~ states('sensor.washer_program')) | urlencode }}:urlencoded,key:<your key>
```

Opening a dashboard on tap (`tap_uri` has a colon, so it is URL-encoded too):

```yaml
            intent_extras: >-
              id:door,title:Front door unlocked,icon:home,tap_uri:{{ 'homeassistant://navigate/lovelace/doors' | urlencode }}:urlencoded,key:<your key>
```

Removing it:

```yaml
      - action: notify.mobile_app_<your_device_id>
        data:
          message: command_broadcast_intent
          data:
            intent_package_name: dev.dawnofwar911.enhancedglance
            intent_action: dev.dawnofwar911.enhancedglance.action.GLANCE_REMOVE
            intent_extras: "id:bins,key:<your key>"
```

Home Assistant turns `43200` into a number; Enhanced Glance accepts numbers and text for
`expires_in_s` alike.

### A button that runs an automation (webhook)

1. An automation with a **webhook trigger**. `local_only: false` lets the phone reach it from
   anywhere through your Nabu Casa url; `allowed_methods: [POST]` is what Enhanced Glance sends.

```yaml
automation:
  - alias: Arm alarm from Enhanced Glance
    triggers:
      - trigger: webhook
        webhook_id: <a-long-random-id>
        allowed_methods: [POST]
        local_only: false
    actions:
      - action: alarm_control_panel.alarm_arm_away
        target:
          entity_id: alarm_control_panel.home
      # Take the card down once it has done its job.
      - action: notify.mobile_app_<your_device_id>
        data:
          message: command_broadcast_intent
          data:
            intent_package_name: dev.dawnofwar911.enhancedglance
            intent_action: dev.dawnofwar911.enhancedglance.action.GLANCE_REMOVE
            intent_extras: "id:alarm,key:<your key>"
```

2. Post the card with the button pointing at the webhook. The url has colons, so it is
   URL-encoded like `tap_uri`:

```yaml
automation:
  - alias: Alarm-off card on Enhanced Glance
    triggers:
      - trigger: state
        entity_id: alarm_control_panel.home
        to: disarmed
    actions:
      - action: notify.mobile_app_<your_device_id>
        data:
          message: command_broadcast_intent
          data:
            intent_package_name: dev.dawnofwar911.enhancedglance
            intent_action: dev.dawnofwar911.enhancedglance.action.GLANCE_POST
            intent_extras: >-
              id:alarm,title:Alarm is off,icon:home,action1_label:Arm,action1_url:{{ 'https://<your-nabu-casa>.ui.nabu.casa/api/webhook/<a-long-random-id>' | urlencode }}:urlencoded,action1_confirm:true,key:<your key>
```

Keep `intent_extras` on one line: a folded line break becomes a space, and an extra's name must
not start with one. Two buttons, such as Arm and Arm home, use `action2_label`,
`action2_url` and `action2_confirm` alongside.

## adb (testing)

```
adb shell am broadcast -p dev.dawnofwar911.enhancedglance \
  -a dev.dawnofwar911.enhancedglance.action.GLANCE_POST \
  --es id test --es title "Hello from adb" --es key <your key>
```

With a button:

```
adb shell am broadcast -p dev.dawnofwar911.enhancedglance \
  -a dev.dawnofwar911.enhancedglance.action.GLANCE_POST \
  --es id test --es title "Hello from adb" \
  --es action1_label Ping --es action1_url https://example.com/ --ez action1_confirm true \
  --es key <your key>
```
