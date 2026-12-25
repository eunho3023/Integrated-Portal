// 새 공지나 일정을 올린 뒤 웹과 앱이 부르면, 앱을 쓰는 사람들에게 휴대폰 알림을 보냅니다.
// Cloudflare Pages Functions 가 /api/notify 로 실행합니다. 비밀 값 FCM_KEY(서비스 계정 JSON)는 Cloudflare 에만 등록합니다.
// 자료는 부른 사람의 로그인 토큰으로 읽으므로, 토큰 검사와 권한은 database.rules.json 이 맡습니다.
const DB = 'https://integrated-portal-ea306-default-rtdb.firebaseio.com', DAY = 864e5;
const TOPICS = 'https://fcm.googleapis.com/v1/projects/integrated-portal-ea306/messages:send';
const reply = (status, body) => Response.json(body, { status, headers: { 'cache-control': 'no-store' } });
const b64url = (bytes) => btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const encode = (o) => b64url(new TextEncoder().encode(JSON.stringify(o)));

/** 알림을 받는 묶음의 이름. 앱의 topic(Push.kt)과 같습니다. */
async function topicOf(prefix, schoolId, scope) {
  const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(`${schoolId}/${scope}`));
  return prefix + [...new Uint8Array(hash)].slice(0, 16).map((b) => b.toString(16).padStart(2, '0')).join('');
}

let cached = { token: '', until: 0 };
async function accessToken(key) {
  const now = Math.floor(Date.now() / 1000);
  if (cached.until > now) return cached.token;
  const der = Uint8Array.from(atob(key.private_key.replace(/-----[^-]+-----|\s/g, '')), (c) => c.charCodeAt(0)), rsa = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' };
  const claim = `${encode({ alg: 'RS256', typ: 'JWT' })}.${encode({ iss: key.client_email, scope: 'https://www.googleapis.com/auth/firebase.messaging', aud: key.token_uri, iat: now, exp: now + 3600 })}`;
  const sign = await crypto.subtle.sign(rsa.name, await crypto.subtle.importKey('pkcs8', der, rsa, false, ['sign']), new TextEncoder().encode(claim));
  const res = await fetch(key.token_uri, { method: 'POST', body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: `${claim}.${b64url(sign)}` }) });
  if (!res.ok) throw new Error(`token ${res.status}`);
  const { access_token: token, expires_in: life } = await res.json();
  cached = { token, until: now + life - 300 };
  return token;
}

export async function onRequestPost({ request, env }) {
  if (!env.FCM_KEY) return reply(503, { error: 'not configured' });
  const idToken = /^Bearer ([\w.-]{20,4096})$/.exec(request.headers.get('authorization') || '')?.[1];
  const { kind, key, id } = await request.json().catch(() => null) ?? {};
  if (!idToken) return reply(401, { error: 'login' });
  if (!['notice', 'schedule'].includes(kind) || !/^\d{13}$/.test(id) || Math.abs(Date.now() - Number(id)) > DAY) return reply(400, { error: 'bad request' });
  if (kind === 'schedule' && key !== 'all' && !/^[1-6]학년-\d{1,2}반$/.test(key)) return reply(400, { error: 'bad request' });

  const db = (path, init) => fetch(`${env.DB_URL || DB}/${path.map(encodeURIComponent).join('/')}.json?${new URLSearchParams({ auth: idToken, ...(env.DB_NS && { ns: env.DB_NS }) })}`, init);
  const read = async (path) => { const r = await db(path); return r.ok ? r.json() : null; };
  let uid;
  try { uid = JSON.parse(atob(idToken.split('.')[1].replace(/-/g, '+').replace(/_/g, '/'))).user_id; } catch { /* 아래에서 거절합니다. */ }
  if (typeof uid !== 'string' || !/^[\w-]{1,128}$/.test(uid)) return reply(401, { error: 'login' });

  // 가짜 토큰이면 여기서 서버가 거절합니다.
  const me = await read(['users', uid]);
  if (!me?.schoolId) return reply(403, { error: 'member' });
  const may = me.role === 'teacher' || (kind === 'schedule' && (me.role === 'staff' || (me.role === 'leader' && key === `${me.grade}학년-${me.classNum}반`)));
  if (!may) return reply(403, { error: 'role' });
  const item = await read(kind === 'notice' ? ['notices', me.schoolId, id] : ['schedules', me.schoolId, key, id]);
  if (!item) return reply(404, { error: 'no item' });

  try {
    const token = await accessToken(JSON.parse(env.FCM_KEY));
    // 같은 글로 두 번 보내지 않습니다. 규칙이 이미 적힌 번호를 거절합니다.
    const first = await db(['push_log', me.schoolId, uid, id], { method: 'PUT', body: 'true' });
    if (!first.ok) return reply(200, { ok: true, sent: false });
    // 묶음 이름은 비밀이 아니므로 제목, 내용, 이름은 넣지 않습니다.
    const message = {
      topic: await topicOf(env.TOPIC_PREFIX || 'n_', me.schoolId, kind === 'notice' ? 'all' : key),
      notification: { title: kind === 'notice' ? '📢 새 공지' : `🗓️ 새 ${item.kind}`, body: '스쿨노트에서 확인해 주세요.' },
      data: { tab: `${kind}-tab`, id },
      android: { priority: 'HIGH', ttl: '86400s', collapse_key: kind, notification: { channel_id: 'news', tag: kind } },
    };
    const res = await fetch(env.FCM_URL || TOPICS, { method: 'POST', headers: { authorization: `Bearer ${token}`, 'content-type': 'application/json' }, body: JSON.stringify({ message }) });
    if (!res.ok) throw new Error(`fcm ${res.status}`);
    return reply(200, { ok: true, sent: true });
  } catch (e) {
    console.error(String(e?.message));
    return reply(502, { error: 'send' });
  }
}
