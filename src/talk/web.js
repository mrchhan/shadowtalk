import { WebPlugin } from '@capacitor/core';

/**
 * Browser preview of the native engine. It lets you click through the screens on a computer
 * (npm run dev). No audio is sent; a pretend phone called "Test phone" joins after a moment.
 */
export class ShadowTalkWeb extends WebPlugin {
  constructor() {
    super();
    this.s = { joined: false, preview: true, channel: '', name: '', myId: 'web', talking: false, speaker: null, peers: [], transports: { nearby: 'preview', wifi: 'preview' } };
    this.clips = [];
    this.timers = [];
  }

  emit() { this.notifyListeners('state', { ...this.s, peers: [...this.s.peers] }); }

  async checkPermissions() { return { microphone: 'granted', nearby: 'granted', notifications: 'granted' }; }
  async requestPermissions() { return this.checkPermissions(); }

  async join({ channel, name, cloud }) {
    const transports = { nearby: 'preview', wifi: 'preview' };
    if (cloud) transports.internet = 'on';
    Object.assign(this.s, { joined: true, channel, name, internet: !!cloud, transports, talking: false, speaker: null, peers: [] });
    this.emit();
    this.timers.push(setTimeout(() => { this.s.peers = [{ id: 'test', name: 'Test phone', via: this.s.internet ? ['internet'] : ['wifi'], hops: 0 }]; this.emit(); }, 1200));
    return { ...this.s };
  }

  async leave() {
    this.timers.forEach(clearTimeout); this.timers = [];
    Object.assign(this.s, { joined: false, talking: false, speaker: null, peers: [] });
    this.emit();
    return {};
  }

  async talkStart() {
    if (!this.s.joined) return { ok: false, reason: 'not_joined' };
    if (this.s.speaker) return { ok: false, reason: 'busy' };
    this.s.talking = true; this.startedAt = Date.now(); this.emit();
    return { ok: true };
  }

  async talkStop() {
    if (this.s.talking) {
      this.clips.unshift({ id: String(Date.now()), name: this.s.name, fromMe: true, startedAt: this.startedAt, durationMs: Date.now() - this.startedAt });
      this.clips = this.clips.slice(0, 10);
    }
    this.s.talking = false; this.emit();
    return {};
  }

  async getState() { return { ...this.s }; }
  async setToken() { return {}; }
  async listClips() { return { clips: this.clips }; }
  async playClip() { return {}; }
  async stopClip() { return {}; }
}
