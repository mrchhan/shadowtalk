// Pure helpers for Shadow Talk. No React, no Capacitor, so they can be tested with `node --test`.

// Letters and digits that are hard to mix up when read out loud (no 0/O, 1/I/L).
const CODE_CHARS = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';

/** Make a new 6-character channel code, e.g. "K7RM3Q". `rand` returns 0..1 (Math.random by default). */
export function makeChannelCode(rand = Math.random) {
  let out = '';
  for (let i = 0; i < 6; i++) out += CODE_CHARS[Math.floor(rand() * CODE_CHARS.length) % CODE_CHARS.length];
  return out;
}

/** Tidy what someone typed: upper case, letters and digits only, at most 12 characters. */
export function normalizeChannel(text) {
  return String(text || '').toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 12);
}

export function isValidChannel(text) {
  return normalizeChannel(text).length >= 4;
}

/** Tidy a display name: trimmed, single spaces, at most 24 characters. */
export function normalizeName(text) {
  return String(text || '').replace(/\s+/g, ' ').trim().slice(0, 24);
}

const VIA_LABEL = { nearby: 'Bluetooth', wifi: 'Wi-Fi', internet: 'Internet', relay: 'via another phone' };

/**
 * "Wi-Fi", "Bluetooth and Wi-Fi", "via 2 phones" ... for the list of people on the channel.
 * `hops` is how many phones pass their voice on to you (0 or missing when you hear them directly).
 */
export function describeVia(via = [], hops = 0) {
  const labels = [...new Set(via)].map((v) => (v === 'relay' && hops > 1 ? `via ${hops} phones` : VIA_LABEL[v] || v));
  if (labels.length <= 1) return labels[0] || '';
  return labels.slice(0, -1).join(', ') + ' and ' + labels[labels.length - 1];
}

/** People sorted by name, so the list doesn't jump around as phones connect. */
export function sortPeople(peers = []) {
  return [...peers].sort((a, b) => String(a.name).localeCompare(String(b.name)) || String(a.id).localeCompare(String(b.id)));
}

/**
 * What the status line above the talk button says.
 * state: { joined, talking, speaker: {name}|null, peers: [] }
 */
export function statusLine(state) {
  if (!state || !state.joined) return { tone: 'idle', text: 'Not on a channel' };
  if (state.talking) return { tone: 'live', text: 'You are talking' };
  if (state.speaker) return { tone: 'busy', text: `${state.speaker.name || 'Someone'} is talking` };
  const n = (state.peers || []).length;
  if (n === 0) return { tone: 'idle', text: 'Waiting for others to join this channel' };
  return { tone: 'free', text: n === 1 ? 'Channel free · 1 other phone' : `Channel free · ${n} other phones` };
}

/** "12 s", "1 min 5 s" for clip lengths. */
export function formatDuration(ms) {
  const s = Math.max(0, Math.round((ms || 0) / 1000));
  if (s < 60) return `${s} s`;
  const m = Math.floor(s / 60);
  return `${m} min ${s % 60} s`;
}

/** "just now", "3 min ago", "2 h ago" for the recent messages list. */
export function formatAgo(timeMs, nowMs = Date.now()) {
  const s = Math.max(0, Math.round((nowMs - timeMs) / 1000));
  if (s < 45) return 'just now';
  const m = Math.round(s / 60);
  if (m < 60) return `${m} min ago`;
  const h = Math.round(m / 60);
  if (h < 24) return `${h} h ago`;
  return `${Math.round(h / 24)} d ago`;
}

// ---------------- QR codes ----------------
// A channel QR holds "shadowtalk:channel:HOME42"; a team invite QR holds "shadowtalk:team:K7RM3QXP".

export function channelQrText(code) {
  return `shadowtalk:channel:${normalizeChannel(code)}`;
}

export function teamQrText(inviteCode) {
  return `shadowtalk:team:${normalizeInvite(inviteCode)}`;
}

/** Invite codes: same letters as channel codes, 6 to 12 of them. */
export function normalizeInvite(text) {
  return normalizeChannel(text);
}

export function isValidInvite(text) {
  return normalizeInvite(text).length >= 6;
}

/**
 * What a scanned QR code means: { kind: 'channel', code } or { kind: 'team', code }, or null.
 * A bare code (someone made their own QR with just "HOME42") counts as a channel code.
 */
export function parseQr(text) {
  const t = String(text || '').trim();
  const m = /^shadowtalk:(channel|team):([A-Za-z0-9-]+)$/i.exec(t);
  if (m) {
    const code = normalizeChannel(m[2]);
    if (m[1].toLowerCase() === 'team') return isValidInvite(code) ? { kind: 'team', code } : null;
    return isValidChannel(code) ? { kind: 'channel', code } : null;
  }
  if (/^[A-Za-z0-9-]{4,12}$/.test(t) && isValidChannel(t)) return { kind: 'channel', code: normalizeChannel(t) };
  return null;
}

// ---------------- teams ----------------

/** Owners and managers can add channels, show the invite code and remove people. */
export function canManage(role) {
  return role === 'owner' || role === 'manager';
}

const ROLE_LABEL = { owner: 'Owner', manager: 'Manager', member: 'Member' };
export function roleLabel(role) {
  return ROLE_LABEL[role] || 'Member';
}

/** Tidy a team or channel name: trimmed, single spaces, 2 to 40 characters. */
export function normalizeTitle(text) {
  return String(text || '').replace(/\s+/g, ' ').trim().slice(0, 40);
}

export function isValidTitle(text) {
  return normalizeTitle(text).length >= 2;
}

const INTERNET_TEXT = {
  starting: 'Internet: connecting',
  connecting: 'Internet: connecting',
  on: 'Internet: on',
  offline: 'Internet: no connection, nearby only',
  signed_out: 'Internet: sign in again',
  no_access: 'Internet: not a member of this channel',
  not_set_up: 'Internet: not set up in this build',
  error: 'Internet: problem, retrying',
};

/** The internet chip under "On this channel", or '' on a plain channel code. */
export function internetText(state) {
  if (!state || !state.internet) return '';
  const s = (state.transports && state.transports.internet) || 'starting';
  return INTERNET_TEXT[s] || 'Internet: ' + s;
}

/** Replay clips from the last 24 hours only, newest first. */
export function recentReplay(clips = [], nowMs = Date.now()) {
  const day = 24 * 60 * 60 * 1000;
  return clips
    .filter((c) => c && c.startedAt && nowMs - c.startedAt < day)
    .sort((a, b) => b.startedAt - a.startedAt);
}
