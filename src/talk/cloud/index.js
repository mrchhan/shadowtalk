// The internet side of Shadow Talk: sign-in with a ShadowFit account, teams, team channels and the
// 24-hour replay. The voice itself goes phone to phone through the native engine (CloudLink.java);
// this module only gives the engine the settings it needs for a channel (liveSettings).
//
// Every server option implements the same small interface, so the server can change without
// touching the screens:
//
//   ready                         true when internet mode is set up in this build
//   getUser()                     { id, email } or null
//   onAuthChange(cb)              cb(user|null) on sign-in and sign-out; returns an unsubscribe function
//   signIn(email, password)       with the ShadowFit email and password
//   signOut()
//   listTeams()                   [{ id, name, role, myName }]
//   createTeam(name, myName)      you become the owner; returns the team
//   joinTeam(inviteCode, myName)  returns the team
//   leaveTeam(teamId)
//   teamDetails(teamId)           { team, channels: [{ id, name, offlineCode }], members: [{ userId, name, role }], inviteCode }
//                                 (inviteCode only for owners and managers)
//   createChannel(teamId, name)   returns the channel
//   deleteChannel(channelId)
//   removeMember(teamId, userId)
//   newInviteCode(teamId)         the old code stops working; returns the new one
//   liveSettings(team, channel)   the `cloud` object for ShadowTalk.join (kind, channel id, sign-in token...)
//   token()                       a fresh sign-in token for ShadowTalk.setToken
//   listReplay(channelId)         [{ id, name, startedAt, durationMs }] from the last 24 hours
//   replayUrl(clip)               (async) an address the screen can play, valid for a short while
import { previewCloud } from './preview.js';

function pick() {
  // No server is wired in yet (see README, "Internet mode"). The browser preview (npm run dev)
  // uses a pretend server so the team screens can be clicked through.
  if (import.meta.env && import.meta.env.DEV) return previewCloud();
  return null;
}

/** The internet side, or null when this build has no server set up (then only channel codes work). */
export const cloud = pick();
