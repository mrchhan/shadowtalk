// A pretend server for the browser preview (npm run dev). Nothing leaves the computer: teams and
// channels live in this browser's storage. Any email and password signs in.
import { makeChannelCode, normalizeInvite, normalizeTitle } from '../state.js';

const KEY = 'shadowtalk.preview.cloud';

function load() {
  try { return JSON.parse(localStorage.getItem(KEY)) || { user: null, teams: [] }; } catch { return { user: null, teams: [] }; }
}
function save(db) { localStorage.setItem(KEY, JSON.stringify(db)); }
const uid = () => Math.random().toString(36).slice(2, 10);
const wait = (ms = 250) => new Promise((r) => setTimeout(r, ms));

export function previewCloud() {
  const listeners = new Set();
  const tell = (u) => listeners.forEach((cb) => cb(u));

  const mine = (db) => db.teams.filter((t) => db.user && t.members.some((m) => m.userId === db.user.id));
  const roleOf = (db, t) => (t.members.find((m) => m.userId === db.user.id) || {}).role;

  return {
    ready: true,
    preview: true,
    async getUser() { return load().user; },
    onAuthChange(cb) { listeners.add(cb); return () => listeners.delete(cb); },
    async signIn(email) {
      await wait();
      const db = load();
      db.user = { id: 'u-' + email.toLowerCase(), email };
      save(db); tell(db.user);
    },
    async signOut() { const db = load(); db.user = null; save(db); tell(null); },
    async listTeams() {
      await wait(150);
      const db = load();
      return mine(db).map((t) => ({ id: t.id, name: t.name, role: roleOf(db, t), myName: (t.members.find((m) => m.userId === db.user.id) || {}).name }));
    },
    async createTeam(name, myName) {
      const db = load();
      const t = { id: uid(), name: normalizeTitle(name), inviteCode: makeChannelCode() + makeChannelCode().slice(0, 2), members: [{ userId: db.user.id, name: myName, role: 'owner' }], channels: [{ id: uid(), name: 'General', offlineCode: makeChannelCode() + makeChannelCode() }] };
      db.teams.push(t); save(db);
      return { id: t.id, name: t.name, role: 'owner', myName };
    },
    async joinTeam(code, myName) {
      await wait();
      const db = load();
      const t = db.teams.find((x) => x.inviteCode === normalizeInvite(code));
      if (!t) throw new Error('No team has that invite code. Check it with the team’s owner.');
      if (!t.members.some((m) => m.userId === db.user.id)) t.members.push({ userId: db.user.id, name: myName, role: 'member' });
      save(db);
      return { id: t.id, name: t.name, role: roleOf(db, t), myName };
    },
    async leaveTeam(teamId) {
      const db = load();
      const t = db.teams.find((x) => x.id === teamId);
      if (t) t.members = t.members.filter((m) => m.userId !== db.user.id);
      save(db);
    },
    async teamDetails(teamId) {
      await wait(150);
      const db = load();
      const t = db.teams.find((x) => x.id === teamId);
      if (!t) throw new Error('That team is gone.');
      const role = roleOf(db, t);
      return { team: { id: t.id, name: t.name, role }, channels: t.channels, members: t.members, inviteCode: role === 'owner' || role === 'manager' ? t.inviteCode : null };
    },
    async createChannel(teamId, name) {
      const db = load();
      const t = db.teams.find((x) => x.id === teamId);
      const c = { id: uid(), name: normalizeTitle(name), offlineCode: makeChannelCode() + makeChannelCode() };
      t.channels.push(c); save(db);
      return c;
    },
    async deleteChannel(channelId) {
      const db = load();
      db.teams.forEach((t) => { t.channels = t.channels.filter((c) => c.id !== channelId); });
      save(db);
    },
    async removeMember(teamId, userId) {
      const db = load();
      const t = db.teams.find((x) => x.id === teamId);
      t.members = t.members.filter((m) => m.userId !== userId); save(db);
    },
    async newInviteCode(teamId) {
      const db = load();
      const t = db.teams.find((x) => x.id === teamId);
      t.inviteCode = makeChannelCode() + makeChannelCode().slice(0, 2); save(db);
      return t.inviteCode;
    },
    async liveSettings(team, channel) { return { kind: 'preview', channelId: channel.id, label: `${team.name} · ${channel.name}` }; },
    async token() { return 'preview'; },
    async listReplay() { return []; },
    async replayUrl() { return ''; },
  };
}
