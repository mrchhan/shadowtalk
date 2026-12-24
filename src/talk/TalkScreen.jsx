import React, { useEffect, useRef, useState } from 'react';
import { ShadowTalk } from './plugin.js';
import { cloud } from './cloud/index.js';
import { Wordmark } from './Wordmark.jsx';
import { QrBox } from './Qr.jsx';
import { statusLine, sortPeople, describeVia, formatDuration, formatAgo, internetText, channelQrText } from './state.js';

function buzz(ms) { try { navigator.vibrate && navigator.vibrate(ms); } catch { /* no vibration */ } }

/** Big hold-to-talk button. Press and hold to talk, let go to listen. */
function TalkButton({ state, onError }) {
  const holding = useRef(false);
  const [denied, setDenied] = useState(false);

  const start = async (e) => {
    e.preventDefault();
    if (holding.current) return;
    holding.current = true;
    try { e.currentTarget.setPointerCapture && e.currentTarget.setPointerCapture(e.pointerId); } catch { /* fine */ }
    const r = await ShadowTalk.talkStart();
    if (!r.ok) {
      holding.current = false;
      setDenied(true); setTimeout(() => setDenied(false), 700);
      buzz([30, 60, 30]);
      if (r.reason && r.reason !== 'busy') onError(r.message || 'Could not start talking.');
      return;
    }
    buzz(25);
    if (!holding.current) ShadowTalk.talkStop(); // let go before the engine was ready
  };

  const stop = (e) => {
    if (e) e.preventDefault();
    if (!holding.current) return;
    holding.current = false;
    ShadowTalk.talkStop();
  };

  // If the screen is left while holding, stop talking.
  useEffect(() => () => { if (holding.current) ShadowTalk.talkStop(); }, []);

  const mode = state.talking ? 'live' : state.speaker ? 'busy' : 'free';
  const label = state.talking ? 'Talking… let go to listen' : state.speaker ? `${state.speaker.name || 'Someone'} is talking` : 'Hold to talk';

  return (
    <button
      type="button"
      className={`st-ptt st-ptt-${mode}${denied ? ' st-shake' : ''}`}
      onPointerDown={start}
      onPointerUp={stop}
      onPointerCancel={stop}
      onLostPointerCapture={stop}
      onContextMenu={(e) => e.preventDefault()}
      aria-label={label}
    >
      <svg viewBox="0 0 24 24" width="64" height="64" aria-hidden="true"><path fill="currentColor" d="M12 15a3.5 3.5 0 0 0 3.5-3.5v-6a3.5 3.5 0 0 0-7 0v6A3.5 3.5 0 0 0 12 15Zm6-3.5a1 1 0 1 0-2 0 4 4 0 0 1-8 0 1 1 0 1 0-2 0 6 6 0 0 0 5 5.91V20H8.5a1 1 0 1 0 0 2h7a1 1 0 1 0 0-2H13v-2.59a6 6 0 0 0 5-5.91Z"/></svg>
      <span>{label}</span>
    </button>
  );
}

const TRANSPORT_TEXT = {
  nearby: { on: 'Bluetooth: on', off: 'Bluetooth: off', no_permission: 'Bluetooth: needs Nearby devices permission', unavailable: 'Bluetooth: Google Play services missing', error: 'Bluetooth: problem, retrying' },
  wifi: { on: 'Wi-Fi: on', no_wifi: 'Wi-Fi: not connected', error: 'Wi-Fi: problem, retrying' },
};

/** Team channels: every message from the last 24 hours, kept on the server, to play again. */
function Replay({ replay, busyTalking, onRefresh }) {
  const audio = useRef(null);
  const [playing, setPlaying] = useState(null);
  const [problem, setProblem] = useState('');

  useEffect(() => () => { if (audio.current) audio.current.pause(); }, []);
  // Live talk comes first: stop replay when someone talks.
  useEffect(() => { if (busyTalking && audio.current) { audio.current.pause(); setPlaying(null); } }, [busyTalking]);

  const play = async (clip) => {
    setProblem('');
    try {
      if (audio.current) audio.current.pause();
      const url = await cloud.replayUrl(clip);
      const a = new Audio(url);
      audio.current = a;
      a.onended = () => setPlaying(null);
      a.onerror = () => { setPlaying(null); setProblem('That message couldn’t be played. Check the internet and try again.'); };
      setPlaying(clip.id);
      await a.play();
    } catch {
      setPlaying(null);
      setProblem('That message couldn’t be played. Check the internet and try again.');
    }
  };
  const stop = () => { if (audio.current) audio.current.pause(); setPlaying(null); };

  return (
    <section className="st-card">
      <div className="st-row st-between"><h3>Last 24 hours</h3><button className="st-btn st-small" onClick={onRefresh}>Refresh</button></div>
      {problem && <div className="st-error">{problem}</div>}
      {replay.length === 0
        ? <p className="st-dim">Messages on this team channel stay on the server for 24 hours, so anyone in the team can catch up.</p>
        : <ul className="st-clips">
            {replay.map((c) => (
              <li key={c.id}>
                <div>
                  <b>{c.name || 'Someone'}</b>
                  <small> · {formatDuration(c.durationMs)} · {formatAgo(c.startedAt)}</small>
                </div>
                {playing === c.id
                  ? <button className="st-btn st-small" onClick={stop}>Stop</button>
                  : <button className="st-btn st-small" disabled={busyTalking} onClick={() => play(c)}>Play</button>}
              </li>
            ))}
          </ul>}
    </section>
  );
}

export function TalkScreen({ state, label, clips, replay, error, onDismissError, onLeave, onError, onRefreshReplay }) {
  const status = statusLine(state);
  const people = sortPeople(state.peers);
  const t = state.transports || {};
  const net = internetText(state);
  const [showQr, setShowQr] = useState(false);

  return (
    <div className="st-talk">
      <header className="st-top">
        <Wordmark size={20} />
        <button className="st-btn st-small" onClick={onLeave}>Leave</button>
      </header>

      {label
        ? <div className="st-channel">Team channel <b>{label}</b> · you are <b>{state.name}</b></div>
        : <div className="st-channel">Channel <b>{state.channel}</b> · you are <b>{state.name}</b>{' '}
            <button className="st-linkbtn" onClick={() => setShowQr((v) => !v)}>{showQr ? 'hide QR' : 'show QR'}</button></div>}
      {showQr && !label && <QrBox text={channelQrText(state.channel)} caption={`Scan to join channel ${state.channel}`} />}
      {state.preview && <div className="st-note">Browser preview: no voice is sent.</div>}
      {error && <div className="st-error" role="alert" onClick={onDismissError}>{error}</div>}

      <div className={`st-status st-status-${status.tone}`}>{status.text}</div>

      <TalkButton state={state} onError={onError} />

      <section className="st-card">
        <h3>On this channel</h3>
        {people.length === 0
          ? <p className="st-dim">{label ? 'Nobody else is on this channel yet.' : <>Nobody yet. Ask them to open Shadow Talk and type <b>{state.channel}</b>.</>}</p>
          : <ul className="st-people">
              {people.map((p) => (
                <li key={p.id} className={state.speaker && state.speaker.id === p.id ? 'st-speaking' : ''}>
                  <span className="st-dot" />{p.name || 'Phone'} <small>{describeVia(p.via, p.hops)}</small>
                </li>
              ))}
            </ul>}
        <p className="st-links">
          <span className={`st-link st-link-${t.nearby || 'off'}`}>{(TRANSPORT_TEXT.nearby[t.nearby]) || 'Bluetooth: starting'}</span>
          <span className={`st-link st-link-${t.wifi || 'off'}`}>{(TRANSPORT_TEXT.wifi[t.wifi]) || 'Wi-Fi: starting'}</span>
          {net && <span className={`st-link st-link-${t.internet || 'off'}`}>{net}</span>}
        </p>
      </section>

      {replay && cloud && <Replay replay={replay} busyTalking={!!(state.talking || state.speaker)} onRefresh={onRefreshReplay} />}

      <section className="st-card">
        <h3>{replay ? 'On this phone' : 'Recent messages'}</h3>
        {clips.length === 0
          ? <p className="st-dim">The last 10 messages are kept on this phone so you can play them again.</p>
          : <ul className="st-clips">
              {clips.map((c) => (
                <li key={c.id}>
                  <div>
                    <b>{c.fromMe ? 'You' : c.name || 'Someone'}</b>
                    <small> · {formatDuration(c.durationMs)} · {formatAgo(c.startedAt)}</small>
                  </div>
                  {state.playingClipId === c.id
                    ? <button className="st-btn st-small" onClick={() => ShadowTalk.stopClip()}>Stop</button>
                    : <button className="st-btn st-small" onClick={() => ShadowTalk.playClip({ id: c.id })}>Play</button>}
                </li>
              ))}
            </ul>}
      </section>

      <p className="st-foot">Shadow Talk keeps listening with the screen off while you’re on a channel. Tap Leave to stop.</p>
    </div>
  );
}
