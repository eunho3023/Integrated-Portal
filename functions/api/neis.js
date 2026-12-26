// 교육부 나이스(NEIS)의 학교 시간표와 학사일정을 앱과 웹이 쓰기 쉽게 정리해 줍니다.
// Cloudflare Pages Functions 가 /api/neis 로 실행합니다. 비밀 값 NEIS_KEY(나이스 인증키)는 Cloudflare 에만 등록합니다.
// 누구나 볼 수 있는 공개 자료라 로그인은 확인하지 않고, 정해진 두 가지만 받아 몇 시간 동안 다시 씁니다.
const NEIS = 'https://open.neis.go.kr/hub/', DAY = 864e5, WEEK = '일월화수목금토';
const reply = (status, body, life) => Response.json(body, { status, headers: { 'cache-control': life ? `public, max-age=${life}` : 'no-store' } });
const ymd = (t) => new Date(t).toISOString().slice(0, 10).replaceAll('-', '');
const dash = (d) => `${d.slice(0, 4)}-${d.slice(4, 6)}-${d.slice(6)}`;
const time = (d) => Date.parse(dash(d));
const kst = () => Date.now() + 9 * 36e5;

/** 한 번에 1000개까지 주므로 더 있으면 이어서 받습니다. */
async function rows(env, service, params) {
  const all = [];
  for (let page = 1; page <= 5; page++) {
    const res = await fetch(`${NEIS}${service}?${new URLSearchParams({ KEY: env.NEIS_KEY.trim(), Type: 'json', pIndex: page, pSize: 1000, ...params })}`);
    if (!res.ok) throw new Error(`${service} ${res.status}`);
    const j = await res.json();
    if (j[service]) all.push(...j[service][1].row);
    else if (j.RESULT?.CODE !== 'INFO-200') throw new Error(`${service} ${j.RESULT?.CODE}`); // INFO-200 은 자료 없음
    if (!j[service] || all.length >= j[service][0].head[0].list_total_count) break;
  }
  return all;
}

/** 학교 종류마다 시간표 서비스가 다릅니다. */
const serviceOf = (kind = '') => (/초등/.test(kind) ? 'elsTimetable' : /중학교|\(중\)/.test(kind) ? 'misTimetable' : /고등|\(고\)/.test(kind) ? 'hisTimetable' : /특수/.test(kind) ? 'spsTimetable' : null);
const EXAM = /고사|시험|지필|보강|(종업|졸업|입학|개학|방학)식?/;

/**
 * 최근에 수업한 20일에서 요일과 교시마다 가장 자주 나온 과목을 고릅니다. 시험 기간이나 하루만 바뀐 수업에 흔들리지 않게 합니다.
 * 한 교시에 과목이 여러 개면(선택과목, 이동수업) 비워 둡니다.
 */
export function weekOf(all) {
  const days = new Map();
  for (const r of all) {
    const subject = (r.ITRT_CNTNT || '').replace(/^[\s*-]+/, '').trim().slice(0, 20), period = Number(r.PERIO), d = r.ALL_TI_YMD;
    if (!subject || !(period >= 1 && period <= 7) || !/^\d{8}$/.test(d)) continue;
    if (!days.has(d)) days.set(d, { term: `${r.AY}-${r.SEM}`, at: {} });
    (days.get(d).at[period] ??= new Set()).add(subject);
  }
  // 하루 내내 같은 이름이면 공휴일이나 행사입니다.
  const used = [...days].filter(([d, { at }]) => {
    const names = Object.values(at).map((s) => [...s].join());
    return !'일토'.includes(WEEK[new Date(time(d)).getUTCDay()]) && !(names.length > 2 && new Set(names).size === 1) && !names.some((n) => EXAM.test(n));
  }).sort(([a], [b]) => b.localeCompare(a));
  const recent = used.filter(([, v]) => v.term === used[0][1].term).slice(0, 20);
  if (!recent.length) return null;
  const count = {};
  for (const [d, { at }] of recent) for (const [p, s] of Object.entries(at)) {
    const cell = ((count[WEEK[new Date(time(d)).getUTCDay()]] ??= {})[p] ??= new Map()), name = s.size === 1 ? [...s][0] : '';
    cell.set(name, (cell.get(name) || 0) + 1);
  }
  const week = Object.fromEntries([...'월화수목금'].map((w) => [w, [1, 2, 3, 4, 5, 6, 7].map((p) => {
    // 새 날짜부터 세었으므로 횟수가 같으면 최근 과목이 이깁니다.
    const best = [...(count[w]?.[p] || [])].reduce((a, b) => (b[1] > a[1] ? b : a), ['', 0]);
    return best[0];
  })]));
  if (!Object.values(week).flat().some(Boolean)) return null;
  return { from: dash(recent.at(-1)[0]), to: dash(recent[0][0]), week };
}

const GRADES = ['ONE', 'TW', 'THREE', 'FR', 'FIV', 'SIX'];
/** 방학처럼 이어지는 일정은 하나로 묶고, 토요일 휴업은 뺍니다. grades 가 그 일정이 있는 학년입니다. */
export function plansOf(all, today) {
  const byName = new Map(), off = new Set();
  for (const r of all) {
    const title = (r.EVENT_NM || '').trim(), d = r.AA_YMD;
    if (!title || !/^\d{8}$/.test(d)) continue;
    const rest = r.SBTR_DD_SC_NM !== '해당없음';
    if (rest) off.add(d);
    if (title === '토요휴업일') continue;
    const days = byName.get(title) || byName.set(title, new Map()).get(title), at = days.get(d) || { grades: new Set(), rest: false };
    GRADES.forEach((g, i) => { if (r[`${g}_GRADE_EVENT_YN`] === 'Y') at.grades.add(i + 1); });
    at.rest ||= rest; days.set(d, at);
  }
  const free = (t) => [0, 6].includes(new Date(t).getUTCDay()) || off.has(ymd(t));
  const plans = [];
  for (const [title, days] of byName) {
    let last = null;
    for (const [d, { grades, rest }] of [...days].sort(([a], [b]) => a.localeCompare(b))) {
      const g = [...grades].sort().join('');
      let joined = last && last.g === g && last.rest === rest;
      for (let t = joined ? time(last.end) + DAY : 0; joined && t < time(d); t += DAY) if (!free(t)) joined = false;
      if (joined) last.end = d; else plans.push(last = { title, date: d, end: d, rest, g });
    }
  }
  return plans.filter((p) => p.end >= today && p.g).sort((a, b) => a.date.localeCompare(b.date) || a.title.localeCompare(b.title))
    .map(({ title, date, end, rest, g }) => ({ title, date: dash(date), end: dash(end), rest, grades: [...g].map(Number) }));
}

export async function onRequestGet({ request, env, waitUntil }) {
  if (!env.NEIS_KEY) return reply(503, { error: 'not configured' });
  const q = new URL(request.url).searchParams, [kind, office, school, grade, cls] = ['kind', 'office', 'school', 'grade', 'class'].map((k) => q.get(k) || '');
  const isTable = kind === 'timetable';
  if (!(isTable || kind === 'schedule') || !/^[A-Z]\d{2}$/.test(office) || !/^\d{7}$/.test(school) || (isTable && !(/^[1-6]$/.test(grade) && /^([1-9]|[12]\d|30)$/.test(cls)))) return reply(400, { error: 'bad request' });

  const today = ymd(kst()), cache = globalThis.caches?.default;
  const key = `${new URL(request.url).origin}/api/neis?${new URLSearchParams({ kind, office, school, ...(isTable && { grade, class: cls }), today })}`;
  const saved = await cache?.match(key);
  if (saved) return saved;
  try {
    const at = { ATPT_OFCDC_SC_CODE: office, SD_SCHUL_CODE: school };
    let body;
    if (isTable) {
      const service = serviceOf((await rows(env, 'schoolInfo', at))[0]?.SCHUL_KND_SC_NM);
      body = (service && weekOf(await rows(env, service, { ...at, GRADE: grade, CLASS_NM: cls, TI_FROM_YMD: ymd(kst() - 100 * DAY), TI_TO_YMD: ymd(kst() + 6 * DAY) }))) || { week: null };
    } else body = { plans: plansOf(await rows(env, 'SchoolSchedule', { ...at, AA_FROM_YMD: ymd(kst() - 90 * DAY), AA_TO_YMD: ymd(kst() + 300 * DAY) }), today) };
    const res = reply(200, body, 10800);
    if (cache) waitUntil(cache.put(key, res.clone()));
    return res;
  } catch (e) {
    console.error(String(e?.message));
    return reply(502, { error: 'neis' });
  }
}
