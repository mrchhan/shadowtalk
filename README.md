# Shadow Talk

A walkie-talkie for your phone that works with **mobile data and internet switched off**. Hold the big button, speak, let go, and everyone on your channel nearby hears you live.

By Shadow Creative Studio · hello@thecreativeshadow.com

This is **phase 1**: an Android test app for use inside one home. It will later become a Talk tab inside ShadowFit (see [Moving into ShadowFit](#moving-into-shadowfit)).

## What it does

- **Push to talk:** hold to speak, let go to listen. One person talks at a time, like a real radio. A short beep plays when someone finishes.
- **Channels by code:** everyone types the same code (for example `HOME42`) and hears each other. No phone numbers, no accounts.
- **No data, no internet:** phones talk directly over Bluetooth and Wi-Fi Direct (Google Nearby Connections), and also over a home Wi-Fi router with the internet unplugged. Both run at once, so whichever reaches is used.
- **Mesh relay:** every phone passes voice on to the next, so range grows with every phone in the group. If the kitchen phone can't reach the roof, the hall and stairs phones carry it there, up to 4 phones in a chain. There is no fixed route: if a phone in the middle leaves, the others still pass it on if they can reach. See [Mesh relay](#mesh-relay).
- **Recent messages:** the last 10 messages are kept on the phone (only on the phone) to play again.
- **Keeps listening with the screen off:** a notification shows while you're on a channel, with a Leave button.

## Try it on two Android phones

1. **Get the test app.** Open the latest run under the repo's **Actions** tab, download **ShadowTalk-test-apk** at the bottom, and unzip it to get `app-debug.apk`. Copy it to each phone (WhatsApp to yourself, a USB cable, or Google Drive).
2. **Install it.** Tap the APK on the phone. Android asks to allow installs from that app (Files, Chrome or WhatsApp): allow it. Play Protect may warn that the app is unknown; choose to install anyway. If an older test build is on the phone, uninstall it first.
3. **Open Shadow Talk on both phones,** type a name, and type the **same channel code** on both (or tap **New code** on one and type that code on the other). Tap **Join channel** and allow the microphone, Nearby devices and notifications.
4. **Turn mobile data off** on both phones. Keep **Bluetooth on**.
5. Wait a few seconds until each phone lists the other under *On this channel*. Then hold the orange button on one phone and speak.

### Things to test

| Test | How |
| --- | --- |
| Bluetooth only | Wi-Fi off, mobile data off, Bluetooth on, phones a room apart |
| Home Wi-Fi with no internet | Both phones on the home Wi-Fi, unplug the router's internet cable (or switch off its internet), Bluetooth off |
| Phone hotspot | Mobile data off, one phone turns on its hotspot, the other joins it |
| Across floors (relay) | Three phones in a line, see [Test the relay with three phones](#test-the-relay-with-three-phones) |
| Screen off | Lock one phone and talk from the other |
| Same moment | Both press at once: only one keeps talking |

Android 11 and older phones also need **Location** turned on in quick settings for Bluetooth discovery (Android's rule, not ours).

### Test the relay with three phones

Put the same test build on all three phones (older builds can't hear this one). Wi-Fi off, mobile data off, Bluetooth on, same channel code.

1. **Phone A** in one room, **phone B** in the middle (hallway or stairs), **phone C** as far from A as you can, ideally another floor or outside the front door.
2. Join on all three. Check on A that C shows as *via another phone* (and on C that A does). If C shows *Bluetooth*, A and C still reach each other directly: move C further away until it changes.
3. Hold the button on A and speak. C should hear you through B. Then talk from C to A.
4. **Relay leaves:** while A talks, have B tap **Leave**. C should go quiet and drop A from its list within about 7 seconds. Tap **Join** on B again and it should come back.
5. **Two routes:** with a fourth phone, put B and D both in the middle. Make B leave while A talks: C should keep hearing A through D, with at most a short gap.
6. **No echo:** the person talking should never hear themselves come back, and C should never hear the same words twice.

## How it works

```
src/talk/                         talk screens (React), self-contained
  TalkApp.jsx, SetupScreen.jsx, TalkScreen.jsx, Wordmark.jsx, talk.css
  plugin.js                       bridge to the native engine
  web.js                          browser preview (no audio) for `npm run dev`
  state.js (+ state.test.js)      pure helpers, tested with `npm test`

android/app/src/main/java/com/thecreativeshadow/talk/   native engine, self-contained
  ShadowTalkPlugin.java           Capacitor plugin: join, leave, talk, recent messages
  TalkService.java                foreground service: keeps listening with the screen off
  TalkEngine.java                 one channel: who's there, who's talking, sending and playing
  NearbyTransport.java            phone to phone: Google Nearby Connections, P2P_CLUSTER mesh
  WifiTransport.java              local Wi-Fi: UDP broadcast on port 47123
  AudioIO.java                    microphone and loudspeaker
  ClipStore.java                  last 10 messages as WAV files in app storage
  core/                           plain Java, tested with JUnit (app/src/test)
    Packet, MuLaw, Channel, EndpointName, Floor, Mesh, Relay, Dedupe, Audio
```

- **Voice:** 8 kHz mono, G.711 mu-law (64 kbit/s), 40 ms per packet. Telephone quality, light enough for Bluetooth.
- **One talker at a time:** the button is refused while someone else talks. If two people press together, the phone with the lower random id keeps the channel.
- **Mesh relay:** see below.
- **Channel code:** the code picks who you hear. It is not a password: anyone nearby who types the same code can listen, like a real radio. Encryption can come in a later phase.
- **Costs:** none. Nearby Connections is free and needs Google Play services on the phone. No servers are used.

## Mesh relay

Every phone on a channel helps carry everyone else's voice, so the group reaches further than any two phones can.

- **How it travels:** when a phone hears a message for the first time, it plays it and passes it on to the phones it can reach that couldn't have it yet. Each message counts its hops and stops after **4 relays**, so a line of 6 phones works end to end.
- **No loops or double playback:** every message has an id; a phone plays and passes on each id once, however many routes bring it.
- **No echo:** a message never goes back to the person talking or to the phone it just came from, and a phone drops copies of its own voice.
- **No wasted sends:** every phone says every 2 seconds which phones it hears directly (and right away when a link opens or drops). Phones skip anyone who already heard the speaker or the last relay. When everyone hears everyone, nothing is relayed at all.
- **When a relay leaves:** there is no fixed route, so any other phone in reach keeps passing it on. If no other phone can reach, the far phones lose the speaker until someone is back in range.
- **Delay:** each relay adds about 50 to 150 ms over Bluetooth, and the far phone waits an extra 40 ms per hop (up to 120 ms) before playing to keep the sound smooth. These are estimates until tested on real phones: two hops should feel like a normal radio, and at 4 hops expect up to about half a second.
- **Bluetooth load:** voice is 64 kbit/s. A phone relaying for others sends that again on each link, which Bluetooth should handle for a few links at once (not yet measured on real phones).

This is protocol version 2: phones with the phase 1 build can't hear it, so update every phone.

## Build it yourself

You need Node 24, JDK 21 and Android Studio (or the Android SDK).

```
npm ci
npm test              # screen logic tests
npm run android:open  # builds the screens, copies them into android/, opens Android Studio
```

In Android Studio, press Run with a phone plugged in (USB debugging on). Engine tests: `cd android && ./gradlew testDebugUnitTest`.

`npm run dev` opens a browser preview of the screens. It shows a pretend "Test phone" and sends no audio.

## Moving into ShadowFit

The plan is to test this app on its own, then make it part of ShadowFit:

1. Copy `src/talk/` into ShadowFit's `src/talk/` and show `<TalkApp />` behind a Talk tab.
2. Copy `android/app/src/main/java/com/thecreativeshadow/talk/` into ShadowFit's Android project, register `ShadowTalkPlugin` in its `MainActivity`, and copy the permissions and the `TalkService` entry from `AndroidManifest.xml`, the `ic_stat_talk` notification icon, and the `play-services-nearby` line from `app/build.gradle`.
3. Phase 2 (internet mode with ShadowFit sign-in) adds a second transport next to Nearby and Wi-Fi; the screens and engine stay the same.

## Not in phase 1

- iPhone (phase 4).
- Talking to people far away over the internet, accounts and team channels (phase 2).
- Joining by QR code (typing the code works for now).
- Encryption of the voice on the air.
- It is not an emergency radio: a phone app can fail where a licensed radio won't.

© Shadow Creative Studio. All rights reserved.
