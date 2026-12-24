import React, { useCallback, useEffect, useRef, useState } from 'react';
import { ShadowTalk } from './plugin.js';
import { cloud } from './cloud/index.js';
import { SetupScreen } from './SetupScreen.jsx';
import { TalkScreen } from './TalkScreen.jsx';
import { recentReplay } from './state.js';
import './talk.css';

const SAVED = 'shadowtalk.settings';
const TEAM_CHANNEL = 'shadowtalk.teamChannel';

function loadJson(key) {
  try { return JSON.parse(localStorage.getItem(key)) || null; } catch { return null; }
}

/** The whole Shadow Talk feature. Self-contained so it can move into ShadowFit behind a Talk tab. */
export function TalkApp() {
  const [state, setState] = useState(null);
  const [clips, setClips] = useState([]);
  const [replay, setReplay] = useState([]);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [user, setUser] = useState(null);
  const [teamChannel, setTeamChannel] = useState(() => loadJson(TEAM_CHANNEL));
  const clipsVersion = useRef(-1);

  const refreshClips = useCallback(async () => {
    try { const r = await ShadowTalk.listClips(); setClips(r.clips || []); } catch { /* not important */ }
  }, []);

  const refreshReplay = useCallback(async () => {
    if (!cloud || !teamChannel) { setReplay([]); return; }
    try { setReplay(recentReplay(await cloud.listReplay(teamChannel.channel.id))); } catch { /* offline: keep what we have */ }
  }, [teamChannel]);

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

  // Who is signed in (ShadowFit account), for team channels.
  useEffect(() => {
    if (!cloud) return undefined;
    cloud.getUser().then(setUser).catch(() => setUser(null));
    return cloud.onAuthChange((u) => setUser(u));
  }, []);

  // Reload the recent messages whenever the engine says a new one was saved.
  useEffect(() => {
    if (state && state.clipsVersion !== undefined && state.clipsVersion !== clipsVersion.current) {
      clipsVersion.current = state.clipsVersion;
      refreshClips();
      if (state.internet) setTimeout(refreshReplay, 1500); // give the upload a moment
    }
    if (state && !state.talking && !state.speaker) refreshClips();
  }, [state && state.clipsVersion, state && state.talking, state && state.speaker, refreshClips, refreshReplay]);

  // Team channel: keep the 24-hour replay fresh while the screen is open.
  const onTeam = !!(state && state.joined && state.internet);
  useEffect(() => {
    if (!onTeam) return undefined;
    refreshReplay();
    const t = setInterval(refreshReplay, 60_000);
    return () => clearInterval(t);
  }, [onTeam, refreshReplay]);

  // Team channel: sign-in tokens last about an hour, so hand the engine a fresh one regularly,
  // and straight away if it says the old one ran out.
  const internetStatus = state && state.transports && state.transports.internet;
  useEffect(() => {
    if (!onTeam || !cloud) return undefined;
    const push = () => cloud.token().then((token) => token && ShadowTalk.setToken({ token })).catch(() => {});
    if (internetStatus === 'signed_out') push();
    const t = setInterval(push, 10 * 60_000);
    const wake = () => { if (document.visibilityState === 'visible') push(); };
    document.addEventListener('visibilitychange', wake);
    return () => { clearInterval(t); document.removeEventListener('visibilitychange', wake); };
  }, [onTeam, internetStatus]);

  const permissionsOk = async () => {
    let perms = await ShadowTalk.checkPermissions();
    if (perms.microphone !== 'granted' || perms.nearby !== 'granted' || perms.notifications === 'prompt') {
      perms = await ShadowTalk.requestPermissions();
    }
    if (perms.microphone !== 'granted') {
      setError('Shadow Talk needs the microphone to send your voice. Allow it in the phone’s Settings, under Apps, Shadow Talk, Permissions.');
      return null;
    }
    return perms;
  };

  const join = async ({ channel, name }) => {
    setError(''); setBusy(true);
    try {
      const perms = await permissionsOk();
      if (!perms) return;
      localStorage.setItem(SAVED, JSON.stringify({ channel, name, tab: 'nearby' }));
      localStorage.removeItem(TEAM_CHANNEL);
      setTeamChannel(null);
      const s = await ShadowTalk.join({ channel, name });
      setState(s);
      if (perms.nearby !== 'granted') setError('Nearby devices is off, so only phones on the same Wi-Fi will hear you. Allow it in Settings to also talk over Bluetooth.');
    } catch (e) {
      setError(e.message || 'Could not join the channel.');
    } finally {
      setBusy(false);
    }
  };

  // A team channel: the same nearby talk (on the channel's own hidden code) plus the internet.
  const joinTeam = async ({ team, channel, name }) => {
    setError(''); setBusy(true);
    try {
      const perms = await permissionsOk();
      if (!perms) return;
      const settings = await cloud.liveSettings(team, channel);
      const saved = loadJson(SAVED) || {};
      localStorage.setItem(SAVED, JSON.stringify({ ...saved, name, tab: 'team' }));
      const tc = { team: { id: team.id, name: team.name }, channel: { id: channel.id, name: channel.name } };
      localStorage.setItem(TEAM_CHANNEL, JSON.stringify(tc));
      setTeamChannel(tc);
      setReplay([]);
      const s = await ShadowTalk.join({ channel: channel.offlineCode, name, cloud: settings });
      setState(s);
      if (perms.nearby !== 'granted') setError('Nearby devices is off, so only the internet and the same Wi-Fi will carry your voice. Allow it in Settings to also talk over Bluetooth.');
    } catch (e) {
      setError(e.message || 'Could not join the channel.');
    } finally {
      setBusy(false);
    }
  };

  const leave = async () => { setError(''); await ShadowTalk.leave(); };

  if (!state) return <div className="st-app"><div className="st-loading">Starting…</div></div>;

  const label = state.internet && teamChannel ? `${teamChannel.team.name} · ${teamChannel.channel.name}` : null;

  return (
    <div className="st-app">
      {state.joined
        ? <TalkScreen state={state} label={label} clips={clips} replay={state.internet ? replay : null} error={error}
            onDismissError={() => setError('')} onLeave={leave} onError={setError} onRefreshReplay={refreshReplay} />
        : <SetupScreen saved={loadJson(SAVED) || {}} busy={busy} error={error} preview={!!state.preview} user={user} onJoin={join} onJoinTeam={joinTeam} />}
    </div>
  );
}
