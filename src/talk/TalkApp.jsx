import React, { useCallback, useEffect, useRef, useState } from 'react';
import { ShadowTalk } from './plugin.js';
import { SetupScreen } from './SetupScreen.jsx';
import { TalkScreen } from './TalkScreen.jsx';
import './talk.css';

const SAVED = 'shadowtalk.settings';

function loadSaved() {
  try { return JSON.parse(localStorage.getItem(SAVED)) || {}; } catch { return {}; }
}

/** The whole Shadow Talk feature. Self-contained so it can move into ShadowFit behind a Talk tab. */
export function TalkApp() {
  const [state, setState] = useState(null);
  const [clips, setClips] = useState([]);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const clipsVersion = useRef(-1);

  const refreshClips = useCallback(async () => {
    try { const r = await ShadowTalk.listClips(); setClips(r.clips || []); } catch { /* not important */ }
  }, []);

  useEffect(() => {
    let handles = [];
    (async () => {
      handles.push(await ShadowTalk.addListener('state', (s) => setState(s)));
      handles.push(await ShadowTalk.addListener('talkError', (e) => setError(e.message || 'Something went wrong.')));
      try { setState(await ShadowTalk.getState()); } catch { setState({ joined: false }); }
      refreshClips();
    })();
    return () => handles.forEach((h) => h.remove());
  }, [refreshClips]);

  // Reload the recent messages whenever the engine says a new one was saved.
  useEffect(() => {
    if (state && state.clipsVersion !== undefined && state.clipsVersion !== clipsVersion.current) {
      clipsVersion.current = state.clipsVersion;
      refreshClips();
    }
    if (state && !state.talking && !state.speaker) refreshClips();
  }, [state && state.clipsVersion, state && state.talking, state && state.speaker, refreshClips]);

  const join = async ({ channel, name }) => {
    setError(''); setBusy(true);
    try {
      let perms = await ShadowTalk.checkPermissions();
      if (perms.microphone !== 'granted' || perms.nearby !== 'granted' || perms.notifications === 'prompt') {
        perms = await ShadowTalk.requestPermissions();
      }
      if (perms.microphone !== 'granted') {
        setError('Shadow Talk needs the microphone to send your voice. Allow it in the phone’s Settings, under Apps, Shadow Talk, Permissions.');
        return;
      }
      localStorage.setItem(SAVED, JSON.stringify({ channel, name }));
      const s = await ShadowTalk.join({ channel, name });
      setState(s);
      if (perms.nearby !== 'granted') setError('Nearby devices is off, so only phones on the same Wi-Fi will hear you. Allow it in Settings to also talk over Bluetooth.');
    } catch (e) {
      setError(e.message || 'Could not join the channel.');
    } finally {
      setBusy(false);
    }
  };

  const leave = async () => { setError(''); await ShadowTalk.leave(); };

  if (!state) return <div className="st-app"><div className="st-loading">Starting…</div></div>;

  return (
    <div className="st-app">
      {state.joined
        ? <TalkScreen state={state} clips={clips} error={error} onDismissError={() => setError('')} onLeave={leave} onError={setError} />
        : <SetupScreen saved={loadSaved()} busy={busy} error={error} preview={!!state.preview} onJoin={join} />}
    </div>
  );
}
