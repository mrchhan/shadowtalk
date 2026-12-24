import React, { useCallback, useEffect, useState } from 'react';
import { cloud } from './cloud/index.js';
import { QrBox, QrScanner } from './Qr.jsx';
import { canManage, roleLabel, normalizeTitle, isValidTitle, normalizeInvite, isValidInvite, teamQrText } from './state.js';

const SHADOWFIT_SIGNUP = 'https://fit.thecreativeshadow.com';

function useAsync() {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const run = useCallback(async (fn) => {
    setError(''); setBusy(true);
    try { return await fn(); } catch (e) { setError((e && e.message) || 'Something went wrong. Check the internet and try again.'); return undefined; } finally { setBusy(false); }
  }, []);
  return { busy, error, setError, run };
}

function SignIn() {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const { busy, error, run } = useAsync();
  const submit = (e) => {
    e.preventDefault();
    if (email && password && !busy) run(() => cloud.signIn(email.trim(), password));
  };
  return (
    <form className="st-stack" onSubmit={submit}>
      <p className="st-dim">Sign in with your ShadowFit account to talk with your team over the internet as well as nearby.</p>
      <label className="st-field"><span>Email</span>
        <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="username" inputMode="email" />
      </label>
      <label className="st-field"><span>Password</span>
        <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" />
      </label>
      {error && <div className="st-error" role="alert">{error}</div>}
      <button type="submit" className="st-btn st-primary st-wide" disabled={!email || !password || busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
      <p className="st-dim st-small-text">No ShadowFit account yet? <a href={SHADOWFIT_SIGNUP} target="_blank" rel="noreferrer">Create one at ShadowFit</a>, then come back and sign in.</p>
    </form>
  );
}

function TeamDetail({ team, myName, onBack, onJoin, joining }) {
  const [d, setD] = useState(null);
  const [newChannel, setNewChannel] = useState('');
  const [showInvite, setShowInvite] = useState(false);
  const { busy, error, run } = useAsync();
  const manage = canManage(team.role);

  const reload = useCallback(() => run(async () => setD(await cloud.teamDetails(team.id))), [team.id, run]);
  useEffect(() => { reload(); }, [reload]);

  const addChannel = (e) => {
    e.preventDefault();
    if (!isValidTitle(newChannel)) return;
    run(async () => { await cloud.createChannel(team.id, normalizeTitle(newChannel)); setNewChannel(''); setD(await cloud.teamDetails(team.id)); });
  };

  return (
    <div className="st-stack">
      <div className="st-row st-between">
        <button type="button" className="st-btn st-small" onClick={onBack}>‹ Teams</button>
        <small className="st-dim">{roleLabel(team.role)}</small>
      </div>
      <h3 className="st-title">{team.name}</h3>
      {error && <div className="st-error" role="alert">{error}</div>}
      {!d ? <p className="st-dim">Loading…</p> : (
        <>
          <section className="st-card">
            <h3>Channels</h3>
            {d.channels.length === 0 && <p className="st-dim">No channels yet.</p>}
            <ul className="st-list">
              {d.channels.map((c) => (
                <li key={c.id}>
                  <span>{c.name}</span>
                  <span className="st-row">
                    {manage && <button type="button" className="st-btn st-small" disabled={busy} onClick={() => { if (window.confirm(`Delete the channel “${c.name}”? Its replay goes too.`)) run(async () => { await cloud.deleteChannel(c.id); setD(await cloud.teamDetails(team.id)); }); }}>Delete</button>}
                    <button type="button" className="st-btn st-small st-primary" disabled={joining || !myName} onClick={() => onJoin(team, c)}>Join</button>
                  </span>
                </li>
              ))}
            </ul>
            {!myName && <p className="st-dim">Type your name at the top first.</p>}
            {manage && (
              <form className="st-row st-gap-top" onSubmit={addChannel}>
                <input value={newChannel} onChange={(e) => setNewChannel(e.target.value)} placeholder="New channel, e.g. Block A" maxLength={40} />
                <button type="submit" className="st-btn" disabled={!isValidTitle(newChannel) || busy}>Add</button>
              </form>
            )}
          </section>

          {manage && d.inviteCode && (
            <section className="st-card">
              <h3>Invite people</h3>
              <p className="st-dim">They sign in to Shadow Talk with their ShadowFit account, tap <b>Join a team</b> and type or scan this code.</p>
              <div className="st-code">{d.inviteCode}</div>
              <div className="st-row st-gap-top">
                <button type="button" className="st-btn st-small" onClick={() => setShowInvite((v) => !v)}>{showInvite ? 'Hide QR' : 'Show QR'}</button>
                <button type="button" className="st-btn st-small" disabled={busy} onClick={() => { if (window.confirm('Make a new invite code? The old code stops working, but people already in the team stay.')) run(async () => { const code = await cloud.newInviteCode(team.id); setD({ ...d, inviteCode: code }); }); }}>New code</button>
              </div>
              {showInvite && <QrBox text={teamQrText(d.inviteCode)} caption={`Join ${team.name} on Shadow Talk`} />}
            </section>
          )}

          <section className="st-card">
            <h3>People</h3>
            <ul className="st-list">
              {d.members.map((m) => (
                <li key={m.userId}>
                  <span>{m.name || 'Someone'} <small className="st-dim">· {roleLabel(m.role)}</small></span>
                  {manage && m.role !== 'owner' && (
                    <button type="button" className="st-btn st-small" disabled={busy} onClick={() => { if (window.confirm(`Remove ${m.name || 'this person'} from ${team.name}?`)) run(async () => { await cloud.removeMember(team.id, m.userId); setD(await cloud.teamDetails(team.id)); }); }}>Remove</button>
                  )}
                </li>
              ))}
            </ul>
          </section>

          {team.role !== 'owner' && (
            <button type="button" className="st-btn st-wide" disabled={busy} onClick={() => { if (window.confirm(`Leave ${team.name}?`)) run(async () => { await cloud.leaveTeam(team.id); onBack(true); }); }}>Leave this team</button>
          )}
        </>
      )}
    </div>
  );
}

/** Team channels: sign in with ShadowFit, pick a team and a channel. Talks nearby and over the internet. */
export function TeamPanel({ user, myName, onJoin, joining, scannedInvite, onScanned }) {
  const [teams, setTeams] = useState(null);
  const [open, setOpen] = useState(null);
  const [mode, setMode] = useState('list'); // list | create | join
  const [title, setTitle] = useState('');
  const [invite, setInvite] = useState('');
  const [scanning, setScanning] = useState(false);
  const { busy, error, setError, run } = useAsync();

  const reload = useCallback(() => run(async () => setTeams(await cloud.listTeams())), [run]);
  useEffect(() => { if (user) reload(); else setTeams(null); }, [user, reload]);

  // A team QR scanned from the main screen lands here.
  useEffect(() => {
    if (scannedInvite) { setInvite(scannedInvite); setMode('join'); setOpen(null); onScanned && onScanned(); }
  }, [scannedInvite, onScanned]);

  if (!cloud) return <div className="st-note">Team channels over the internet aren’t set up in this test build yet. Channel codes still work nearby.</div>;
  if (!user) return <SignIn />;

  if (open) {
    return <TeamDetail team={open} myName={myName} joining={joining} onJoin={onJoin} onBack={(changed) => { setOpen(null); if (changed) reload(); }} />;
  }

  const create = (e) => {
    e.preventDefault();
    if (!isValidTitle(title) || !myName) return;
    run(async () => { const t = await cloud.createTeam(normalizeTitle(title), myName); setTitle(''); setMode('list'); await reload(); setOpen(t); });
  };
  const join = (e) => {
    if (e) e.preventDefault();
    if (!isValidInvite(invite) || !myName) return;
    run(async () => { const t = await cloud.joinTeam(normalizeInvite(invite), myName); setInvite(''); setMode('list'); await reload(); setOpen(t); });
  };

  if (scanning) {
    return <QrScanner onClose={() => setScanning(false)} onResult={(r) => {
      setScanning(false);
      if (r.kind === 'team') { setInvite(r.code); setMode('join'); } else setError('That’s a channel code, not a team invite. Use it on the Nearby tab.');
    }} />;
  }

  return (
    <div className="st-stack">
      <div className="st-row st-between">
        <small className="st-dim">Signed in as {user.email}</small>
        <button type="button" className="st-btn st-small" onClick={() => cloud.signOut()}>Sign out</button>
      </div>
      {error && <div className="st-error" role="alert">{error}</div>}
      {!myName && <div className="st-note">Type your name at the top first. Your team sees it.</div>}

      {mode === 'list' && (
        <>
          {teams === null ? <p className="st-dim">Loading your teams…</p>
            : teams.length === 0 ? <p className="st-dim">You’re not in a team yet. Create one, or join with an invite code from your team’s owner.</p>
            : <ul className="st-list st-card">
                {teams.map((t) => (
                  <li key={t.id}>
                    <span>{t.name} <small className="st-dim">· {roleLabel(t.role)}</small></span>
                    <button type="button" className="st-btn st-small st-primary" onClick={() => setOpen(t)}>Open</button>
                  </li>
                ))}
              </ul>}
          <div className="st-row">
            <button type="button" className="st-btn st-grow" onClick={() => setMode('create')}>Create a team</button>
            <button type="button" className="st-btn st-grow" onClick={() => setMode('join')}>Join a team</button>
          </div>
        </>
      )}

      {mode === 'create' && (
        <form className="st-stack" onSubmit={create}>
          <label className="st-field"><span>Team name</span>
            <input value={title} onChange={(e) => setTitle(e.target.value)} placeholder="e.g. Malik family, Block A crew" maxLength={40} />
          </label>
          <small className="st-dim">You become the owner. A channel called General is made for you.</small>
          <div className="st-row">
            <button type="button" className="st-btn st-grow" onClick={() => setMode('list')}>Back</button>
            <button type="submit" className="st-btn st-primary st-grow" disabled={!isValidTitle(title) || !myName || busy}>{busy ? 'Creating…' : 'Create'}</button>
          </div>
        </form>
      )}

      {mode === 'join' && (
        <form className="st-stack" onSubmit={join}>
          <label className="st-field"><span>Invite code</span>
            <div className="st-row">
              <input value={invite} onChange={(e) => setInvite(normalizeInvite(e.target.value))} placeholder="e.g. K7RM3QXP" maxLength={12} autoCapitalize="characters" autoComplete="off" />
              <button type="button" className="st-btn" onClick={() => setScanning(true)}>Scan</button>
            </div>
          </label>
          <div className="st-row">
            <button type="button" className="st-btn st-grow" onClick={() => setMode('list')}>Back</button>
            <button type="submit" className="st-btn st-primary st-grow" disabled={!isValidInvite(invite) || !myName || busy}>{busy ? 'Joining…' : 'Join team'}</button>
          </div>
        </form>
      )}
    </div>
  );
}
