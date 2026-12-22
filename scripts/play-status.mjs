// Prints the releases on each Google Play track (version codes, names, status) and checks that the
// service account key works. Read-only: it opens a Play edit, reads the tracks and deletes the edit.
//
//   node scripts/play-status.mjs
//
// The key is the same file Gradle uses for `:app:publishPlayBundle`: NUVORI_PLAY_CREDENTIALS, or
// ~/.private-vault-signing/play-service-account.json. No dependencies (Node 18 or newer).

import { createSign } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';
import { homedir } from 'node:os';
import { join } from 'node:path';

const PACKAGE = 'com.application.private_vault';
const API = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PACKAGE}`;

function fail(message) {
  console.error(`error: ${message}`);
  process.exit(1);
}

const keyFile = process.env.NUVORI_PLAY_CREDENTIALS || join(homedir(), '.private-vault-signing', 'play-service-account.json');
if (!existsSync(keyFile)) fail(`no service account key at ${keyFile}. See docs/PUBLISHING.md.`);
const key = JSON.parse(readFileSync(keyFile, 'utf8'));

async function json(response, what) {
  const text = await response.text();
  const body = text ? JSON.parse(text) : {};
  if (!response.ok) fail(`${what}: HTTP ${response.status} ${body.error?.message ?? text}`);
  return body;
}

// Service account sign-in: a JWT signed with the key's RS256 private key, exchanged for a token.
const encode = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');
const now = Math.floor(Date.now() / 1000);
const unsigned = `${encode({ alg: 'RS256', typ: 'JWT' })}.${encode({
  iss: key.client_email,
  scope: 'https://www.googleapis.com/auth/androidpublisher',
  aud: key.token_uri || 'https://oauth2.googleapis.com/token',
  iat: now,
  exp: now + 600,
})}`;
const assertion = `${unsigned}.${createSign('RSA-SHA256').update(unsigned).sign(key.private_key, 'base64url')}`;
const { access_token: token } = await json(await fetch(key.token_uri || 'https://oauth2.googleapis.com/token', {
  method: 'POST',
  body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion }),
}), 'Google sign-in');
const auth = { Authorization: `Bearer ${token}` };

const edit = await json(await fetch(`${API}/edits`, { method: 'POST', headers: auth }), 'open a Play edit');
try {
  const { tracks = [] } = await json(await fetch(`${API}/edits/${edit.id}/tracks`, { headers: auth }), 'read tracks');
  for (const track of tracks) {
    const releases = (track.releases || []).map((r) => `${r.name ?? '?'} [${(r.versionCodes || []).join(', ')}] ${r.status}${r.userFraction ? ` ${r.userFraction * 100}%` : ''}`);
    console.log(`${track.track}: ${releases.length ? releases.join('; ') : 'empty'}`);
  }
} finally {
  await fetch(`${API}/edits/${edit.id}`, { method: 'DELETE', headers: auth });
}
