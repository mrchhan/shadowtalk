import React, { useState } from 'react';
import { Wordmark } from './Wordmark.jsx';
import { makeChannelCode, normalizeChannel, isValidChannel, normalizeName } from './state.js';

export function SetupScreen({ saved, busy, error, preview, onJoin }) {
  const [name, setName] = useState(saved.name || '');
  const [channel, setChannel] = useState(saved.channel || '');
  const ok = normalizeName(name).length > 0 && isValidChannel(channel);

  const submit = (e) => {
    e.preventDefault();
    if (ok && !busy) onJoin({ name: normalizeName(name), channel: normalizeChannel(channel) });
  };

  return (
    <form className="st-setup" onSubmit={submit}>
      <Wordmark size={34} />
      <p className="st-lead">A walkie-talkie for your home. It works with mobile data and internet switched off.</p>

      {preview && <div className="st-note">Browser preview: the screens work, but no voice is sent. Install the Android app to talk.</div>}

      <label className="st-field">
        <span>Your name</span>
        <input value={name} onChange={(e) => setName(e.target.value)} placeholder="e.g. Ammi, Ali, Kitchen" maxLength={24} autoComplete="off" />
      </label>

      <label className="st-field">
        <span>Channel code</span>
        <div className="st-row">
          <input value={channel} onChange={(e) => setChannel(normalizeChannel(e.target.value))} placeholder="e.g. HOME42" maxLength={12} autoCapitalize="characters" autoComplete="off" />
          <button type="button" className="st-btn" onClick={() => setChannel(makeChannelCode())}>New code</button>
        </div>
        <small>Everyone who should hear each other types the same code. Anyone nearby with the code can listen, like a real radio.</small>
      </label>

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
  );
}
