import { registerPlugin } from '@capacitor/core';

/**
 * Bridge to the native Shadow Talk engine (android/app/src/main/java/com/thecreativeshadow/talk).
 * In a normal web browser a preview stand-in is used instead (web.js): it shows the screens but sends no audio.
 *
 * Methods: checkPermissions, requestPermissions, join({channel, name, cloud?}), leave(), talkStart(), talkStop(),
 *          getState(), listClips(), playClip({id}), stopClip(), setToken({token})
 * `cloud` (team channels only) turns on internet talk; see cloud/index.js liveSettings.
 * Events:  'state' (the whole state, on every change), 'talkError' ({message})
 */
export const ShadowTalk = registerPlugin('ShadowTalk', {
  web: () => import('./web.js').then((m) => new m.ShadowTalkWeb()),
});
