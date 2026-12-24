import React, { useState } from 'react';
import { Wordmark } from './Wordmark.jsx';
import { TeamPanel } from './TeamPanel.jsx';
import { QrBox, QrScanner } from './Qr.jsx';
import { makeChannelCode, normalizeChannel, isValidChannel, normalizeName, channelQrText } from './state.js';

export function SetupScreen({ saved, busy, error, preview, user, onJoin, onJoinTeam }) {
  const [name, setName] = useState(saved.name || '');
  const [channel, setChannel] = useState(saved.channel || '');
  const [tab, setTab] = useState(saved.tab === 'team' ? 'team' : 'nearby');
  const [scanning, setScanning] = useState(false);
  const [showQr, setShowQr] = useState(false);
  const [scanNote, setScanNote] = useState('');
  const [scannedInvite, setScannedInvite] = useState('');
  const myName = normalizeName(name);
  const ok = myName.length > 0 && isValidChannel(channel);

  const submit = (e) => {
    e.preventDefault();
    if (ok && !busy) onJoin({ name: myName, channel: normalizeChannel(channel) });
  };

  const scanned = (r) => {
    setScanning(false);
    if (r.kind === 'channel') { setChannel(r.code); setScanNote(`Scanned channel ${r.code}. Tap Join channel.`); }
    else { setTab('team'); setScannedInvite(r.code); }
  };

  if (scanning) return <QrScanner onResult={scanned} onClose={() => setScanning(false)} />;

  return (
    <div className="st-setup">
      <Wordmark size={34} />
      <p className="st-lead">A walkie-talkie for your phone. Nearby it works with mobile data and internet switched off; team channels also reach people far away over the internet.</p>

      {preview && <div className="st-note">Browser preview: the screens work, but no voice is sent. Install the Android app to talk.</div>}

      <label className="st-field">
        <span>Your name</span>
        <input value={name} onChange={(e) => setName(e.target.value)} placeholder="e.g. Ammi, Ali, Kitchen" maxLength={24} autoComplete="off" />
      </label>

      <div className="st-tabs" role="tablist">
        <button type="button" role="tab" aria-selected={tab === 'nearby'} className={tab === 'nearby' ? 'st-tab st-tab-on' : 'st-tab'} onClick={() => setTab('nearby')}>Nearby (no account)</button>
        <button type="button" role="tab" aria-selected={tab === 'team'} className={tab === 'team' ? 'st-tab st-tab-on' : 'st-tab'} onClick={() => setTab('team')}>Team (internet too)</button>
      </div>

      {tab === 'nearby' ? (
        <form className="st-stack" onSubmit={submit}>
          <label className="st-field">
            <span>Channel code</span>
            <div className="st-row">
              <input value={channel} onChange={(e) => { setChannel(normalizeChannel(e.target.value)); setScanNote(''); }} placeholder="e.g. HOME42" maxLength={12} autoCapitalize="characters" autoComplete="off" />
              <button type="button" className="st-btn" onClick={() => { setChannel(makeChannelCode()); setScanNote(''); }}>New code</button>
            </div>
            <small>Everyone who should hear each other uses the same code. Anyone nearby with the code can listen, like a real radio.</small>
          </label>
          <div className="st-row">
            <button type="button" className="st-btn st-grow" onClick={() => setScanning(true)}>Scan a QR code</button>
            <button type="button" className="st-btn st-grow" disabled={!isValidChannel(channel)} onClick={() => setShowQr((v) => !v)}>{showQr ? 'Hide QR' : 'Show QR'}</button>
          </div>
          {scanNote && <div className="st-note">{scanNote}</div>}
          {showQr && isValidChannel(channel) && <QrBox text={channelQrText(channel)} caption={`Scan to join channel ${normalizeChannel(channel)}`} />}

          {error && <div className="st-error" role="alert">{error}</div>}

          <button type="submit" className="st-btn st-primary st-wide" disabled={!ok || busy}>{busy ? 'Joining…' : 'Join channel'}</button>

          <div className="st-tips">
            <b>How phones find each other</b>
            <ul>
              <li>Keep Bluetooth on: phones a room or two apart connect directly.</li>
              <li>For the whole house, join the same Wi-Fi. The router doesn’t need internet.</li>
              <li>No router? One Android phone can turn on its hotspot (with mobile data off) and the others join it.</li>
            </ul>
          </div>
        </form>
      ) : (
        <>
          {error && <div className="st-error" role="alert">{error}</div>}
          <TeamPanel user={user} myName={myName} joining={busy} scannedInvite={scannedInvite} onScanned={() => setScannedInvite('')}
            onJoin={(team, ch) => onJoinTeam({ team, channel: ch, name: myName })} />
        </>
      )}
    </div>
  );
}
