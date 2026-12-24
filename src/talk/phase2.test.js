import { test } from 'node:test';
import assert from 'node:assert/strict';
import { parseQr, channelQrText, teamQrText, canManage, normalizeTitle, isValidTitle, internetText, recentReplay, describeVia } from './state.js';

test('channel and team QR codes round trip', () => {
  assert.deepEqual(parseQr(channelQrText('home-42')), { kind: 'channel', code: 'HOME42' });
  assert.deepEqual(parseQr(teamQrText('k7rm3qxp')), { kind: 'team', code: 'K7RM3QXP' });
});

test('a bare code in a QR counts as a channel code; junk is ignored', () => {
  assert.deepEqual(parseQr(' home42 '), { kind: 'channel', code: 'HOME42' });
  assert.equal(parseQr('https://example.com/?a=1'), null);
  assert.equal(parseQr('shadowtalk:team:abc'), null); // too short for an invite
  assert.equal(parseQr('shadowtalk:channel:ab'), null);
  assert.equal(parseQr(''), null);
  assert.equal(parseQr(null), null);
});

test('only owners and managers manage a team', () => {
  assert.equal(canManage('owner'), true);
  assert.equal(canManage('manager'), true);
  assert.equal(canManage('member'), false);
  assert.equal(canManage(undefined), false);
});

test('team and channel names are tidied', () => {
  assert.equal(normalizeTitle('  Block   A  maintenance '), 'Block A maintenance');
  assert.equal(isValidTitle(' x '), false);
  assert.equal(normalizeTitle('a'.repeat(60)).length, 40);
});

test('internet chip only on team channels', () => {
  assert.equal(internetText({ internet: false }), '');
  assert.equal(internetText({ internet: true, transports: { internet: 'on' } }), 'Internet: on');
  assert.equal(internetText({ internet: true, transports: {} }), 'Internet: connecting');
  assert.match(internetText({ internet: true, transports: { internet: 'offline' } }), /nearby only/);
});

test('people heard over the internet say so', () => {
  assert.equal(describeVia(['internet']), 'Internet');
  assert.equal(describeVia(['nearby', 'internet']), 'Bluetooth and Internet');
});

test('replay keeps the last 24 hours, newest first', () => {
  const now = 1_000_000_000_000;
  const h = 3600_000;
  const out = recentReplay([{ id: 'a', startedAt: now - 25 * h }, { id: 'b', startedAt: now - h }, { id: 'c', startedAt: now - 2 * h }, null], now);
  assert.deepEqual(out.map((c) => c.id), ['b', 'c']);
});
