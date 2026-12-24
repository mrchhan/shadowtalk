import { test } from 'node:test';
import assert from 'node:assert/strict';
import { makeChannelCode, normalizeChannel, isValidChannel, normalizeName, describeVia, sortPeople, statusLine, formatDuration, formatAgo } from './state.js';

test('channel codes are 6 easy-to-read characters', () => {
  let i = 0;
  const seq = [0, 0.2, 0.4, 0.6, 0.8, 0.999];
  const code = makeChannelCode(() => seq[i++]);
  assert.equal(code.length, 6);
  assert.match(code, /^[A-HJ-NP-Z2-9]{6}$/);
  for (let k = 0; k < 200; k++) assert.match(makeChannelCode(), /^[A-HJ-NP-Z2-9]{6}$/);
});

test('typed channel codes are tidied', () => {
  assert.equal(normalizeChannel(' home-42 a '), 'HOME42A');
  assert.equal(normalizeChannel('abcdefghijklmnop'), 'ABCDEFGHIJKL');
  assert.equal(isValidChannel('ab1'), false);
  assert.equal(isValidChannel('ab-12'), true);
});

test('names are tidied', () => {
  assert.equal(normalizeName('  Ammi   jaan '), 'Ammi jaan');
  assert.equal(normalizeName('x'.repeat(40)).length, 24);
});

test('connection labels read naturally', () => {
  assert.equal(describeVia([]), '');
  assert.equal(describeVia(['wifi']), 'Wi-Fi');
  assert.equal(describeVia(['nearby', 'wifi', 'wifi']), 'Bluetooth and Wi-Fi');
  assert.equal(describeVia(['relay']), 'via another phone');
  assert.equal(describeVia(['relay'], 1), 'via another phone');
  assert.equal(describeVia(['relay'], 3), 'via 3 phones');
  assert.equal(describeVia(['wifi'], 0), 'Wi-Fi');
});

test('people are sorted by name', () => {
  assert.deepEqual(sortPeople([{ id: '2', name: 'Zara' }, { id: '1', name: 'Ali' }]).map((p) => p.name), ['Ali', 'Zara']);
});

test('status line follows who is talking', () => {
  assert.equal(statusLine(null).tone, 'idle');
  assert.equal(statusLine({ joined: true, peers: [] }).text, 'Waiting for others to join this channel');
  assert.equal(statusLine({ joined: true, peers: [{}] }).text, 'Channel free · 1 other phone');
  assert.equal(statusLine({ joined: true, peers: [{}, {}] }).tone, 'free');
  assert.equal(statusLine({ joined: true, peers: [{}], speaker: { name: 'Ali' } }).text, 'Ali is talking');
  assert.equal(statusLine({ joined: true, talking: true, speaker: { name: 'Ali' } }).tone, 'live');
});

test('durations and times', () => {
  assert.equal(formatDuration(4400), '4 s');
  assert.equal(formatDuration(65000), '1 min 5 s');
  assert.equal(formatAgo(1000, 20000), 'just now');
  assert.equal(formatAgo(0, 5 * 60000), '5 min ago');
  assert.equal(formatAgo(0, 3 * 3600000), '3 h ago');
});
