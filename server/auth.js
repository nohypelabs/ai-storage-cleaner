// Login Google + sesi akun. Tanpa dependensi tambahan: ID token Google diverifikasi
// dengan kunci publik Google (JWKS) lewat modul crypto bawaan Node.
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');

const GOOGLE_JWKS_URL = 'https://www.googleapis.com/oauth2/v3/certs';
const GOOGLE_ISSUERS = new Set(['accounts.google.com', 'https://accounts.google.com']);
const JWKS_TTL_MS = 60 * 60 * 1000;
const SESSION_TTL_MS = 90 * 24 * 60 * 60 * 1000;
const MAX_SESSIONS_PER_USER = 10;

class AuthError extends Error {
  constructor(code, message) {
    super(message);
    this.code = code;
  }
}

function decodeSegment(segment) {
  return JSON.parse(Buffer.from(segment, 'base64url').toString('utf8'));
}

/**
 * Verifikasi ID token Google. `getKeys` mengembalikan daftar JWK; `now` dalam milidetik.
 * Melempar AuthError kalau token tidak sah.
 */
async function verifyGoogleIdToken(idToken, { clientIds, getKeys, now = Date.now() }) {
  const parts = String(idToken || '').split('.');
  if (parts.length !== 3) throw new AuthError('invalid_token', 'Malformed ID token');

  let header;
  let payload;
  try {
    header = decodeSegment(parts[0]);
    payload = decodeSegment(parts[1]);
  } catch {
    throw new AuthError('invalid_token', 'Malformed ID token');
  }

  if (header.alg !== 'RS256' || !header.kid) {
    throw new AuthError('invalid_token', 'Unsupported token algorithm');
  }

  const keys = await getKeys(header.kid);
  const jwk = keys.find(key => key.kid === header.kid);
  if (!jwk) throw new AuthError('invalid_token', 'Unknown signing key');

  const publicKey = crypto.createPublicKey({ key: jwk, format: 'jwk' });
  const signatureOk = crypto.verify(
    'RSA-SHA256',
    Buffer.from(`${parts[0]}.${parts[1]}`),
    publicKey,
    Buffer.from(parts[2], 'base64url')
  );
  if (!signatureOk) throw new AuthError('invalid_token', 'Bad token signature');

  if (!GOOGLE_ISSUERS.has(payload.iss)) throw new AuthError('invalid_token', 'Wrong issuer');
  if (!clientIds.includes(payload.aud)) throw new AuthError('invalid_token', 'Wrong audience');
  if (typeof payload.exp !== 'number' || payload.exp * 1000 <= now) {
    throw new AuthError('invalid_token', 'Token expired');
  }
  if (!payload.sub) throw new AuthError('invalid_token', 'Token has no subject');
  if (!payload.email || payload.email_verified !== true) {
    throw new AuthError('email_not_verified', 'Google account email is not verified');
  }

  return {
    sub: String(payload.sub),
    email: String(payload.email).toLowerCase(),
    name: String(payload.name || ''),
    picture: String(payload.picture || '')
  };
}

/** Ambil JWKS Google, disimpan sementara; diambil ulang kalau ada kid yang belum dikenal. */
function createGoogleKeyFetcher(fetchImpl = fetch) {
  let cache = { keys: [], fetchedAt: 0 };
  return async function getKeys(kid) {
    const fresh = Date.now() - cache.fetchedAt < JWKS_TTL_MS;
    if (fresh && cache.keys.some(key => key.kid === kid)) return cache.keys;

    const response = await fetchImpl(GOOGLE_JWKS_URL);
    if (!response.ok) throw new AuthError('auth_unavailable', 'Could not fetch Google signing keys');
    const body = await response.json();
    cache = { keys: Array.isArray(body.keys) ? body.keys : [], fetchedAt: Date.now() };
    return cache.keys;
  };
}

function hashToken(token) {
  return crypto.createHash('sha256').update(token).digest('hex');
}

/**
 * Akun dan sesi, disimpan di satu berkas JSON. Token sesi hanya disimpan sebagai hash,
 * jadi berkas yang bocor tidak bisa dipakai untuk login.
 */
function createAccountStore(file) {
  const users = new Map();
  const sessions = new Map();

  try {
    if (fs.existsSync(file)) {
      const parsed = JSON.parse(fs.readFileSync(file, 'utf8'));
      for (const [sub, user] of Object.entries(parsed.users || {})) users.set(sub, user);
      for (const [hash, session] of Object.entries(parsed.sessions || {})) sessions.set(hash, session);
    }
  } catch (error) {
    console.warn('Could not load account store:', error.message);
  }

  function persist() {
    try {
      fs.mkdirSync(path.dirname(file), { recursive: true });
      const data = {
        version: 1,
        users: Object.fromEntries(users),
        sessions: Object.fromEntries(sessions)
      };
      fs.writeFileSync(file, JSON.stringify(data, null, 2), { mode: 0o600 });
    } catch (error) {
      console.warn('Could not persist account store:', error.message);
    }
  }

  return {
    upsertUser(profile, now = Date.now()) {
      const existing = users.get(profile.sub);
      const user = {
        sub: profile.sub,
        email: profile.email,
        name: profile.name,
        picture: profile.picture,
        createdAt: existing?.createdAt || new Date(now).toISOString(),
        lastLoginAt: new Date(now).toISOString()
      };
      users.set(profile.sub, user);
      persist();
      return { user, isNew: !existing };
    },

    createSession(sub, now = Date.now()) {
      const token = crypto.randomBytes(32).toString('hex');
      sessions.set(hashToken(token), { sub, createdAt: now, expiresAt: now + SESSION_TTL_MS });

      const own = [...sessions.entries()]
        .filter(([, session]) => session.sub === sub)
        .sort((a, b) => b[1].createdAt - a[1].createdAt);
      for (const [hash] of own.slice(MAX_SESSIONS_PER_USER)) sessions.delete(hash);

      persist();
      return token;
    },

    /** User pemilik token, atau null kalau token tidak dikenal atau kedaluwarsa. */
    findUserByToken(token, now = Date.now()) {
      if (!token) return null;
      const hash = hashToken(token);
      const session = sessions.get(hash);
      if (!session) return null;
      if (session.expiresAt <= now) {
        sessions.delete(hash);
        persist();
        return null;
      }
      return users.get(session.sub) || null;
    },

    revokeSession(token) {
      if (sessions.delete(hashToken(String(token || '')))) persist();
    }
  };
}

function bearerToken(req) {
  const header = String(req.headers.authorization || '');
  const match = header.match(/^Bearer\s+([a-f0-9]{64})$/i);
  return match ? match[1] : '';
}

module.exports = {
  AuthError,
  verifyGoogleIdToken,
  createGoogleKeyFetcher,
  createAccountStore,
  bearerToken,
  SESSION_TTL_MS
};
