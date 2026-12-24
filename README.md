# Shadow Talk

A walkie-talkie for your phone that works with **mobile data and internet switched off**. Hold the big button, speak, let go, and everyone on your channel nearby hears you live.

By Shadow Creative Studio · hello@thecreativeshadow.com

This is **phase 1**: an Android test app for use inside one home. It will later become a Talk tab inside ShadowFit (see [Moving into ShadowFit](#moving-into-shadowfit)).

## What it does

- **Push to talk:** hold to speak, let go to listen. One person talks at a time, like a real radio. A short beep plays when someone finishes.
- **Channels by code:** everyone types the same code (for example `HOME42`) and hears each other. No phone numbers, no accounts.
- **No data, no internet:** phones talk directly over Bluetooth and Wi-Fi Direct (Google Nearby Connections), and also over a home Wi-Fi router with the internet unplugged. Both run at once, so whichever reaches is used.
- **Passes messages on:** if the kitchen phone can't reach the roof but the hall phone can reach both, the hall phone relays it (one hop).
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
| Across floors | Three phones: two far apart, one in between |
| Screen off | Lock one phone and talk from the other |
| Same moment | Both press at once: only one keeps talking |

Android 11 and older phones also need **Location** turned on in quick settings for Bluetooth discovery (Android's rule, not ours).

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
    Packet, MuLaw, Channel, EndpointName, Floor, Mesh, Dedupe, Audio
```

- **Voice:** 8 kHz mono, G.711 mu-law (64 kbit/s), 40 ms per packet. Telephone quality, light enough for Bluetooth.
- **One talker at a time:** the button is refused while someone else talks. If two people press together, the phone with the lower random id keeps the channel.
- **Channel code:** the code picks who you hear. It is not a password: anyone nearby who types the same code can listen, like a real radio. Encryption can come in a later phase.
- **Costs:** none. Nearby Connections is free and needs Google Play services on the phone. No servers are used.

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
