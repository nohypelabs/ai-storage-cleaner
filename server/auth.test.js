const test = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('crypto');
const fs = require('fs');
const os = require('os');
const path = require('path');
const { verifyGoogleIdToken, createAccountStore, bearerToken, SESSION_TTL_MS } = require('./auth');

const CLIENT_ID = 'test-client.apps.googleusercontent.com';
const NOW = 1_800_000_000_000;

const { publicKey, privateKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
const jwk = { ...publicKey.export({ format: 'jwk' }), kid: 'key-1', alg: 'RS256', use: 'sig' };
const other = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });

function b64(value) {
  return Buffer.from(JSON.stringify(value)).toString('base64url');
}

function makeToken(claims = {}, { key = privateKey, header = {} } = {}) {
  const head = b64({ alg: 'RS256', kid: 'key-1', typ: 'JWT', ...header });
  const body = b64({
    iss: 'https://accounts.google.com',
    aud: CLIENT_ID,
    sub: '1234567890',
    email: 'User@Example.com',
    email_verified: true,
    name: 'Test User',
    exp: NOW / 1000 + 600,
    ...claims
  });
  const signature = crypto.sign('RSA-SHA256', Buffer.from(`${head}.${body}`), key).toString('base64url');
  return `${head}.${body}.${signature}`;
}

const options = { clientIds: [CLIENT_ID], getKeys: async () => [jwk], now: NOW };

test('valid token returns the profile with a lowercased email', async () => {
  const profile = await verifyGoogleIdToken(makeToken(), options);
  assert.deepEqual(profile, { sub: '1234567890', email: 'user@example.com', name: 'Test User', picture: '' });
});

const rejected = {
  'wrong audience': makeToken({ aud: 'someone-else' }),
  'wrong issuer': makeToken({ iss: 'https://evil.example' }),
  'expired token': makeToken({ exp: NOW / 1000 - 1 }),
  'unverified email': makeToken({ email_verified: false }),
  'signature from another key': makeToken({}, { key: other.privateKey }),
  'unsigned alg none': makeToken({}, { header: { alg: 'none' } }),
  'unknown key id': makeToken({}, { header: { kid: 'nope' } }),
  'garbage': 'not-a-token'
};
for (const [name, token] of Object.entries(rejected)) {
  test(`rejects ${name}`, async () => {
    await assert.rejects(verifyGoogleIdToken(token, options));
  });
}

test('rejects a token whose payload was edited after signing', async () => {
  const [head, , signature] = makeToken().split('.');
  const forged = `${head}.${b64({ iss: 'https://accounts.google.com', aud: CLIENT_ID, sub: '999', email: 'a@b.c', email_verified: true, exp: NOW / 1000 + 600 })}.${signature}`;
  await assert.rejects(verifyGoogleIdToken(forged, options));
});

function tempStoreFile() {
  return path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'beresin-auth-')), 'accounts.json');
}

test('sessions resolve to their user, survive reload, and can be revoked', () => {
  const file = tempStoreFile();
  const store = createAccountStore(file);
  const { user, isNew } = store.upsertUser({ sub: 'u1', email: 'a@b.c', name: 'A', picture: '' }, NOW);
  assert.equal(isNew, true);
  const token = store.createSession(user.sub, NOW);

  assert.equal(store.findUserByToken(token, NOW).email, 'a@b.c');
  assert.equal(store.findUserByToken('f'.repeat(64), NOW), null);
  assert.ok(!fs.readFileSync(file, 'utf8').includes(token), 'raw token must not be stored');

  const reloaded = createAccountStore(file);
  assert.equal(reloaded.findUserByToken(token, NOW).sub, 'u1');
  assert.equal(reloaded.upsertUser({ sub: 'u1', email: 'a@b.c', name: 'A', picture: '' }, NOW).isNew, false);

  reloaded.revokeSession(token);
  assert.equal(reloaded.findUserByToken(token, NOW), null);
});

test('expired sessions stop working', () => {
  const store = createAccountStore(tempStoreFile());
  store.upsertUser({ sub: 'u1', email: 'a@b.c', name: 'A', picture: '' }, NOW);
  const token = store.createSession('u1', NOW);
  assert.equal(store.findUserByToken(token, NOW + SESSION_TTL_MS + 1), null);
});

test('bearerToken only accepts well-formed session tokens', () => {
  const token = 'a'.repeat(64);
  assert.equal(bearerToken({ headers: { authorization: `Bearer ${token}` } }), token);
  assert.equal(bearerToken({ headers: { authorization: 'Bearer short' } }), '');
  assert.equal(bearerToken({ headers: {} }), '');
});
