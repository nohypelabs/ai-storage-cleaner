require('dotenv').config();
const express = require('express');
const cors = require('cors');
const fs = require('fs');
const os = require('os');
const path = require('path');
const crypto = require('crypto');
const { spawn } = require('child_process');
const auth = require('./auth');

const app = express();
const PORT = process.env.PORT || 3000;

// Middleware
app.use(cors());
app.use(express.json());

// API Keys from environment (never expose to client)
const API_KEYS = {
  openai: process.env.OPENAI_API_KEY || '',
  claude: process.env.CLAUDE_API_KEY || '',
  deepseek: process.env.DEEPSEEK_API_KEY || '',
};

// MiMo configuration (OpenAI format)
const MIMO_CONFIG = {
  baseUrl: process.env.MIMO_BASE_URL || '',
  model: process.env.MIMO_MODEL || 'MiMo-2.5-Pro',
};

// DeepSeek configuration (OpenAI format)
const DEEPSEEK_CONFIG = {
  baseUrl: process.env.DEEPSEEK_BASE_URL || 'https://api.deepseek.com',
  model: process.env.DEEPSEEK_MODEL || 'deepseek-flash',
};

// Claude lewat CLI Claude Code yang login di mesin ini (langganan, tanpa API key).
// Hanya untuk pemakaian pribadi di mesin sendiri.
const CLAUDE_CLI_CONFIG = {
  enabled: process.env.CLAUDE_CLI_ENABLED === 'true',
  bin: process.env.CLAUDE_CLI_BIN || 'claude',
  model: process.env.CLAUDE_CLI_MODEL || 'sonnet',
  timeoutMs: Number(process.env.CLAUDE_CLI_TIMEOUT_MS || 120_000),
};

// Default provider, plus optional fallback when the default one errors
const DEFAULT_PROVIDER = process.env.DEFAULT_PROVIDER || 'openai';
const FALLBACK_PROVIDER = process.env.FALLBACK_PROVIDER || '';
const FREE_DAILY_QUOTA = Number(process.env.FREE_DAILY_QUOTA || 20);
const PREMIUM_DAILY_QUOTA = Number(process.env.PREMIUM_DAILY_QUOTA || 1000);
const RATE_LIMIT_WINDOW_MS = Number(process.env.RATE_LIMIT_WINDOW_MS || 60_000);
const RATE_LIMIT_MAX = Number(process.env.RATE_LIMIT_MAX || 30);
const DATA_DIR = process.env.BERESIN_DATA_DIR || path.join(__dirname, '.data');
const QUOTA_FILE = path.join(DATA_DIR, 'quota.json');
const PREMIUM_TOKENS = new Set(
  (process.env.PREMIUM_TOKENS || process.env.DEV_PREMIUM_TOKENS || '')
    .split(',')
    .map(token => token.trim())
    .filter(Boolean)
);

// Login Google: client ID OAuth (tipe Web) yang jadi audience ID token dari app
const GOOGLE_CLIENT_IDS = (process.env.GOOGLE_CLIENT_ID || '')
  .split(',')
  .map(id => id.trim())
  .filter(Boolean);
// Akun Google yang otomatis premium (email, pisah koma)
const PREMIUM_EMAILS = new Set(
  (process.env.PREMIUM_EMAILS || '')
    .split(',')
    .map(email => email.trim().toLowerCase())
    .filter(Boolean)
);
const accounts = auth.createAccountStore(path.join(DATA_DIR, 'accounts.json'));
const getGoogleKeys = auth.createGoogleKeyFetcher();

const quotaStore = new Map();
const rateStore = new Map();

function loadQuotaStore() {
  try {
    if (!fs.existsSync(QUOTA_FILE)) return;

    const parsed = JSON.parse(fs.readFileSync(QUOTA_FILE, 'utf8'));
    const records = parsed.records || {};
    for (const [installId, record] of Object.entries(records)) {
      quotaStore.set(installId, {
        day: record.day,
        used: Number(record.used || 0),
        total: Number(record.total || FREE_DAILY_QUOTA),
        isPremium: Boolean(record.isPremium),
        chargedTurns: new Set(Array.isArray(record.chargedTurns) ? record.chargedTurns : [])
      });
    }
  } catch (error) {
    console.warn('Could not load quota store:', error.message);
  }
}

function persistQuotaStore() {
  try {
    fs.mkdirSync(DATA_DIR, { recursive: true });
    const records = {};
    for (const [installId, record] of quotaStore.entries()) {
      records[installId] = {
        day: record.day,
        used: record.used,
        total: record.total,
        isPremium: record.isPremium,
        chargedTurns: Array.from(record.chargedTurns).slice(-500)
      };
    }

    fs.writeFileSync(QUOTA_FILE, JSON.stringify({ version: 1, records }, null, 2));
  } catch (error) {
    console.warn('Could not persist quota store:', error.message);
  }
}

function getTodayKey() {
  return new Date().toISOString().slice(0, 10);
}

function getResetAt() {
  const reset = new Date();
  reset.setUTCHours(24, 0, 0, 0);
  return reset.toISOString();
}

function clientIp(req) {
  return req.headers['x-forwarded-for']?.split(',')[0]?.trim() || req.socket.remoteAddress || 'unknown';
}

function rateLimit(req, res, next) {
  const key = clientIp(req);
  const now = Date.now();
  const bucket = rateStore.get(key) || { count: 0, resetAt: now + RATE_LIMIT_WINDOW_MS };

  if (now > bucket.resetAt) {
    bucket.count = 0;
    bucket.resetAt = now + RATE_LIMIT_WINDOW_MS;
  }

  bucket.count += 1;
  rateStore.set(key, bucket);

  if (bucket.count > RATE_LIMIT_MAX) {
    return res.status(429).json({
      error: 'rate_limited',
      message: 'Too many requests. Try again shortly.',
      retryAfterMs: Math.max(0, bucket.resetAt - now)
    });
  }

  next();
}

function requireInstall(req, res, next) {
  const installId = String(req.headers['x-beresin-install-id'] || '').trim();
  if (!/^[a-f0-9-]{16,64}$/i.test(installId)) {
    return res.status(401).json({
      error: 'missing_install_id',
      message: 'Beresin install id is required'
    });
  }

  // Kalau app mengirim sesi akun, sesi itu harus sah; kuota lalu dihitung per akun, bukan per install
  if (req.headers.authorization) {
    const user = accounts.findUserByToken(auth.bearerToken(req));
    if (!user) {
      return res.status(401).json({
        error: 'invalid_session',
        message: 'Session expired or invalid. Sign in again.'
      });
    }
    req.user = user;
  }

  req.installId = installId;
  req.quotaKey = req.user ? `user:${req.user.sub}` : installId;
  req.turnId = String(req.headers['x-beresin-turn-id'] || '').trim() || `turn-${Date.now()}`;
  req.isPremium = isPremiumRequest(req);
  next();
}

function isPremiumRequest(req) {
  if (req.user && PREMIUM_EMAILS.has(req.user.email)) return true;

  const token = String(req.headers['x-beresin-premium-token'] || '').trim();
  if (!token) return false;
  if (PREMIUM_TOKENS.has(token)) return true;

  // Production hook: verify Google Play purchase tokens server-side here.
  // Do not trust the app to grant premium locally.
  return false;
}

function getQuotaRecord(installId, isPremium) {
  const today = getTodayKey();
  const existing = quotaStore.get(installId);
  const total = isPremium ? PREMIUM_DAILY_QUOTA : FREE_DAILY_QUOTA;

  if (!existing || existing.day !== today || existing.isPremium !== isPremium) {
    const created = {
      day: today,
      used: 0,
      total,
      isPremium,
      chargedTurns: new Set()
    };
    quotaStore.set(installId, created);
    persistQuotaStore();
    return created;
  }

  if (existing.total !== total || existing.isPremium !== isPremium) {
    existing.total = total;
    existing.isPremium = isPremium;
    persistQuotaStore();
  }
  return existing;
}

function consumeQuota(req, res, next) {
  const record = getQuotaRecord(req.quotaKey, req.isPremium);

  if (!record.chargedTurns.has(req.turnId)) {
    if (record.used >= record.total) {
      return res.status(402).json({
        error: 'quota_exceeded',
        message: 'Daily quota exceeded',
        quota: buildQuota(record)
      });
    }

    record.used += 1;
    record.chargedTurns.add(req.turnId);
    persistQuotaStore();
  }

  req.quota = record;
  next();
}

function buildQuota(record) {
  return {
    remaining: Math.max(0, record.total - record.used),
    total: record.total,
    isPremium: record.isPremium,
    resetAt: getResetAt()
  };
}

loadQuotaStore();

function publicUser(user) {
  return { email: user.email, name: user.name, picture: user.picture };
}

/**
 * Login / daftar dengan Google. App mengirim ID token dari Google Sign-In;
 * akun dibuat otomatis saat login pertama.
 */
app.post('/api/auth/google', rateLimit, requireInstall, async (req, res) => {
  if (GOOGLE_CLIENT_IDS.length === 0) {
    return res.status(503).json({
      error: 'auth_not_configured',
      message: 'Google sign-in is not configured on this server'
    });
  }

  try {
    const profile = await auth.verifyGoogleIdToken(req.body?.idToken, {
      clientIds: GOOGLE_CLIENT_IDS,
      getKeys: getGoogleKeys
    });
    const { user, isNew } = accounts.upsertUser(profile);
    const token = accounts.createSession(user.sub);
    const isPremium = PREMIUM_EMAILS.has(user.email) || isPremiumRequest(req);

    console.log(`${new Date().toISOString()} [auth] ${isNew ? 'signup' : 'login'} sub=${user.sub}`);
    res.json({
      token,
      isNew,
      user: publicUser(user),
      quota: buildQuota(getQuotaRecord(`user:${user.sub}`, isPremium))
    });
  } catch (error) {
    if (error instanceof auth.AuthError) {
      const status = error.code === 'auth_unavailable' ? 503 : 401;
      return res.status(status).json({ error: error.code, message: error.message });
    }
    console.error('[auth] Google sign-in failed:', error.message);
    res.status(500).json({ error: 'auth_failed', message: 'Sign-in failed' });
  }
});

/** Profil dan kuota akun yang sedang login. */
app.get('/api/auth/me', rateLimit, requireInstall, (req, res) => {
  if (!req.user) {
    return res.status(401).json({ error: 'not_signed_in', message: 'Not signed in' });
  }
  res.json({
    user: publicUser(req.user),
    quota: buildQuota(getQuotaRecord(req.quotaKey, req.isPremium))
  });
});

app.post('/api/auth/logout', rateLimit, (req, res) => {
  accounts.revokeSession(auth.bearerToken(req));
  res.json({ ok: true });
});

/**
 * Health check endpoint
 */
app.get('/health', (req, res) => {
  res.json({ status: 'ok', timestamp: new Date().toISOString() });
});

/**
 * Get available providers (without exposing keys)
 */
app.get('/api/providers', (req, res) => {
  const providers = [];

  if (API_KEYS.openai) {
    providers.push({
      id: 'openai',
      name: MIMO_CONFIG.baseUrl ? 'Xiaomi MiMo 2.5 Pro' : 'OpenAI',
      model: MIMO_CONFIG.model || 'gpt-4o'
    });
  }
  if (API_KEYS.claude) {
    providers.push({
      id: 'claude',
      name: 'Claude',
      model: 'claude-sonnet-4-20250514'
    });
  }
  if (API_KEYS.deepseek) {
    providers.push({
      id: 'deepseek',
      name: 'DeepSeek',
      model: DEEPSEEK_CONFIG.model
    });
  }
  if (CLAUDE_CLI_CONFIG.enabled) {
    providers.push({
      id: 'claude-cli',
      name: 'Claude (CLI)',
      model: CLAUDE_CLI_CONFIG.model
    });
  }

  res.json({
    providers,
    default: DEFAULT_PROVIDER
  });
});

/**
 * OpenAI-compatible endpoint (for direct app calls)
 */
app.post('/v1/chat/completions', rateLimit, requireInstall, consumeQuota, async (req, res) => {
  try {
    const { messages, tools, max_tokens = 4096 } = req.body;

    const apiKey = API_KEYS.openai;
    if (!apiKey) {
      return res.status(400).json({ error: 'MiMo API key not configured' });
    }

    const baseUrl = MIMO_CONFIG.baseUrl || 'https://api.openai.com/v1';
    const model = MIMO_CONFIG.model || 'gpt-4o';

    const body = {
      model,
      max_tokens,
      temperature: 0.3,
      messages
    };

    if (tools && tools.length > 0) {
      body.tools = tools;
      body.tool_choice = 'auto';
    }

    console.log(`[v1] Calling ${model} at ${baseUrl}/chat/completions`);

    const response = await fetch(`${baseUrl}/chat/completions`, {
      method: 'POST',
      headers: {
        'Authorization': `Bearer ${apiKey}`,
        'Content-Type': 'application/json'
      },
      body: JSON.stringify(body)
    });

    if (!response.ok) {
      const error = await response.text();
      throw new Error(`API error: ${response.status} - ${error}`);
    }

    const data = await response.json();
    res.setHeader('X-Beresin-Quota-Remaining', buildQuota(req.quota).remaining);
    res.json(data); // Pass through directly (already OpenAI format)

  } catch (error) {
    console.error('[v1] Chat error:', error.message);
    res.status(500).json({ error: error.message });
  }
});

/**
 * Chat completion endpoint (proxies to AI providers)
 */
// Satu baris per kejadian, dengan jam, supaya permintaan lambat bisa dicocokkan dengan log app
function logChat(id, event, fields = {}) {
  const extra = Object.entries(fields).map(([k, v]) => `${k}=${v}`).join(' ');
  console.log(`${new Date().toISOString()} [chat ${id}] ${event} ${extra}`.trimEnd());
}

let chatSeq = 0;

app.post('/api/chat', rateLimit, requireInstall, consumeQuota, async (req, res) => {
  const chatId = ++chatSeq;
  const startedAt = Date.now();
  let providerMs = 0;
  // Klien memutus sambungan sebelum jawaban terkirim = masalah di jalur HP <-> server
  res.on('close', () => {
    if (!res.writableFinished) {
      logChat(chatId, 'client_disconnected', { after_ms: Date.now() - startedAt });
    }
  });

  try {
    const { provider, messages, tools, systemPrompt, maxTokens = 4096 } = req.body;
    logChat(chatId, 'start', {
      messages: Array.isArray(messages) ? messages.length : 0,
      prompt_chars: (systemPrompt || '').length,
    });

    let selectedProvider = provider || DEFAULT_PROVIDER;
    if (!provider && !isProviderConfigured(selectedProvider) && isProviderConfigured(FALLBACK_PROVIDER)) {
      selectedProvider = FALLBACK_PROVIDER;
    }

    if (!(selectedProvider in PROVIDER_CALLS)) {
      return res.status(400).json({ error: `Unknown provider: ${selectedProvider}` });
    }
    if (!isProviderConfigured(selectedProvider)) {
      return res.status(400).json({
        error: `Provider '${selectedProvider}' not configured on server`
      });
    }

    let response;
    let usedProvider = selectedProvider;

    const providerStartedAt = Date.now();
    try {
      response = await callProvider(selectedProvider, messages, tools, systemPrompt, maxTokens);
    } catch (error) {
      logChat(chatId, 'provider_failed', {
        provider: selectedProvider,
        ms: Date.now() - providerStartedAt,
        error: JSON.stringify(error.message),
      });
      const fallback = FALLBACK_PROVIDER;
      if (!fallback || fallback === selectedProvider || !isProviderConfigured(fallback)) {
        throw error;
      }
      console.warn(`Provider '${selectedProvider}' failed (${error.message}), falling back to '${fallback}'`);
      usedProvider = fallback;
      response = await callProvider(fallback, messages, tools, systemPrompt, maxTokens);
    }

    providerMs = Date.now() - providerStartedAt;

    res.json({
      ...response,
      provider: usedProvider,
      quota: buildQuota(req.quota)
    });
    logChat(chatId, 'done', {
      provider: usedProvider,
      provider_ms: providerMs,
      total_ms: Date.now() - startedAt,
      tool_calls: (response.toolCalls || []).length,
      text_chars: (response.text || '').length,
    });

  } catch (error) {
    logChat(chatId, 'error', { total_ms: Date.now() - startedAt, error: JSON.stringify(error.message) });
    console.error('Chat error:', error.message);
    res.status(500).json({ error: error.message });
  }
});

const PROVIDER_CALLS = {
  openai: (...args) => callOpenAI(API_KEYS.openai, ...args),
  claude: (...args) => callClaude(API_KEYS.claude, ...args),
  deepseek: (...args) => callDeepSeek(API_KEYS.deepseek, ...args),
  'claude-cli': (...args) => callClaudeCli(...args),
};

function isProviderConfigured(provider) {
  if (!provider) return false;
  if (provider === 'claude-cli') return CLAUDE_CLI_CONFIG.enabled;
  return Boolean(API_KEYS[provider]);
}

function callProvider(provider, messages, tools, systemPrompt, maxTokens) {
  return PROVIDER_CALLS[provider](messages, tools, systemPrompt, maxTokens);
}

/**
 * Convert the app's unified messages (toolCalls / toolCallId) to OpenAI format.
 */
function toOpenAIMessages(messages) {
  return messages.map(msg => {
    if (msg.role === 'tool') {
      return { role: 'tool', tool_call_id: msg.toolCallId, content: msg.content || '' };
    }
    if (msg.role === 'assistant' && Array.isArray(msg.toolCalls) && msg.toolCalls.length > 0) {
      return {
        role: 'assistant',
        content: msg.content || '',
        tool_calls: msg.toolCalls.map(call => ({
          id: call.id,
          type: 'function',
          function: {
            name: call.name,
            arguments: JSON.stringify(call.arguments || {})
          }
        }))
      };
    }
    return { role: msg.role, content: msg.content || '' };
  });
}

/**
 * Call OpenAI-compatible API (OpenAI, MiMo, etc.)
 */
async function callOpenAI(apiKey, messages, tools, systemPrompt, maxTokens) {
  // Use MiMo config if baseUrl is set, otherwise use OpenAI
  const baseUrl = MIMO_CONFIG.baseUrl || 'https://api.openai.com/v1';
  const model = MIMO_CONFIG.baseUrl ? MIMO_CONFIG.model : 'gpt-4o';

  const body = {
    model: model,
    max_tokens: maxTokens,
    temperature: 0.3,
    messages: []
  };

  // Add system prompt
  if (systemPrompt) {
    body.messages.push({ role: 'system', content: systemPrompt });
  }

  // Add conversation messages
  body.messages.push(...toOpenAIMessages(messages));

  // Add tools if provided
  if (tools && tools.length > 0) {
    body.tools = tools.map(tool => ({
      type: 'function',
      function: {
        name: tool.name,
        description: tool.description,
        parameters: tool.parameters
      }
    }));
    body.tool_choice = 'auto';
  }

  console.log(`Calling ${model} at ${baseUrl}/chat/completions`);

  const response = await fetch(`${baseUrl}/chat/completions`, {
    method: 'POST',
    headers: {
      'Authorization': `Bearer ${apiKey}`,
      'Content-Type': 'application/json'
    },
    body: JSON.stringify(body)
  });

  if (!response.ok) {
    const error = await response.text();
    throw new Error(`API error: ${response.status} - ${error}`);
  }

  const data = await response.json();
  return parseOpenAIResponse(data);
}

/**
 * Call Claude API
 */
async function callClaude(apiKey, messages, tools, systemPrompt, maxTokens) {
  const body = {
    model: 'claude-sonnet-4-20250514',
    max_tokens: maxTokens,
    messages: []
  };

  // Add system prompt
  if (systemPrompt) {
    body.system = systemPrompt;
  }

  // Convert messages to Claude format
  for (const msg of messages) {
    if (msg.role === 'tool') {
      // Tool result message
      body.messages.push({
        role: 'user',
        content: [{
          type: 'tool_result',
          tool_use_id: msg.toolCallId,
          content: msg.content
        }]
      });
    } else if (msg.role === 'assistant' && msg.toolCalls) {
      // Assistant message with tool calls
      const content = [];
      if (msg.content) {
        content.push({ type: 'text', text: msg.content });
      }
      for (const call of msg.toolCalls) {
        content.push({
          type: 'tool_use',
          id: call.id,
          name: call.name,
          input: call.arguments
        });
      }
      body.messages.push({ role: 'assistant', content });
    } else {
      body.messages.push({ role: msg.role, content: msg.content });
    }
  }

  // Add tools if provided
  if (tools && tools.length > 0) {
    body.tools = tools.map(tool => ({
      name: tool.name,
      description: tool.description,
      input_schema: tool.parameters
    }));
  }

  const response = await fetch('https://api.anthropic.com/v1/messages', {
    method: 'POST',
    headers: {
      'x-api-key': apiKey,
      'anthropic-version': '2023-06-01',
      'Content-Type': 'application/json'
    },
    body: JSON.stringify(body)
  });

  if (!response.ok) {
    const error = await response.text();
    throw new Error(`Claude API error: ${response.status} - ${error}`);
  }

  const data = await response.json();
  return parseClaudeResponse(data);
}

/**
 * Call DeepSeek API (OpenAI-compatible)
 */
async function callDeepSeek(apiKey, messages, tools, systemPrompt, maxTokens) {
  const body = {
    model: DEEPSEEK_CONFIG.model,
    max_tokens: maxTokens,
    temperature: 0.3,
    messages: []
  };

  if (systemPrompt) {
    body.messages.push({ role: 'system', content: systemPrompt });
  }

  body.messages.push(...toOpenAIMessages(messages));

  if (tools && tools.length > 0) {
    body.tools = tools.map(tool => ({
      type: 'function',
      function: {
        name: tool.name,
        description: tool.description,
        parameters: tool.parameters
      }
    }));
    body.tool_choice = 'auto';
  }

  const response = await fetch(`${DEEPSEEK_CONFIG.baseUrl}/chat/completions`, {
    method: 'POST',
    headers: {
      'Authorization': `Bearer ${apiKey}`,
      'Content-Type': 'application/json'
    },
    body: JSON.stringify(body)
  });

  if (!response.ok) {
    const error = await response.text();
    throw new Error(`DeepSeek API error: ${response.status} - ${error}`);
  }

  const data = await response.json();
  return parseOpenAIResponse(data); // Same format as OpenAI
}

/**
 * Call Claude through the locally logged-in Claude Code CLI (no API key).
 * The CLI gets no tools of its own: it only answers with JSON saying which of
 * the app's tools to call, and the app runs them on the phone.
 */
async function callClaudeCli(messages, tools, systemPrompt) {
  const toolList = (tools || []).map(tool =>
    `- ${tool.name}: ${tool.description}\n  parameters (JSON Schema): ${JSON.stringify(tool.parameters)}`
  ).join('\n');

  const system = [
    systemPrompt || '',
    'TOOL PROTOCOL:',
    'You cannot touch the device yourself. Reply with a JSON object {"text", "toolCalls"}.',
    'To use tools, list them in toolCalls as {"name", "arguments"}; their results come back in the next turn as TOOL_RESULT.',
    'When you are done, or need to ask the user something, return an empty toolCalls array and put the message in text.',
    'Only these tools exist:',
    toolList || '(none)'
  ].join('\n');

  const transcript = messages.map(msg => {
    if (msg.role === 'tool') {
      return `TOOL_RESULT (${msg.toolCallId}):\n${msg.content || ''}`;
    }
    if (msg.role === 'assistant') {
      const calls = (msg.toolCalls || [])
        .map(call => `TOOL_CALL (${call.id}): ${call.name} ${JSON.stringify(call.arguments || {})}`)
        .join('\n');
      return `ASSISTANT:\n${[msg.content, calls].filter(Boolean).join('\n')}`;
    }
    return `USER:\n${msg.content || ''}`;
  }).join('\n\n');

  const schema = {
    type: 'object',
    properties: {
      text: { type: 'string' },
      toolCalls: {
        type: 'array',
        items: {
          type: 'object',
          properties: {
            name: { type: 'string' },
            arguments: { type: 'object' }
          },
          required: ['name', 'arguments']
        }
      }
    },
    required: ['text', 'toolCalls']
  };

  const stdout = await runClaudeCli([
    '-p',
    '--model', CLAUDE_CLI_CONFIG.model,
    '--output-format', 'json',
    '--json-schema', JSON.stringify(schema),
    '--system-prompt', system,
    '--tools', '',
    '--strict-mcp-config',
    '--no-session-persistence',
    '--setting-sources', ''
  ], transcript);

  let data;
  try {
    data = JSON.parse(stdout);
  } catch {
    throw new Error(`Claude CLI returned non-JSON output: ${stdout.slice(0, 200)}`);
  }
  if (data.is_error || !data.structured_output) {
    throw new Error(`Claude CLI error: ${String(data.result || data.subtype || 'no structured output').slice(0, 300)}`);
  }

  const output = data.structured_output;
  return {
    text: output.text || '',
    toolCalls: (output.toolCalls || []).map(call => ({
      id: `call_${crypto.randomUUID()}`,
      name: call.name,
      arguments: call.arguments || {}
    })),
    usage: data.usage ? {
      inputTokens: data.usage.input_tokens || 0,
      outputTokens: data.usage.output_tokens || 0,
      totalTokens: (data.usage.input_tokens || 0) + (data.usage.output_tokens || 0)
    } : null
  };
}

function runClaudeCli(args, input) {
  return new Promise((resolve, reject) => {
    // Run outside the repo so no project CLAUDE.md or settings leak into the answer.
    const child = spawn(CLAUDE_CLI_CONFIG.bin, args, { cwd: os.tmpdir() });
    let stdout = '';
    let stderr = '';

    const timer = setTimeout(() => {
      child.kill('SIGKILL');
      reject(new Error('Claude CLI timed out'));
    }, CLAUDE_CLI_CONFIG.timeoutMs);

    child.stdout.on('data', chunk => { stdout += chunk; });
    child.stderr.on('data', chunk => { stderr += chunk; });
    child.on('error', error => {
      clearTimeout(timer);
      reject(new Error(`Claude CLI could not start: ${error.message}`));
    });
    child.on('close', code => {
      clearTimeout(timer);
      if (code !== 0 && !stdout) {
        return reject(new Error(`Claude CLI exited with ${code}: ${stderr.slice(0, 300)}`));
      }
      resolve(stdout);
    });

    child.stdin.end(input);
  });
}

/**
 * Parse OpenAI response to unified format
 * Supports MiMo reasoning_content field
 */
function parseOpenAIResponse(data) {
  const choice = data.choices?.[0];
  if (!choice) {
    return { text: 'No response', toolCalls: [] };
  }

  const message = choice.message;
  const toolCalls = [];

  if (message.tool_calls) {
    for (const call of message.tool_calls) {
      toolCalls.push({
        id: call.id,
        name: call.function.name,
        arguments: JSON.parse(call.function.arguments || '{}')
      });
    }
  }

  // MiMo has reasoning_content field
  const text = message.content || message.reasoning_content || '';

  return {
    text,
    toolCalls,
    usage: data.usage ? {
      inputTokens: data.usage.prompt_tokens,
      outputTokens: data.usage.completion_tokens,
      totalTokens: data.usage.total_tokens
    } : null
  };
}

/**
 * Parse Claude response to unified format
 */
function parseClaudeResponse(data) {
  let text = '';
  const toolCalls = [];

  for (const block of data.content || []) {
    if (block.type === 'text') {
      text += block.text;
    } else if (block.type === 'tool_use') {
      toolCalls.push({
        id: block.id,
        name: block.name,
        arguments: block.input
      });
    }
  }

  return {
    text,
    toolCalls,
    usage: data.usage ? {
      inputTokens: data.usage.input_tokens,
      outputTokens: data.usage.output_tokens,
      totalTokens: data.usage.input_tokens + data.usage.output_tokens
    } : null
  };
}

// Start server
app.listen(PORT, () => {
  console.log(`🚀 Beresin Server running on http://localhost:${PORT}`);
  console.log(`📋 Health check: http://localhost:${PORT}/health`);
  console.log(`🤖 Chat endpoint: POST http://localhost:${PORT}/api/chat`);

  // Show MiMo config
  if (MIMO_CONFIG.baseUrl) {
    console.log(`\n🤖 Xiaomi MiMo 2.5 Pro Configuration:`);
    console.log(`   Base URL: ${MIMO_CONFIG.baseUrl}`);
    console.log(`   Model: ${MIMO_CONFIG.model}`);
    console.log(`   Format: OpenAI Compatible`);
  }

  // Show configured providers
  const configured = [];
  if (API_KEYS.openai) configured.push(MIMO_CONFIG.baseUrl ? 'MiMo' : 'OpenAI');
  if (API_KEYS.claude) configured.push('Claude');
  if (API_KEYS.deepseek) configured.push(`DeepSeek (${DEEPSEEK_CONFIG.model})`);
  if (CLAUDE_CLI_CONFIG.enabled) configured.push(`Claude CLI (${CLAUDE_CLI_CONFIG.model})`);

  if (configured.length > 0) {
    console.log(`\n✅ Configured providers: ${configured.join(', ')}`);
    console.log(`   Default: ${DEFAULT_PROVIDER}${FALLBACK_PROVIDER ? `, fallback: ${FALLBACK_PROVIDER}` : ''}`);
  } else {
    console.log(`\n⚠️  No API keys configured. Add to .env file.`);
  }
});
