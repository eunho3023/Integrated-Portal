import { auth, at, col, add, created, patch, drop, list, newId, state, can, ROLES, set, update, remove, push, get, increment } from './db.js';
import { query, orderByChild, equalTo, serverTimestamp } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-database.js';
import { h, card, form, field, btn, tag, table, empty, num, won, ymd, run, toast, live, askBox, formBox, copyBtns, clockCard } from './ui.js';
import { meals, schoolPlans, schoolWeek } from './neis.js';
import { inviteCodes, newInviteCode, removeMember, takeOver } from './auth.js';

// 여러 기록을 한 번에 지웁니다. 되돌릴 수 없어 먼저 묻습니다.
const clearBtn = (name, rows, what, more = () => ({})) => btn('전체초기화', async () => {
  const sid = state.profile.schoolId, a = rows();
  if (!a.length) throw new Error('지울 기록이 없어요.');
  await update(at('/'), { ...Object.fromEntries(a.map((x) => [`${name}/${sid}/${x.id}`, null])), ...more() });
}, { cls: 'small danger', yes: '모두 지우기', ask: `모두 지울까요?\n\n${what}\n지우면 되돌릴 수 없어요.`, done: '모두 지웠어요.' });
// 예전 앱이 AI 대신 저장한 고정 문구입니다. 진짜 분석이 아니므로 보여 주지 않습니다. 앱의 realAi(Models.kt)와 같습니다.
const FAKE_AI = ['[Gemini AI 맞춤형 취약점 분석 리포트]', '[AI 생성 맞춤형 유사 연습 문제]', '[Gemini AI 튜터 멘토링 답변]'];
const realAi = (t) => (t && !FAKE_AI.some((x) => t.includes(x)) ? t : '');
const newest = (a) => a.sort((x, y) => Number(y.id) - Number(x.id));
const today = () => ymd();
const DAYS = ['월', '화', '수', '목', '금'];
// 앱의 명단은 "1학년"/"1반", 시간표는 "1"/"1" 형식이라 그대로 맞춥니다.
const pickClass = { grade: null, cls: null };
// 교사와 학생회는 모든 반을, 나머지는 자기 반만 다룹니다 (database.rules.json 과 같은 기준).
const anyClass = () => can('staff');
const myClass = (grade, cls) => grade === state.profile.grade && cls === state.profile.classNum;
function classPicker(onchange, ownOnly) {
  if (ownOnly) { pickClass.grade = state.profile.grade || '1'; pickClass.cls = state.profile.classNum || '1'; return h('div', { cls: 'row' }, tag(`${G()} ${C()}`)); }
  pickClass.grade ??= state.profile.grade || '1'; pickClass.cls ??= state.profile.classNum || '1';
  const sel = (key, max, unit) => h('select', { 'aria-label': unit, onchange: (e) => { pickClass[key] = e.target.value; onchange(); } },
    Array.from({ length: max }, (_, i) => h('option', { value: i + 1, selected: String(i + 1) === pickClass[key] }, `${i + 1}${unit}`)));
  return h('div', { cls: 'row' }, sel('grade', 6, '학년'), sel('cls', 20, '반'));
}
const G = () => `${pickClass.grade}학년`, C = () => `${pickClass.cls}반`, classKey = () => `${G()}-${C()}`;
const student = (g, c, n) => `${String(g).replace('학년', '')}학년 ${String(c).replace('반', '')}반 ${n}번`;
const person = (p = state.profile) => [field('학년', 'grade', { type: 'number', min: 1, max: 6, value: p.grade }), field('반', 'classNum', { type: 'number', min: 1, max: 30, value: p.classNum }), field('번호', 'num', { type: 'number', min: 1, max: 60, value: p.num }), field('이름', 'name', { maxlength: 30, value: p.name })];
// 학생이 자기 기록만 찾아 읽을 때 쓰는 값입니다. 앱의 studentKey(Models.kt)와 같습니다.
const studentKey = (r) => `${r.grade}-${r.classNum}-${r.num}-${r.name}`;
const splitKey = (k) => { const [, grade, classNum, num, name] = /^(\d+)학년-(\d+)반-(\d+)-(.+)$/.exec(k) || []; return { grade, classNum, num, name }; };
const keyText = (k) => { const p = splitKey(k); return `${student(p.grade, p.classNum, p.num)} ${p.name}`; };
const classOf = (d) => { const r = { grade: `${Number(d.grade)}학년`, classNum: `${Number(d.classNum)}반`, num: String(Number(d.num)), name: d.name }; return { ...r, studentKey: studentKey(r) }; };

/* ---------- 홈 ---------- */
function mealCard() {
  const s = state.school;
  if (!s.neisCode) return card('🍱 급식', empty('이 학교는 교육청 정보와 연결되지 않아 급식을 볼 수 없어요.'));
  const out = h('div', { cls: 'grid' });
  const note = h('p', { cls: 'muted', hidden: true }, '알레르기는 학교가 교육청에 올린 내용이에요. 표시가 없어도 들어 있을 수 있으니, 알레르기가 있으면 급식실에 꼭 확인하세요.');
  const load = async (date) => {
    note.hidden = true;
    out.replaceChildren(empty('불러오는 중…'));
    try {
      const m = await meals(s, date);
      if (input.value !== date) return;
      note.hidden = !m.length;
      out.replaceChildren(...(m.length ? m.map((x) => h('div', {}, h('h3', {}, x.type), x.dishes.map((d) => h('div', { cls: 'dish' }, d.name, d.allergies.length ? h('div', { cls: 'allergy' }, `알레르기: ${d.allergies.join(', ')}`) : null)), empty(x.kcal))) : [empty('이날은 등록된 급식이 없어요.')]));
    } catch (e) { if (input.value === date) out.replaceChildren(h('p', { cls: 'error' }, e.message)); }
  };
  const input = h('input', { type: 'date', value: today(), 'aria-label': '급식 날짜', onchange: () => {
    if (input.value) return load(input.value);
    note.hidden = true;
    out.replaceChildren(empty('날짜를 골라 주세요.'));
  } });
  load(today());
  return card('🍱 급식', h('div', { cls: 'row' }, input), out, note);
}
const go = (keys) => keys.filter((k) => can(PAGES[k].role || 'student')).map((k) => h('a', { href: `#${k}`, cls: `a-${k === 'timetable' ? 'cyan' : PAGES[k].accent}` }, PAGES[k].title));
// 글이 저장된 뒤 앱을 쓰는 사람들의 휴대폰에 알립니다 (functions/api/notify.js). 실패해도 글은 그대로입니다.
async function announce(kind, key, id) {
  try {
    const res = await fetch('/api/notify', { method: 'POST', headers: { authorization: `Bearer ${await auth.currentUser.getIdToken()}`, 'content-type': 'application/json' }, body: JSON.stringify({ kind, key, id: String(id) }) });
    if (!res.ok) throw new Error(`알림 서버 응답 ${res.status}`);
  } catch (e) { console.warn(e); toast('글은 올라갔지만 휴대폰 알림은 보내지 못했어요.'); }
}
// 고정한 공지를 먼저, 그다음 새 공지부터 보여 줍니다. 앱의 noticesFlow(Repository.kt)와 같습니다.
const byNotice = (a) => newest(a).sort((x, y) => Number(!!y.pinned) - Number(!!x.pinned));
const editNotice = (n) => { const id = n?.id ?? newId(); // 저장이 늦어 다시 눌러도 같은 공지로 저장됩니다.
  formBox(n ? '✏️ 공지 고치기' : '📢 공지 쓰기', [field('제목', 'title', { maxlength: 80, value: n?.title, wide: true }), field('내용', 'content', { area: true, rows: 6, maxlength: 3000, value: n?.content, wide: true }),
    field('보이는 자리', 'pin', { value: n?.pinned ? '1' : '', options: [['', '새 글 순서대로'], ['1', '📌 맨 위에 고정']], wide: true })], n ? '저장' : '올리기',
  async ({ title, content, pin }) => {
    if (!title || !content) throw new Error('제목과 내용을 모두 적어 주세요.');
    await set(col('notices', id), { id: Number(id), schoolId: state.profile.schoolId, title, content, pinned: !!pin, authorName: n?.authorName ?? state.profile.displayName, date: n?.date ?? today() });
    if (!n) announce('notice', 'all', id);
  }, { done: n ? '공지를 고쳤어요.' : '공지를 올렸어요.' }); };
const noticeInfo = (n) => h('span', { cls: 'muted' }, `${n.date} · ${n.authorName}`);
function noticeHome(listen) {
  const slot = h('div', { cls: 'a-amber' });
  const show = (rows) => {
    slot.style.display = rows.length || can('teacher') ? '' : 'none';
    slot.replaceChildren(card('📢 공지사항', rows.length ? rows.slice(0, 3).map((n) => h('a', { href: '#notices', cls: 'notice' }, h('strong', {}, `${n.pinned ? '📌 ' : ''}${n.title}`), noticeInfo(n))) : empty('아직 공지가 없어요. 올리면 모두의 홈 맨 위에 보여요.'),
      h('div', { cls: 'row' }, rows.length > 3 && h('a', { href: '#notices' }, `모두 보기 (${rows.length}개)`), can('teacher') && btn('공지 쓰기', () => editNotice(), { cls: 'small' }))));
  };
  show([]); slot.style.display = 'none';
  listen(col('notices'), (s) => show(byNotice(list(s))));
  return slot;
}
const notices = (watch) => [can('teacher') && h('div', {}, btn('📢 공지 쓰기', () => editNotice(), { cls: 'primary' })),
  watch(col('notices'), (s) => { const rows = byNotice(list(s)); return rows.length ? rows.map((n) => card(`${n.pinned ? '📌 ' : ''}${n.title}`, noticeInfo(n), h('p', { cls: 'pre' }, n.content),
    can('teacher') && h('div', { cls: 'row' }, btn('고치기', () => editNotice(n), { cls: 'small' }), btn('삭제', () => drop('notices', n.id), { cls: 'small danger', yes: '삭제', ask: `이 공지를 삭제할까요?\n\n${n.title}\n지우면 되돌릴 수 없어요.`, done: '공지를 삭제했어요.' })))) : card(null, empty('아직 공지가 없어요.')); })];
/* ---------- 숙제·시험 일정 ---------- */
// 반마다 따로 저장하고, 학교 전체 일정은 'all' 에 둡니다. 종류와 순서는 앱(ScheduleScreen.kt)과 같습니다.
const KINDS = { 숙제: 'warn', 수행평가: '', 시험: 'bad', 행사: 'ok' };
const daysLeft = (d) => Math.round((Date.parse(d) - Date.parse(today())) / 864e5);
const dday = (d) => { const n = daysLeft(d); return n < 0 ? '지남' : n ? `D-${n}` : 'D-DAY'; };
const byDate = (a) => a.sort((x, y) => x.date.localeCompare(y.date) || Number(x.id) - Number(y.id));
const planRow = (p) => [h('div', { cls: 'row' }, tag(p.kind, KINDS[p.kind]), h('strong', {}, p.title), p.key === 'all' && tag('학교 전체')), h('span', { cls: 'muted' }, `${dday(p.date)} · ${p.date} (${'일월화수목금토'[new Date(`${p.date}T00:00`).getDay()] ?? '?'})`)];
const dayText = (d) => `${d} (${'일월화수목금토'[new Date(`${d}T00:00`).getDay()] ?? '?'})`;
// 나이스의 학사일정입니다. 보기만 하고, 그 학년에 있는 것만 보여 줍니다. 앱의 TermRow 와 같습니다.
const termRow = (p) => [h('div', { cls: 'row' }, tag('학사일정', p.rest ? 'bad' : 'ok'), h('strong', {}, p.title), p.rest && tag('쉬는 날')),
  h('span', { cls: 'muted' }, `${p.date < today() ? '진행 중' : dday(p.date)} · ${dayText(p.date)}${p.end === p.date ? '' : ` ~ ${dayText(p.end)}`}`)];
const termPlans = async (grade) => (state.school.neisCode ? (await schoolPlans(state.school)).filter((p) => p.grades.includes(Number(grade)) && p.end >= today()) : []);
// 한 반과 학교 전체의 일정을 함께 듣고, 둘 다 받은 뒤에 그립니다.
function listenPlans(listen, key, show) {
  const got = {};
  for (const k of ['all', key]) listen(col('schedules', k), (s) => { got[k] = list(s).map((p) => ({ ...p, key: k })); if (got.all && got[key]) show(byDate([...got.all, ...got[key]])); });
}
function planHome(listen) {
  const slot = h('div', { cls: 'a-magenta' }); slot.style.display = 'none';
  let mine = [], term = [];
  // 숙제와 시험이 밀리지 않게, 학사일정은 가장 가까운 하나만 아래에 보여 줍니다.
  const draw = () => {
    const all = mine.length + term.length, shown = Math.min(mine.length, 3) + Math.min(term.length, 1);
    slot.style.display = all ? '' : 'none';
    slot.replaceChildren(card('🗓️ 다가오는 일정', [...mine.slice(0, 3).map(planRow), ...term.slice(0, 1).map(termRow)].map((r) => h('a', { href: '#plans', cls: 'notice' }, r)), all > shown && h('a', { href: '#plans' }, `모두 보기 (${all}개)`)));
  };
  termPlans(state.profile.grade || '1').then((a) => { term = a; draw(); }).catch(console.warn);
  listenPlans(listen, `${state.profile.grade || '1'}학년-${state.profile.classNum || '1'}반`, (all) => {
    mine = all.filter((p) => daysLeft(p.date) >= 0); draw();
  });
  return slot;
}
function plans(watch, listen) {
  const seen = new Map(), slot = h('div', { cls: 'stack' });
  let term = [], termNote = '';
  const loadTerm = () => { const g = pickClass.grade; termPlans(g).then((a) => [a, ''], (e) => { console.warn(e); return [[], '학사일정을 불러오지 못했어요. 잠시 뒤 다시 열어 주세요.']; }).then(([a, note]) => { if (g === pickClass.grade) { term = a; termNote = note; draw(); } }); };
  const mine = (p) => can('staff') || (can('leader') && p.key !== 'all');
  const editPlan = (p) => { const id = p?.id ?? newId(), key = classKey();
    formBox(p ? '✏️ 일정 고치기' : `🗓️ ${G()} ${C()} 일정 쓰기`, [field('종류', 'kind', { options: Object.keys(KINDS), value: p?.kind }), field('날짜', 'date', { type: 'date', max: '2099-12-31', value: p?.date ?? today() }), field('제목', 'title', { maxlength: 60, value: p?.title, wide: true, placeholder: '수학 익힘책 32쪽' }),
      field('메모 (선택)', 'memo', { area: true, rows: 3, maxlength: 1000, required: false, value: p?.memo, wide: true }), !p && can('staff') && field('누구에게', 'scope', { options: [['', `${G()} ${C()}`], ['all', '학교 전체']], wide: true })], p ? '저장' : '올리기',
    async ({ kind, date, title, memo, scope }) => {
      if (!title) throw new Error('제목을 적어 주세요.');
      await set(col('schedules', `${p?.key ?? (scope || key)}/${id}`), { id: Number(id), schoolId: state.profile.schoolId, kind, date, title, memo, authorName: p?.authorName ?? state.profile.displayName });
      if (!p) announce('schedule', scope || key, id);
    }, { done: p ? '일정을 고쳤어요.' : '일정을 올렸어요.' }); };
  const one = (p) => h('div', { cls: 'notice' }, planRow(p), p.memo && h('p', { cls: 'pre' }, p.memo), mine(p) && h('div', { cls: 'row' }, btn('고치기', () => editPlan(p), { cls: 'small', 'aria-label': `${p.title} 고치기` }),
    btn('삭제', () => drop('schedules', `${p.key}/${p.id}`), { cls: 'small danger', 'aria-label': `${p.title} 삭제`, yes: '삭제', ask: `이 일정을 삭제할까요?\n\n${p.title}\n지우면 되돌릴 수 없어요.`, done: '일정을 삭제했어요.' })));
  const draw = () => {
    const all = seen.get(classKey());
    if (!all) return slot.replaceChildren(empty('불러오는 중…'));
    const next = all.filter((p) => daysLeft(p.date) >= 0), past = all.filter((p) => daysLeft(p.date) < 0).reverse();
    const rows = [...next.map((p) => [p.date, () => one(p)]), ...term.map((p) => [p.date < today() ? today() : p.date, () => h('div', { cls: 'notice' }, termRow(p))])].sort(([a], [b]) => a.localeCompare(b));
    slot.replaceChildren(card('🗓️ 다가오는 일정', rows.length ? rows.map(([, row]) => row()) : empty('다가오는 일정이 없어요.'), termNote && empty(termNote)), ...(past.length ? [h('details', { cls: 'card' }, h('summary', {}, `지난 일정 ${past.length}개`), past.map(one))] : []));
  };
  const open = () => { const key = classKey(); term = []; loadTerm(); draw(); if (!seen.has(key)) { seen.set(key, null); listenPlans(listen, key, (a) => { seen.set(key, a); if (key === classKey()) draw(); }); } };
  const picker = classPicker(open, !anyClass()); open();
  return [h('div', { cls: 'row between' }, picker, can('leader') && btn('🗓️ 일정 쓰기', () => editPlan(), { cls: 'primary' })), slot];
}
const home = (watch, listen) => [
  noticeHome(listen),
  clockCard(),
  planHome(listen),
  can('teacher') && h('div', { cls: 'a-amber' }, card('👩‍🏫 학교 관리 · 초대 코드', watch(inviteCodes(), (s) => { const code = list(s)[0]?.id; return code ? h('div', { cls: 'row between' }, h('span', { cls: 'big' }, code),
    btn('코드 복사', () => navigator.clipboard.writeText(code), { done: '복사했어요.' })) : empty('초대 코드가 없어요. 아래에서 새로 만들어 주세요.'); }), empty('학생에게 이 코드를 알려 주세요. 가입한 뒤 구성원 메뉴에서 역할을 바꿀 수 있어요.'),
    h('div', {}, btn('새 코드 만들기', newInviteCode, { cls: 'small', yes: '새로 만들기', ask: '초대 코드를 새로 만들까요?\n\n지금 코드로는 더 이상 가입할 수 없어요. 이미 가입한 사람은 그대로예요.', done: '새 초대 코드를 만들었어요.' })))),
  h('div', { cls: 'a-cyan' }, card(`🏫 ${state.school.name}`, h('div', { cls: 'row between' }, h('strong', {}, `👤 ${state.profile.displayName}${can('teacher') ? ' 교사' : ` | ${student(state.profile.grade, state.profile.classNum, state.profile.num)}`}`),
    h('a', { cls: 'button a-green', href: `https://map.kakao.com/link/search/${encodeURIComponent(state.school.name)}`, target: '_blank', rel: 'noreferrer' }, '🗺️ 학교 위치 지도')))),
  card('🚀 바로가기 퀵 메뉴', h('div', { cls: 'quick' }, go(['timetable', 'rentals', 'suggestions', 'attendance', 'uniform', 'merits']))),
  h('div', { cls: 'a-amber' }, mealCard()),
  h('div', { cls: 'grid' },
    card('📅 오늘 시간표', watch(col('timetables'), (s) => {
      const d = '일월화수목금토'[new Date().getDay()];
      const rows = list(s).filter((t) => t.grade === state.profile.grade && t.classNum === state.profile.classNum && t.dayOfWeek === d && t.subject).sort((a, b) => a.period - b.period);
      return rows.length ? rows.map((t) => h('div', { cls: 'row between' }, h('span', {}, `${t.period}교시`), h('strong', {}, t.subject))) : empty('오늘 등록된 수업이 없어요.');
    })),
    card('🗳️ 진행 중인 투표', watch(col('votes'), (s) => { const v = newest(list(s)).filter((x) => x.status === 'open' && inScope(x)); return v.length ? v.slice(0, 5).map((x) => h('a', { href: '#votes' }, x.question)) : empty('진행 중인 투표가 없어요.'); })),
    !can('leader') ? card('📦 대여 중인 물품', watch(col('item_stocks'), (s) => h('span', { cls: 'big' }, `${list(s).reduce((n, x) => n + (x.rented || 0), 0)}건`))) : card('📦 대여 중인 물품', watch(col('rentals'), (s) => { const r = list(s).filter((x) => x.status === '대여중'); const late = r.filter((x) => x.returnDate && x.returnDate < today()).length; return [h('span', { cls: 'big' }, `${r.length}건`), late ? tag(`반납일 지남 ${late}건`, 'bad') : null]; }))),
];

/* ---------- 시간표 ---------- */
// 앱의 seedDefaultTimetableForClass 와 같은 과목표입니다.
const BASIC = { 월: '국어 수학 영어 사회 과학 체육 자율', 화: '수학 영어 국어 역사 음악 미술 동아리', 수: '영어 국어 수학 과학 기술가정 체육 진로', 목: '사회 과학 국어 수학 영어 한문 자율', 금: '과학 사회 체육 국어 수학 영어 창체' };
function timetable(watch, listen) {
  let rows = null;
  const mayEdit = () => anyClass() || (can('leader') && myClass(pickClass.grade, pickClass.cls));
  const slot = h('div', { cls: 'stack' });
  const entry = (day, period, d) => { const id = `${state.profile.schoolId}-${pickClass.grade}-${pickClass.cls}-${day}-${period}`;
    return [id, d.subject ? { id, schoolId: state.profile.schoolId, grade: pickClass.grade, classNum: pickClass.cls, dayOfWeek: day, period, subject: d.subject, teacherName: d.teacherName || '', classroom: d.classroom || '' } : null]; };
  const edit = (day, period, t = {}) => formBox(`✏️ ${day}요일 ${period}교시 과목 수정`, [field('과목 (비우면 지워요)', 'subject', { required: false, maxlength: 20, value: t.subject, wide: true }), field('선생님 (선택)', 'teacherName', { required: false, maxlength: 20, value: t.teacherName }), field('교실 (선택)', 'classroom', { required: false, maxlength: 20, value: t.classroom })],
    '저장', (d) => { const [id, v] = entry(day, period, d); return set(col('timetables', id), v); }, { done: '시간표를 저장했어요.' });
  // 과목이 같은 칸의 선생님과 교실은 남기고, 나이스에 과목이 없는 칸은 건드리지 않습니다. 앱의 importTimetable 과 같습니다.
  const fetchWeek = async () => {
    if (!rows) throw new Error('시간표를 불러오는 중이에요. 잠시 뒤 다시 눌러 주세요.');
    const { grade, cls } = pickClass, r = await schoolWeek(state.school, grade, cls);
    if (!r.week) throw new Error(`교육청에 올라온 ${grade}학년 ${cls}반 시간표가 없어요.`);
    if (grade !== pickClass.grade || cls !== pickClass.cls) return;
    const now = Object.fromEntries(rows.filter((t) => t.grade === grade && t.classNum === cls).map((t) => [`${t.dayOfWeek}${t.period}`, t.subject]));
    const cells = DAYS.flatMap((d) => r.week[d].map((subject, i) => [d, i + 1, subject])).filter(([d, p, subject]) => subject && subject !== now[d + p]);
    if (!cells.length) return toast('이미 학교 시간표와 같아요.');
    const up = Object.fromEntries(cells.map(([d, p, subject]) => entry(d, p, { subject })));
    formBox(`🏫 ${grade}학년 ${cls}반 학교 시간표`, [h('p', { cls: 'muted wide' }, `${r.from} ~ ${r.to}에 가장 자주 한 수업이에요.`),
      ...DAYS.map((d) => h('p', { cls: 'wide' }, h('strong', {}, `${d} `), r.week[d].some(Boolean) ? r.week[d].map((s, i) => s && h('span', { cls: 'lesson' }, `${i + 1}.${s}`)) : '없음')),
      h('p', { cls: 'muted wide' }, `${cells.length}칸이 바뀌어요. 바뀌는 칸의 선생님과 교실은 지워져요. 선택과목처럼 나이스에 과목이 하나로 정해지지 않은 칸은 그대로 둬요.`)],
    '넣기', () => update(col('timetables'), up), { done: '학교 시간표를 넣었어요.' });
  };
  // 연결은 한 번만 만들고, 반을 바꾸면 받아 둔 자료로 화면만 다시 그립니다.
  const draw = () => {
    tools.hidden = !mayEdit();
    if (!rows) return slot.replaceChildren(empty('불러오는 중…'));
    const map = Object.fromEntries(rows.filter((t) => t.grade === pickClass.grade && t.classNum === pickClass.cls).map((t) => [`${t.dayOfWeek}${t.period}`, t]));
    const cell = (d, p) => { const t = map[d + p], body = t?.subject ? [h('strong', {}, t.subject), t.teacherName && h('div', { cls: 'muted' }, t.teacherName), t.classroom && h('div', { cls: 'muted' }, t.classroom)] : mayEdit() ? '+' : '–';
      return h('td', {}, mayEdit() ? h('button', { type: 'button', cls: `cell${t?.subject ? ' on' : ''}`, 'aria-label': `${d}요일 ${p}교시 ${t?.subject || '비어 있음'} 수정`, onclick: () => edit(d, p, t) }, body) : body); };
    slot.replaceChildren(h('div', { cls: 'scroll' }, h('table', { cls: 'tt' }, h('thead', {}, h('tr', {}, h('th', {}, '교시'), DAYS.map((d) => h('th', {}, `${d}요일`)))),
      h('tbody', {}, [1, 2, 3, 4, 5, 6, 7].map((p) => h('tr', {}, h('th', {}, p), DAYS.map((d) => cell(d, p))))))));
  };
  const tools = h('div', { cls: 'row between' }, empty('💡 칸을 누르면 과목, 선생님, 교실을 고칠 수 있어요.'),
    state.school.neisCode ? btn('🏫 학교 시간표', fetchWeek, { cls: 'small' }) : btn('표준 시간표 넣기', () => update(col('timetables'), Object.fromEntries(DAYS.flatMap((d) => BASIC[d].split(' ').map((x, i) => entry(d, i + 1, { subject: x }))))), { cls: 'small', yes: '넣기', ask: '고른 반의 시간표를 예시 시간표로 모두 바꿀까요?\n\n지금 적힌 과목은 사라져요.', done: '표준 시간표를 넣었어요.' }));
  const picker = classPicker(draw); draw();
  listen(col('timetables'), (s) => { rows = list(s); draw(); });
  return card('📅 학급 시간표 센터', picker, tools, slot);
}

/* ---------- 대여 ---------- */
function rentals(watch, listen) {
  let stocks = [], rents = [], word = '', only = '대여중';
  const stockBox = h('div', { cls: 'stack' }), rentBox = h('div', { cls: 'stack' }), itemSel = h('select', { name: 'item', required: true });
  // 누가 빌렸는지는 반장부터 봅니다. 학생은 서버가 세어 둔 개수(rented)만 받습니다.
  const out = (name) => (can('leader') ? rents.filter((r) => r.item === name && r.status === '대여중').length : stocks.find((s) => s.itemName === name)?.rented || 0);
  const draw = () => {
    stockBox.replaceChildren(stocks.length ? h('div', { cls: 'row' }, stocks.map((s) => { const left = Math.max(0, s.totalQty - out(s.itemName));
      return h('div', { cls: `chip a-${left <= 0 ? 'red' : left <= Math.floor(s.totalQty * 0.2) ? 'amber' : 'green'}` }, h('strong', {}, s.itemName), h('b', {}, left), h('span', { cls: 'muted' }, `/ ${s.totalQty}`),
      can('leader') && btn('✕', () => { if (out(s.itemName)) throw new Error('빌려준 물품이 있어요. 모두 반납받은 뒤 삭제해 주세요.'); return drop('item_stocks', s.id); }, { cls: 'small danger', 'aria-label': `${s.itemName} 삭제`, yes: '삭제', ask: `${s.itemName} 물품을 삭제할까요?` })); })) : empty('등록된 물품이 없어요.'));
    const keep = itemSel.value;
    itemSel.replaceChildren(...stocks.map((s) => { const left = s.totalQty - out(s.itemName); return h('option', { value: s.itemName, disabled: left <= 0 }, `${s.itemName} (${left}개 남음)`); }));
    if (keep && stocks.some((s) => s.itemName === keep)) itemSel.value = keep;
    const rows = newest(rents.filter((r) => (only === '전체' || r.status === only) && `${r.name} ${r.item}`.includes(word)));
    rentBox.replaceChildren(table(['학생', '물품', '대여일', '반납 예정', '상태', ''], rows.map((r) => [[h('strong', {}, r.name), h('div', { cls: 'muted' }, student(r.grade, r.classNum, r.num))], r.item, r.rentDate, r.returnDate,
      r.status === '반납완료' ? tag('반납완료', 'ok') : r.returnDate < today() ? tag('반납일 지남', 'bad') : tag('대여중', 'warn'),
      can('leader') && r.status === '대여중' && btn('반납', () => move(r.item, -1, { [`${r.id}/status`]: '반납완료' }), { cls: 'small', done: '반납 처리했어요.' })])));
  };
  // 대여 기록과 빌려준 개수를 한 번에 바꿉니다. 재고를 넘으면 서버가 둘 다 거절합니다.
  const move = async (item, n, change) => {
    const sid = state.profile.schoolId, up = Object.fromEntries(Object.entries(change).map(([k, v]) => [`rentals/${sid}/${k}`, v]));
    if (n > 0 || stocks.some((s) => s.itemName === item)) up[`item_stocks/${sid}/${sid}-${item}/rented`] = increment(n);
    try { await update(at('/'), up); } catch (e) {
      if (!/permission.denied/i.test(`${e?.code}${e?.message}`)) throw e;
      throw new Error(n > 0 ? '남은 물품이 없거나 대여할 권한이 없어요.' : '이미 반납했거나 반납할 권한이 없어요.');
    }
  };
  listen(col('item_stocks'), (s) => { stocks = list(s); draw(); });
  if (can('leader')) listen(col('rentals'), (s) => { rents = list(s); draw(); });
  const week = new Date(); week.setDate(week.getDate() + 7);
  return [
    card('📊 실시간 재고 현황', stockBox, !can('leader') && empty('빌리거나 반납할 때는 반장·실장이나 선생님께 말해 주세요.'), can('leader') && form([field('물품 이름', 'itemName', { maxlength: 30, pattern: '[^.#$\\[\\]\\/]+', title: '. # $ [ ] / 는 쓸 수 없어요' }), field('전체 수량', 'totalQty', { type: 'number', min: 1, max: 9999 })], '추가·수량 변경',
      (d) => {
        const id = `${state.profile.schoolId}-${d.itemName}`;
        if (Number(d.totalQty) < out(d.itemName)) throw new Error(`지금 ${out(d.itemName)}개를 빌려줬어요. 그보다 적게 줄일 수 없어요.`);
        return patch('item_stocks', id, { id, schoolId: state.profile.schoolId, itemName: d.itemName, totalQty: Number(d.totalQty) });
      }, { done: '물품을 저장했어요.' })),
    can('leader') && card('📝 물품 대여 등록', form([...person(), h('label', {}, '물품', itemSel), field('반납 예정일', 'returnDate', { type: 'date', value: ymd(week) })], '대여 등록', (d) => {
      const s = stocks.find((x) => x.itemName === d.item);
      if (!s || s.totalQty - out(d.item) <= 0) throw new Error('남은 물품이 없어요.');
      const id = newId();
      return created(col('rentals', id), () => move(d.item, 1, { [id]: { id, schoolId: state.profile.schoolId, ...classOf(d), item: d.item, rentDate: today(), returnDate: d.returnDate, status: '대여중' } }));
    }, { done: '대여를 등록했어요.' })),
    can('leader') && card('📋 대여 기록', h('div', { cls: 'row' }, h('input', { type: 'search', placeholder: '이름이나 물품 검색', 'aria-label': '검색', oninput: (e) => { word = e.target.value.trim(); draw(); } }),
      h('select', { 'aria-label': '상태', onchange: (e) => { only = e.target.value; draw(); } }, ['대여중', '반납완료', '전체'].map((x) => h('option', {}, x)))), rentBox,
      h('div', { cls: 'row' }, copyBtns('대여', () => [['학년', '반', '번호', '이름', '물품', '대여일', '반납예정일', '상태'], ...rents.map((r) => [r.grade, r.classNum, `${r.num}번`, r.name, r.item, r.rentDate, r.returnDate, r.status])]),
        anyClass() && clearBtn('rentals', () => rents, '우리 학교의 대여 기록을 모두 지우고, 빌려준 개수를 0으로 되돌려요.', () => Object.fromEntries(stocks.map((s) => [`item_stocks/${state.profile.schoolId}/${s.id}/rented`, 0]))))),
  ];
}

/* ---------- 출결·교복 ---------- */
// 앱의 rosterDiff(MainViewModel.kt)와 같은 문구를 씁니다.
function rosterDiff(before, next) {
  const minus = (a, b) => { const left = [...b]; return a.filter((n) => { const i = left.indexOf(n); if (i >= 0) left.splice(i, 1); return n && i < 0; }); };
  const line = (t, a) => `${t} ${a.length}명${a.length ? `: ${a.slice(0, 10).join(', ')}${a.length > 10 ? ` 외 ${a.length - 10}명` : ''}` : ''}`;
  const added = minus(next, before), gone = minus(before, next);
  const moved = next.filter((n, i) => n && n !== before[i] && !added.includes(n));
  return [line('추가', added), line('빠짐', gone), line('번호 바뀜', moved), `전체 ${before.filter(Boolean).length}명 → ${next.filter(Boolean).length}명`].join('\n');
}
// 엑셀용 표입니다. 앱의 *Rows(ExcelText.kt)와 같습니다. 출석은 한 반의 한 달이고, 학생마다 한 줄, 점검한 날마다 한 칸입니다.
const ATTEND = ['출석', '지각', '결석'], oldest = (a) => byDate([...a]);
const attendanceRows = (roster, all, grade, classNum, month) => {
  const checks = all.filter((c) => c.grade === grade && c.classNum === classNum && c.date.startsWith(`${month}-`)), days = [...new Set(checks.map((c) => c.date))].sort(), students = new Map();
  if (!checks.length) return [];
  const row = (x) => { const k = `${x.num}-${x.name}`; if (!students.has(k)) students.set(k, { num: Number(x.num), name: x.name, on: {} }); return students.get(k); };
  // 명단에서 빠졌거나 이름이 바뀐 학생의 기록도 따로 한 줄로 남깁니다.
  roster.forEach(row); for (const c of checks) row(c).on[c.date] = c.status;
  return [['학년', '반', '번호', '이름', ...days, ...ATTEND], ...[...students.values()].sort((a, b) => a.num - b.num)
    .map((s) => [parseInt(grade), parseInt(classNum), s.num, s.name, ...days.map((d) => s.on[d]), ...ATTEND.map((k) => Object.values(s.on).filter((v) => v === k).length)])];
};
const meritRows = (logs) => [['날짜', '학년', '반', '번호', '이름', '점수', '사유'], ...oldest(logs).map((l) => [l.date, parseInt(l.grade), parseInt(l.classNum), Number(l.num), l.name, Number(l.score), l.reason])];
const fundRows = (a) => { let left = 0; return [['날짜', '항목', '수입', '지출', '잔액', '메모'], ...oldest(a).map((x) => { const n = Number(x.amount), out = x.type === '지출'; left += out ? -n : n; return [x.date, x.title, out ? '' : n, out ? n : '', left, x.memo]; })]; };
const checkPage = (name, states) => (watch, listen) => {
  const uniform = name === 'uniform_checks';
  let roster = null, backups = [], checks = null, date = today();
  const inClass = (r) => r.grade === G() && r.classNum === C();
  const box = h('div', { cls: 'stack' }), undo = h('div'), missing = h('div', { cls: 'stack' });
  const mine = () => (roster || []).filter((r) => inClass(r) && r.name).sort((a, b) => a.num - b.num);
  const found = (n) => checks.find((c) => c.grade === G() && c.classNum === C() && c.num === String(n) && c.date === date);
  // 두 사람이 동시에 점검해도 한 줄로 합쳐지게, 새 기록의 번호는 날짜와 학생으로 정합니다. 앱의 checkId(Models.kt)와 같습니다.
  const checkId = (n) => Number(`${date.replaceAll('-', '')}${String(parseInt(G())).padStart(2, '0')}${String(parseInt(C())).padStart(2, '0')}${String(n).padStart(3, '0')}`);
  const mark = (r, status) => { const who = { grade: G(), classNum: C(), num: String(r.num), name: r.name }; return add(name, { classKey: classKey(), ...(uniform ? {} : { studentKey: studentKey(who) }), ...who, status, date }, found(r.num) ? Number(found(r.num).id) : checkId(r.num)); };
  // 끊겼다가 다시 연결된 직후에는 받아 둔 기록이 옛것일 수 있습니다. 서버가 답한 뒤에는 새 기록이 들어와 있으므로, 그때 남은 학생을 고릅니다.
  const markAll = async (status, onlyMissing) => {
    const where = classKey(), day = date;
    await set(at(`users/${state.user.uid}/uid`), state.user.uid);
    if (where !== classKey() || day !== date) throw new Error('그 사이 반이나 날짜가 바뀌었어요. 다시 눌러 주세요.');
    await Promise.all(mine().filter((r) => !onlyMissing || !found(r.num)).map((r) => mark(r, status)));
  };
  const rename = async (num, who, where = [G(), C()]) => { if (!who) throw new Error('이름을 적어 주세요.'); const sid = state.profile.schoolId, id = `${sid}-${where.join('-')}-${num}`; return set(col('roster_names', id), { id, schoolId: sid, classKey: where.join('-'), grade: where[0], classNum: where[1], num, name: who }); };
  const editName = (r) => {
    const out = btn('명단에서 빼기', async () => { await drop('roster_names', r.id); out.closest('dialog').close(); }, { cls: 'small danger', done: '명단에서 뺐어요.', ask: `${r.num}번 ${r.name} 학생을 명단에서 뺄까요?\n\n점검한 기록은 그대로 남아요.` });
    formBox(`${r.grade} ${r.classNum} ${r.num}번 이름`, [field('이름', 'name', { maxlength: 30, value: r.name, wide: true })], '저장', (d) => rename(r.num, d.name, [r.grade, r.classNum]), { done: '이름을 고쳤어요.', extra: out });
  };
  const draw = () => {
    // 점검한 기록을 받기 전에 '남은 학생 모두'를 누르면 이미 적은 지각과 결석을 덮어쓰므로, 다 받은 뒤에 그립니다.
    if (!roster || !checks) return box.replaceChildren(empty('불러오는 중…'));
    const rows = mine();
    const count = (s) => rows.filter((r) => found(r.num)?.status === s).length;
    box.replaceChildren(h('div', { cls: 'row' }, states.map(([s, k]) => tag(`${s} ${count(s)}`, k)), tag(`미확인 ${rows.filter((r) => !found(r.num)).length}`)),
      h('div', { cls: 'row' }, rows.length ? [btn(`남은 학생 모두 ${states[0][0]}`, () => markAll(states[0][0], true), { cls: 'small', done: '저장했어요.' }),
        (uniform ? states : states.slice(0, 1)).map(([s, k]) => btn(`전체 ${s}`, () => markAll(s), { cls: `small ${k}`, yes: '바꾸기', ask: `${date}, ${G()} ${C()} 학생을 모두 '${s}'(으)로 바꿀까요?\n\n이미 점검한 학생도 바뀌어요.`, done: '저장했어요.' }))] : null,
        btn('+ 학생 한 명', (where = [G(), C()]) => formBox(`${where.join(' ')} 학생 추가`, [field('번호', 'num', { type: 'number', min: 1, max: 60 }), field('이름', 'name', { maxlength: 30 })], '추가', (d) => { if (mine().some((r) => r.num === Number(d.num))) throw new Error('이미 있는 번호예요.'); return rename(Number(d.num), d.name, where); }, { done: '명단에 추가했어요.' }), { cls: 'small' })),
      table(['번호', '이름', '상태'], rows.map((r) => [r.num, h('span', {}, r.name, ' ', btn('✏️', () => editName(r), { cls: 'small icon', 'aria-label': `${r.name} 이름 고치기` })), h('div', { cls: 'row' }, states.map(([s, k]) => btn(s, () => mark(r, s), { cls: `small ${k}`, 'aria-pressed': String(found(r.num)?.status === s) })))]), '이 반의 명단이 없어요. 아래에서 이름을 먼저 등록해 주세요.'));
    const none = checks.filter((c) => c.date === date && c.status === '미착용');
    if (uniform) missing.replaceChildren(table(['학생', ''], none.map((c) => [`${c.grade} ${c.classNum} ${c.num}번 ${c.name}`, btn('삭제', () => drop(name, c.id), { cls: 'small danger', ask: '이 점검 기록을 삭제할까요?' })]), '미착용 학생이 없어요.'));
    const b = backups.find(inClass);
    undo.replaceChildren(b ? h('div', { cls: 'row' }, btn('이전 명단으로 되돌리기', () => { const x = backups.find(inClass); return saveRoster(x.names.split('\n'), '이전 명단으로 되돌릴까요?'); }, { cls: 'small', done: '이전 명단으로 되돌렸어요.' }),
      h('span', { cls: 'muted' }, `${new Date(b.savedAt).toLocaleString('ko-KR', { dateStyle: 'medium', timeStyle: 'short' })}에 바꾸기 전 명단`)) : '');
  };
  // 바뀌는 학생을 먼저 보여주고, 지금 명단을 남겨 둔 채 한 번에 바꿉니다.
  const saveRoster = async (names, title) => {
    if (!roster) throw new Error('명단을 불러오는 중이에요. 잠시 뒤 다시 해 주세요.');
    const current = () => { const now = []; for (const r of mine()) now[r.num - 1] = r.name; return Array.from(now, (n) => n || ''); };
    const where = `${G()} ${C()}`, before = current(), next = names.map((n) => n.trim());
    while (next.length && !next.at(-1)) next.pop();
    if (!next.length) throw new Error('이름을 한 명 이상 적어 주세요.');
    if (before.join('\n') === next.join('\n')) throw new Error('지금 명단과 같아요.');
    if (!(await askBox(`${where} ${title}\n\n${rosterDiff(before, next)}`, { yes: '바꾸기' }))) throw new Error('명단을 바꾸지 않았어요.');
    // 묻는 동안 다른 사람이 명단을 고쳤거나 반이 바뀌었으면 다시 확인받습니다.
    if (where !== `${G()} ${C()}` || current().join('\n') !== before.join('\n')) throw new Error('그 사이 명단이 바뀌었어요. 다시 확인해 주세요.');
    const sid = state.profile.schoolId, up = {}, key = classKey();
    for (const r of roster.filter(inClass)) up[`roster_names/${sid}/${r.id}`] = null;
    next.forEach((n, i) => { const id = `${sid}-${key}-${i + 1}`; if (n) up[`roster_names/${sid}/${id}`] = { id, schoolId: sid, classKey: key, grade: G(), classNum: C(), num: i + 1, name: n }; });
    if (before.length) up[`roster_backups/${sid}/${key}`] = { schoolId: sid, grade: G(), classNum: C(), names: before.join('\n'), savedAt: Date.now() };
    return update(at('/'), up);
  };
  const picker = classPicker(draw, !anyClass());
  const dateBox = h('input', { type: 'date', value: date, max: today(), 'aria-label': '날짜', onchange: (e) => { if (e.target.value) { date = e.target.value; draw(); } } });
  picker.append(dateBox);
  // 화면을 켜 둔 채 날이 바뀌면, 오늘을 보고 있었을 때만 새 날짜로 넘깁니다.
  let day = today();
  const roll = () => {
    if (!dateBox.isConnected) { clearInterval(timer); document.removeEventListener('visibilitychange', roll); return; }
    const now = today();
    if (now === day || document.querySelector('dialog[open]')) return; // 확인 창에 적힌 날짜와 저장하는 날짜가 달라지지 않게, 창이 닫힌 뒤에 넘깁니다.
    dateBox.max = now;
    if (date === day) { dateBox.value = date = now; draw(); }
    day = now;
  };
  const timer = setInterval(roll, 5000);
  document.addEventListener('visibilitychange', roll);
  const part = (n) => (anyClass() ? col(n) : query(col(n), orderByChild('classKey'), equalTo(classKey())));
  listen(part('roster_names'), (s) => { roster = list(s); draw(); });
  if (anyClass()) listen(col('roster_backups'), (s) => { backups = list(s); draw(); });
  else listen(col('roster_backups', classKey()), (s) => { backups = s.exists() ? [s.val()] : []; draw(); });
  listen(part(name), (s) => { checks = list(s); draw(); });
  return [card(null, picker, box, h('div', { cls: 'row' }, !uniform && copyBtns('고른 달 출석', () => attendanceRows(mine(), checks || [], G(), C(), date.slice(0, 7)), '고른 달 엑셀용 복사'), clearBtn(name, () => checks || [], `${anyClass() ? '이 반뿐 아니라 모든 반' : '우리 반'}, 모든 날짜의 ${uniform ? '교복 점검' : '출석'} 기록을 지워요.`))), uniform && h('div', { cls: 'a-red' }, card(`📊 고른 날짜의 ${anyClass() ? '전체' : '우리 반'} 미착용자 목록`, missing)), card('📋 이름 일괄 등록', empty('번호 순서대로 한 줄에 한 명씩 적어 주세요. 위에서 고른 반의 기존 명단을 바꿔요.'),
    form([field('이름', 'names', { area: true, wide: true, placeholder: '강하늘\n김바다' })], '명단 저장', (d) => saveRoster(d.names.split('\n'), '명단을 바꿀까요?'), { done: '명단을 저장했어요.' }), undo)];
};

/* ---------- 상벌점 ---------- */
// 칸만 바꿔 보냅니다. 그 사이 지워진 기록이면 서버가 거절해서 되살아나지 않습니다.
const fix = async (name, id, data) => {
  // 고친 사람과 때를 함께 남깁니다. 서버가 본인과 지금이 맞는지 확인합니다.
  try { await patch(name, id, { ...data, editedUid: state.user.uid, editedBy: state.profile.displayName ?? null, editedAt: serverTimestamp() }); } catch (e) {
    if (!(await get(col(name, id))).exists()) throw new Error('그 사이 지워진 기록이에요. 새로 등록해 주세요.');
    throw e;
  }
};
const editedLine = (x) => x.editedAt && h('div', { cls: 'muted' }, `✏️ ${x.editedBy ?? ''} 고침 · ${new Date(x.editedAt).toLocaleString('ko-KR', { month: 'long', day: 'numeric', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })}`);
const meritFields = (l) => [...person(l && { ...l, grade: parseInt(l.grade), classNum: parseInt(l.classNum) }), field('구분', 'kind', { options: ['상점', '벌점'], value: l?.score < 0 ? '벌점' : '상점' }), field('점수', 'score', { type: 'number', min: 1, max: 100, value: l ? Math.abs(l.score) : 1 }), field('사유', 'reason', { maxlength: 100, value: l?.reason, wide: true })];
const meritOf = (d) => ({ ...classOf(d), score: d.kind === '벌점' ? -Number(d.score) : Number(d.score), reason: d.reason });
const editMerit = (l) => formBox('✏️ 상벌점 고치기', [...meritFields(l), field('날짜', 'date', { type: 'date', value: l.date, wide: true })], '저장', (d) => fix('merit_logs', l.id, { ...meritOf(d), date: d.date }), { done: '기록을 고쳤어요.' });
const merits = (watch) => [
  card('⭐ 상벌점 가감 등록', form(meritFields(), '등록',
    (d) => add('merit_logs', { ...meritOf(d), date: today() }), { done: '등록했어요.' })),
  watch(col('merit_logs'), (s) => {
    const logs = newest(list(s)), sum = new Map();
    for (const l of logs) { const k = `${student(l.grade, l.classNum, l.num)} ${l.name}`; sum.set(k, (sum.get(k) || 0) + Number(l.score)); }
    const sign = (n) => (n > 0 ? `+${n}` : n);
    return [card('🏆 학급 누적 상벌점 순위 (실시간)', table(['학생', '합계'], [...sum].sort((a, b) => b[1] - a[1]).map(([k, n]) => [k, num(sign(n))]))),
      card('📋 부여 내역 로그', table(['날짜', '학생', '사유', '점수', ''], logs.map((l) => [l.date, [l.name, h('div', { cls: 'muted' }, student(l.grade, l.classNum, l.num))], [l.reason, editedLine(l)], num(sign(Number(l.score))), h('div', { cls: 'row' }, btn('고치기', () => editMerit(l), { cls: 'small' }), btn('삭제', () => drop('merit_logs', l.id), { cls: 'small danger', ask: '이 기록을 삭제할까요?' }))])), h('div', { cls: 'row' }, copyBtns('상벌점', () => meritRows(logs)), clearBtn('merit_logs', () => logs, '우리 학교의 상벌점 기록을 모두 지워요.')))];
  }),
];

/* ---------- 내 기록 ---------- */
function records(watch, listen) {
  const slot = h('div', { cls: 'stack' }, empty('불러오는 중…'));
  let key = null;
  listen(col('record_access', state.user.uid), (s) => {
    const now = key = s.val(), got = {};
    if (!now) return slot.replaceChildren(card('📋 내 기록', empty('아직 볼 수 있는 기록이 없어요. 선생님이 구성원 목록에서 본인이 맞는지 확인하면 여기에 보여요.')));
    slot.replaceChildren(empty('불러오는 중…'));
    for (const p of ['merit_logs', 'attendances']) listen(query(col(p), orderByChild('studentKey'), equalTo(now)), (x) => { if (now !== key) return; got[p] = list(x); if (got.merit_logs && got.attendances) show(now, got.merit_logs, got.attendances); });
  });
  const show = (now, logs, days) => {
    const sign = (n) => (n > 0 ? `+${n}` : n), sum = logs.reduce((n, l) => n + Number(l.score), 0), kinds = { 출석: 'ok', 지각: 'warn', 결석: 'bad' };
    const rows = (a) => a.map((d) => [d.date, tag(d.status, kinds[d.status])]);
    days.sort((a, b) => b.date.localeCompare(a.date));
    slot.replaceChildren(card(`📋 ${keyText(now)}`, empty('내 기록이 아니면 선생님께 알려 주세요.')),
      card('⭐ 내 상벌점', h('span', { cls: 'big' }, `${sign(sum)}점`), table(['날짜', '사유', '점수'], newest(logs).map((l) => [l.date, l.reason, num(sign(Number(l.score)))]))),
      card('📝 내 출석', h('div', { cls: 'row' }, Object.entries(kinds).map(([k, c]) => tag(`${k} ${days.filter((d) => d.status === k).length}일`, c))),
        table(['날짜', '상태'], rows(days.filter((d) => d.status !== '출석')), '지각이나 결석이 없어요.'), days.length > 0 && h('details', {}, h('summary', {}, `모든 출석 기록 ${days.length}일`), table(['날짜', '상태'], rows(days)))));
  };
  return slot;
}

/* ---------- 청소 ---------- */
const cleaning = (watch) => [
  card('🧹 구역별 청소 당번표', watch(col('clean_zones'), (s) => table(['구역', '담당', '상태', ''], list(s).map((z) => { const done = z.doneDate === today(); return [z.zone, h('span', {}, z.assignee, ' ', can('leader') && btn('✏️', () => formBox(`${z.zone} 담당`, [field('담당 (비우면 담당 없음)', 'assignee', { maxlength: 40, required: false, value: z.assignee, wide: true })], '저장', (d) => patch('clean_zones', z.id, d), { done: '담당을 고쳤어요.' }), { cls: 'small icon', 'aria-label': `${z.zone} 담당 고치기` })), done ? tag('완료', 'ok') : tag('아직', 'warn'),
    h('div', { cls: 'row' }, btn(done ? '완료 취소' : '완료', () => set(col('clean_zones', `${z.id}/doneDate`), done ? '' : today()), { cls: 'small' }), can('leader') && btn('삭제', () => drop('clean_zones', z.id), { cls: 'small danger', ask: `${z.zone} 구역을 삭제할까요?` }))]; }), '등록된 청소 구역이 없어요.')),
    can('leader') && h('div', {}, btn('오늘 완료 초기화', async () => update(col('clean_zones'), Object.fromEntries(list(await get(col('clean_zones'))).map((z) => [`${z.id}/doneDate`, '']))), { cls: 'small', yes: '초기화', ask: '모든 구역을 아직 안 한 것으로 되돌릴까요?', done: '모두 되돌렸어요.' }))),
  can('leader') && card('🧹 새 청소 구역 등록', form([field('구역', 'zone', { maxlength: 40 }), field('담당', 'assignee', { maxlength: 40 })], '추가', (d) => add('clean_zones', { ...d, doneDate: '' }), { done: '구역을 추가했어요.' })),
];

/* ---------- 학급비 ---------- */
const fundFields = (x) => [field('구분', 'type', { options: ['수입', '지출'], value: x?.type }), field('항목', 'title', { maxlength: 50, value: x?.title }), field('금액(원)', 'amount', { type: 'number', min: 1, max: 100000000, value: x?.amount }), field('메모', 'memo', { required: false, maxlength: 100, value: x?.memo })];
const editFund = (x) => formBox('✏️ 학급비 내역 고치기', [...fundFields(x), field('날짜', 'date', { type: 'date', value: x.date, wide: true })], '저장', (d) => fix('funds', x.id, { ...d, amount: Number(d.amount) }), { done: '내역을 고쳤어요.' });
const funds = (watch) => [
  card('💰 학급 자금 변동 내역 등록', form(fundFields(), '등록',
    (d) => add('funds', { ...d, amount: Number(d.amount), date: today() }), { done: '등록했어요.' })),
  watch(col('funds'), (s) => {
    const a = newest(list(s)), total = (t) => a.filter((x) => x.type === t).reduce((n, x) => n + Number(x.amount), 0);
    return [h('div', { cls: 'grid' }, [['💰 누적 수입', total('수입'), 'green'], ['💸 누적 지출', total('지출'), 'red'], ['🏦 현재 잔액', total('수입') - total('지출'), 'cyan']].map(([t, n, c]) => h('div', { cls: `a-${c}` }, card(t, h('span', { cls: 'big' }, won(n)))))),
      card('📋 자금 내역 장부', table(['날짜', '항목', '금액', ''], a.map((x) => [x.date, [x.title, x.memo && h('div', { cls: 'muted' }, x.memo), editedLine(x)], num(`${x.type === '지출' ? '−' : '+'}${won(x.amount)}`), h('div', { cls: 'row' }, btn('고치기', () => editFund(x), { cls: 'small' }), btn('삭제', () => drop('funds', x.id), { cls: 'small danger', ask: '이 내역을 삭제할까요?' }))])), h('div', { cls: 'row' }, copyBtns('학급비', () => fundRows(a)), clearBtn('funds', () => a, '우리 학교의 수입과 지출 내역을 모두 지워요.')))];
  }),
];

/* ---------- 투표: 누가 투표했는지만 남고 무엇을 골랐는지는 저장하지 않습니다 ---------- */
// scope 가 'class' 면 그 반만, 없거나 'school' 이면 학교 전체가 참여합니다.
const inScope = (v) => v.scope !== 'class' || myClass(v.grade, v.classNum);
// 반장은 자기 반 투표만 만들고, 마감하고, 지웁니다.
const mayVoteAdmin = (v) => anyClass() || (can('leader') && v.scope === 'class' && inScope(v));
const votes = (watch) => [
  watch(col('votes'), (s) => { const a = newest(list(s)).filter((v) => inScope(v) || anyClass()); return a.length ? a.map((v) => {
    const labels = v.optionsData.split('\n').map((o) => o.split('::')[0]), total = v.total || 0, voted = v.voters?.[state.user.uid], open = v.status === 'open';
    return card(v.question, h('div', { cls: 'row' }, tag(v.scope === 'class' ? `${v.grade}학년 ${v.classNum}반` : '학교 전체'), open ? tag('진행 중', 'ok') : tag('마감'), tag(`${total}명 참여`), voted && tag('참여함')),
      labels.map((l, i) => { const n = v.tally?.[`o${i}`] || 0; return open && !voted && inScope(v)
        ? btn(l, () => update(col('votes', v.id), { [`tally/o${i}`]: increment(1), total: increment(1), [`voters/${state.user.uid}`]: true }), { done: '투표했어요.' })
        : h('div', {}, h('div', { cls: 'row between' }, h('span', {}, l), h('span', {}, `${n}표 (${total ? Math.floor((n / total) * 100) : 0}%)`)), h('div', { cls: 'bar' }, h('i', { style: `width:${total ? (n / total) * 100 : 0}%` }))); }),
      mayVoteAdmin(v) && h('div', { cls: 'row' }, open && btn('마감', () => set(col('votes', `${v.id}/status`), 'closed'), { cls: 'small', ask: '투표를 마감할까요? 다시 열 수 없어요.' }), btn('삭제', () => drop('votes', v.id), { cls: 'small danger', ask: '투표와 결과를 삭제할까요?' })));
  }) : card(null, empty('아직 투표가 없어요.')); }),
  can('leader') && card('🗳️ 새 투표 개설', form([field('질문', 'question', { maxlength: 100, wide: true }), field('선택지 (한 줄에 하나, 2~6개)', 'options', { area: true, wide: true }),
    anyClass() ? [field('참여 범위', 'scope', { options: [['school', '학교 전체'], ['class', '한 반만']] }), field('학년 (한 반만일 때)', 'grade', { type: 'number', min: 1, max: 6, value: state.profile.grade }), field('반 (한 반만일 때)', 'classNum', { type: 'number', min: 1, max: 30, value: state.profile.classNum })] : h('p', { cls: 'wide muted' }, `우리 반(${state.profile.grade}학년 ${state.profile.classNum}반) 투표로 만들어요. 학교 전체 투표는 학생회나 선생님이 만들 수 있어요.`)], '만들기', (d) => {
    const o = [...new Set(d.options.split('\n').map((x) => x.replaceAll('::', ':').trim()).filter(Boolean))];
    if (o.length < 2 || o.length > 6) throw new Error('서로 다른 선택지를 2~6개 적어 주세요.');
    return add('votes', { question: d.question, scope: d.scope ?? 'class', grade: String(Number(d.grade ?? state.profile.grade)), classNum: String(Number(d.classNum ?? state.profile.classNum)), status: 'open', date: today(), optionsData: o.map((x) => `${x}::0`).join('\n'), votersData: '', total: 0, tally: { o0: 0, o1: 0, o2: 0, o3: 0, o4: 0, o5: 0 } });
  }, { done: '투표를 만들었어요.' })),
];

/* ---------- 건의함: 건의 기록에는 작성자를 남기지 않고, 본인만 읽는 별도 목록으로 내 건의를 찾습니다 ---------- */
const STATUS = { 접수대기: 'warn', 처리중: '', 완료: 'ok' };
const suggestCard = (x, admin) => card(null, h('div', { cls: 'row between' }, h('span', {}, tag(x.status, STATUS[x.status]), ' ', x.type && tag(x.type)), h('span', { cls: 'muted' }, ymd(new Date(Number(x.id))))), h('p', { cls: 'pre' }, x.content),
  x.comment && h('p', { cls: 'pre' }, h('strong', {}, '답변 '), x.comment),
  admin && form([field('상태', 'status', { options: Object.keys(STATUS), value: x.status }), field('답변', 'comment', { required: false, value: x.comment, maxlength: 1000 })], '저장', (d) => patch('suggestions', x.id, d), { done: '저장했어요.' }),
  admin && h('div', {}, btn('삭제', () => drop('suggestions', x.id), { cls: 'small danger', ask: '이 건의를 삭제할까요?' })));
const suggestions = (watch, listen) => {
  const items = new Map(), counts = h('div', { cls: 'row' }), box = h('div', { cls: 'stack' }), redraw = live(box);
  const draw = () => {
    const a = newest([...items.values()].filter(Boolean));
    counts.replaceChildren(...Object.entries(STATUS).map(([s, k]) => tag(`${s} ${a.filter((x) => x.status === s).length}건`, k)));
    redraw(() => box.replaceChildren(...(a.length ? a.map((x) => suggestCard(x, can('teacher'))) : [card(null, empty(can('teacher') ? '들어온 건의가 없어요.' : '아직 보낸 건의가 없어요.'))])));
  };
  if (can('teacher')) listen(col('suggestions'), (s) => { items.clear(); for (const x of list(s)) items.set(x.id, x); draw(); });
  // 교사가 아니면 자기가 보낸 건의만 번호로 하나씩 읽습니다.
  else listen(col('suggestion_authors', state.user.uid), (s) => { for (const id of Object.keys(s.val() || {})) if (!items.has(id)) { items.set(id, null); listen(col('suggestions', id), (x) => { items.set(id, x.exists() ? { ...x.val(), id } : null); draw(); }); } draw(); });
  return [card(can('teacher') ? '📬 전체 건의' : '📬 내가 보낸 건의', counts, can('teacher') ? h('div', { cls: 'row' },
    copyBtns('건의', () => [['번호', '구분', '내용', '상태', '조치답변'], ...newest([...items.values()].filter(Boolean)).map((x, i) => [i + 1, x.type, x.content, x.status, x.comment])]),
    clearBtn('suggestions', () => [...items.values()].filter(Boolean), '우리 학교의 건의를 답변까지 모두 지워요.')) : empty('나와 교사만 볼 수 있고, 교사에게도 이름은 보이지 않아요. 꼭 필요한 때에는 서비스 관리자가 보낸 사람을 확인할 수 있어요.')),
  !can('teacher') && card('💬 건의하기', empty('선생님 화면에 이름이 보이지 않아요. 내용에 이름을 적으면 누군지 알 수 있으니 주의해 주세요.'), form([field('구분', 'type', { options: [['온라인', '🌐 온라인'], ['오프라인', '📮 오프라인']] }), field('내용', 'content', { area: true, wide: true, maxlength: 3000 })], '보내기', async (d) => {
    const id = newId(), sid = state.profile.schoolId;
    await created(col('suggestions', id), () => update(at('/'), { [`suggestion_authors/${sid}/${state.user.uid}/${id}`]: true, [`suggestions/${sid}/${id}`]: { id, schoolId: sid, type: d.type, studentId: '익명', content: d.content, status: '접수대기', comment: '' } }));
  }, { done: '건의를 보냈어요.' })), box];
};

/* ---------- 질문 ---------- */
const SUBJECTS = ['수학', '영어', '국어', '과학', '사회', '기타'], LEVELS = { 기초: ['🟢', 'ok'], 기본: ['🟡', 'warn'], 심화: ['🔴', 'bad'] };
const filterSel = (label, options, onpick) => h('select', { 'aria-label': label, onchange: (e) => onpick(e.target.value) }, options.map((x) => h('option', { value: x }, x === '전체' ? `${label}: 전체` : x)));
const questions = (watch, listen) => {
  let all = [], level = '전체', subject = '전체';
  const counts = h('div', { cls: 'row' }), box = h('div', { cls: 'stack' }), redraw = live(box);
  const draw = () => {
    counts.replaceChildren(...Object.entries(LEVELS).map(([l, [icon, k]]) => tag(`${icon} ${l} ${all.filter((q) => q.level === l).length}건`, k)));
    const a = newest(all.filter((q) => (level === '전체' || q.level === level) && (subject === '전체' || (SUBJECTS.includes(q.subject) ? q.subject : '기타') === subject)));
    redraw(() => box.replaceChildren(...(a.length ? a.map(one) : [card(null, empty('조건에 맞는 질문이 없어요.'))])));
  };
  const one = (q) => { const ans = Object.entries(q.answers || {}).filter(([, x]) => x.text && (realAi(x.text) || !x.text.startsWith('🤖'))), old = (q.answersData || '').split('\n\n---\n\n').filter(realAi).join('\n\n'); return card(q.title,
    h('div', { cls: 'row' }, tag(q.subject), tag(q.level, LEVELS[q.level]?.[1]), ans.length || old ? tag(`답변 완료 (${ans.length + (old ? 1 : 0)})`, 'ok') : tag('답변 대기', 'warn'), h('span', { cls: 'muted' }, `${q.authorName} · ${q.date}`)), h('p', { cls: 'pre' }, q.content),
    old && h('div', {}, empty('예전 앱에서 저장한 답변'), h('p', { cls: 'pre' }, old)),
    ans.map(([id, x]) => h('div', {}, h('div', { cls: 'row' }, h('strong', {}, x.name), tag(ROLES[x.role]), h('span', { cls: 'muted' }, x.date), (x.uid === state.user.uid || can('teacher')) && btn('삭제', () => remove(col('questions', `${q.id}/answers/${id}`)), { cls: 'small danger', ask: '답변을 삭제할까요?' })), h('p', { cls: 'pre' }, x.text))),
    form([field('답변', 'text', { area: true, wide: true, maxlength: 3000 })], '답변 달기', (d) => push(col('questions', `${q.id}/answers`), { uid: state.user.uid, name: state.profile.displayName, role: state.profile.role, text: d.text, date: today() }), { done: '답변을 달았어요.' }),
    (q.authorUid === state.user.uid || can('teacher')) && h('div', {}, btn('질문 삭제', () => drop('questions', q.id), { cls: 'small danger', ask: '질문과 답변을 모두 삭제할까요?' }))); };
  listen(col('questions'), (s) => { all = list(s); draw(); });
  return [card('🙋 수준별 질문과 답변', counts, h('div', { cls: 'row' }, filterSel('수준', ['전체', ...Object.keys(LEVELS)], (v) => { level = v; draw(); }), filterSel('과목', ['전체', ...SUBJECTS], (v) => { subject = v; draw(); }))),
    card('🙋 질문하기', form([field('과목', 'subject', { options: SUBJECTS }), field('난이도', 'level', { options: Object.keys(LEVELS) }), field('제목', 'title', { maxlength: 80, wide: true }), field('내용', 'content', { area: true, wide: true, maxlength: 3000 })], '질문 올리기',
      (d) => add('questions', { ...d, authorUid: state.user.uid, authorName: state.profile.displayName, status: '답변대기', date: today(), answersData: '', isPublic: true }), { done: '질문을 올렸어요.' })), box];
};

/* ---------- 오답노트: 본인 것만 읽습니다 ---------- */
const wrong = (watch, listen) => {
  let all = [], subject = '전체';
  const count = h('div', { cls: 'row' }), box = h('div', { cls: 'stack' });
  const draw = () => {
    const a = newest(all.filter((x) => subject === '전체' || x.subject === subject));
    count.replaceChildren(tag(`총 등록 오답 ${all.length}건`), ...[...new Set(all.map((x) => x.errorReason).filter(Boolean))].map((r) => tag(`${r} ${all.filter((x) => x.errorReason === r).length}`, 'warn')));
    box.replaceChildren(...(a.length ? a.map((x) => card(x.problemTitle, h('div', { cls: 'row' }, tag(x.subject), x.errorReason && tag(`원인: ${x.errorReason}`, 'warn'), h('span', { cls: 'muted' }, x.date)), h('p', { cls: 'pre' }, x.problemDescription),
      x.studentAnswer && h('p', { cls: 'pre error' }, `❌ 오답: ${x.studentAnswer}`), x.correctAnswer && h('p', { cls: 'pre good' }, `⭕ 정답: ${x.correctAnswer}`),
      realAi(x.aiAnalysis) && [h('h3', {}, '💡 AI 취약점 진단'), h('p', { cls: 'pre' }, x.aiAnalysis)], realAi(x.aiSimilarQuestion) && [h('h3', {}, '📝 AI 추천 유사 연습 문제'), h('p', { cls: 'pre' }, x.aiSimilarQuestion)],
      h('div', {}, btn('삭제', () => drop('wrong_answers', x.id), { cls: 'small danger', ask: '이 오답을 삭제할까요?' })))) : [card(null, empty(subject === '전체' ? '등록된 오답이 없어요.' : `${subject} 과목에 등록된 오답이 없어요.`))]));
  };
  listen(query(col('wrong_answers'), orderByChild('studentUid'), equalTo(state.user.uid)), (s) => { all = list(s); draw(); });
  return [card('📒 오답노트', count, h('div', { cls: 'row' }, filterSel('과목', ['전체', ...SUBJECTS], (v) => { subject = v; draw(); }))),
    card('📝 신규 오답 등록', form([field('과목', 'subject', { options: SUBJECTS }), field('오답 주요 원인', 'errorReason', { options: ['개념 미흡', '계산 실수', '문제 오해', '시간 부족', '공식 암기 부족'] }), field('문제 제목', 'problemTitle', { maxlength: 80, wide: true }), field('문제 내용', 'problemDescription', { area: true, wide: true, maxlength: 3000 }),
      field('내가 적은 오답 (선택)', 'studentAnswer', { required: false, maxlength: 500 }), field('정답 (선택)', 'correctAnswer', { required: false, maxlength: 500 })], '오답 등록하기',
    (d) => add('wrong_answers', { ...d, studentUid: state.user.uid, studentName: state.profile.displayName, date: today(), aiAnalysis: '', aiSimilarQuestion: '' }), { done: '오답을 등록했어요.' })), box];
};

/* ---------- 모둠 프로젝트: 만든 사람과 승인된 모둠원, 교사만 고칩니다 ---------- */
async function removeProject(gid) {
  const sid = state.profile.schoolId, up = { [`project_groups/${sid}/${gid}`]: null };
  for (const name of ['project_tasks', 'project_resources', 'project_evaluations'])
    for (const x of list(await get(query(col(name), orderByChild('gid'), equalTo(gid))))) up[`${name}/${sid}/${x.id}`] = null;
  await update(at('/'), up);
}
// 자기 평가는 빼고, 같은 사람이 같은 팀원을 여러 번 평가했으면 마지막 것만 셉니다. 앱의 fairEvals(Models.kt)와 같습니다.
const evalAt = (x) => (x.evaluatorUid ? Infinity : Number(x.id));
const fairEvals = (evals) => evals.filter((x) => x.evaluatorName !== x.targetMemberName && (x.evaluatorUid || !evals.some((y) => y.evaluatorName === x.evaluatorName && y.targetMemberName === x.targetMemberName && evalAt(y) > evalAt(x))));
// 앱의 기여도 계산(ProjectCollaborationScreen.kt)과 같습니다: 끝낸 할 일 50, 공유 자료 20, 동료 평점 30.
function contributions(names, tasks, files, evals) {
  evals = fairEvals(evals);
  const weight = (x) => Number(x.contributionWeight ?? 3), all = Math.max(1, tasks.reduce((n, x) => n + weight(x), 0));
  const rows = names.map((name) => {
    const mine = tasks.filter((x) => x.assigneeName === name), done = mine.filter((x) => x.status === '완료'), shared = files.filter((x) => x.uploaderName === name).length, ev = evals.filter((x) => x.targetMemberName === name);
    const star = ev.length ? ev.reduce((n, x) => n + (Number(x.responsibilityScore) + Number(x.qualityScore) + Number(x.collaborationScore)) / 3, 0) / ev.length : 5;
    return { name, done: done.length, total: mine.length, shared, star, comments: ev.map((x) => x.comment).filter(Boolean), raw: (done.reduce((n, x) => n + weight(x), 0) / all) * 50 + (shared / Math.max(1, files.length)) * 20 + (star / 5) * 30 };
  });
  const sum = Math.max(1, rows.reduce((n, r) => n + r.raw, 0));
  return rows.map((r) => { const percent = (r.raw / sum) * 100; return { ...r, percent, badge: percent >= 35 ? '🏆 MVP 핵심기여왕' : r.shared >= 2 ? '📊 자료수집 대장' : r.done >= 2 ? '📝 성실 과제이행자' : r.star >= 4.8 ? '🤝 최고 협력자' : '⭐ 열정 팀원' }; });
}
const bar = (percent) => h('div', { cls: 'bar' }, h('i', { style: `width:${percent}%` }));
function projects(watch, listen) {
  let groups = [], tasks = [];
  // 자료와 평가는 모둠원과 교사만 읽습니다. 자기 모둠 것만 하나씩 받습니다.
  const mates = new Map(), inTeam = (g) => can('teacher') || g.ownerUid === state.user.uid || !!g.memberUids?.[state.user.uid];
  const follow = () => {
    for (const [gid, t] of mates) if (!groups.some((g) => g.id === gid && inTeam(g))) { t.stops.forEach((f) => f()); mates.delete(gid); }
    for (const g of groups) if (inTeam(g) && !mates.has(g.id)) {
      const t = { stops: [], project_resources: [], project_evaluations: [] }; mates.set(g.id, t);
      for (const name of ['project_resources', 'project_evaluations']) t.stops.push(listen(query(col(name), orderByChild('gid'), equalTo(g.id)), (s) => { t[name] = list(s); draw(); },
        // 끊긴 사이에 모둠이 아직 서버에 없었으면 거절됩니다. 조금 뒤 한 번 더 물어봅니다.
        (e) => { console.error(e); if (box.isConnected && mates.get(g.id) === t) setTimeout(() => { if (box.isConnected && mates.get(g.id) === t) { t.stops.forEach((f) => f()); mates.delete(g.id); follow(); } }, 3000); }));
    }
  };
  const opened = new Set(); // 자료가 바뀌어 다시 그려도 펼친 칸을 그대로 둡니다.
  const fold = (key, title, ...kids) => h('details', { open: opened.has(key), ontoggle: (e) => { if (e.target.open) opened.add(key); else opened.delete(key); } }, h('summary', {}, title), h('div', { cls: 'stack' }, kids));
  const box = h('div', { cls: 'stack' });
  const redraw = live(box);
  const draw = () => redraw(() => box.replaceChildren(...(groups.length ? newest([...groups]).map((g) => {
    const t = tasks.filter((x) => String(x.projectId) === g.id), done = t.filter((x) => x.status === '완료').length, own = g.ownerUid === state.user.uid || can('teacher');
    const me = state.user.uid, team = g.memberUids || {}, asks = Object.entries(g.joinRequests || {}), edit = own || !!team[me], at_ = (p) => col('project_groups', `${g.id}/${p}`);
    const accept = (uid, name) => { const names = (g.membersData || '').split(',').map((m) => m.trim()).filter(Boolean);
      return patch('project_groups', g.id, { [`memberUids/${uid}`]: name, [`joinRequests/${uid}`]: null, membersData: (names.includes(name) ? names : [...names, name]).join(', ') }); };
    const names = (g.membersData || '').split(',').map((m) => m.trim()).filter(Boolean), docs = mates.get(g.id)?.project_resources || [], marks = mates.get(g.id)?.project_evaluations || [], others = names.filter((n) => n !== state.profile.displayName && n !== team[me]);
    const score = (label, name) => field(label, name, { options: ['5', '4', '3', '2', '1'].map((x) => [x, `${'★'.repeat(x)} ${x}점`]) });
    return card(g.title, h('div', { cls: 'row' }, tag(g.subject), tag(`마감 ${g.dueDate}`, g.dueDate < today() ? 'bad' : 'warn'), tag(`${done}/${t.length} 완료`, 'ok')), empty(`모둠원: ${g.membersData || ''}`), bar(t.length ? (done / t.length) * 100 : 0),
      own && asks.map(([uid, name]) => h('div', { cls: 'row' }, h('span', {}, `${name} 님이 참여를 신청했어요.`), btn('승인', () => accept(uid, name), { cls: 'small', done: '모둠원으로 추가했어요.' }), btn('거절', () => patch('project_groups', g.id, { [`joinRequests/${uid}`]: null }), { cls: 'small danger' }))),
      own && Object.keys(team).length > 0 && h('div', { cls: 'row' }, h('span', { cls: 'muted' }, '함께 고칠 수 있는 회원:'), Object.entries(team).map(([uid, name]) => btn(`${name} ✕`, () => patch('project_groups', g.id, { [`memberUids/${uid}`]: null }), { cls: 'small', 'aria-label': `${name} 내보내기`, ask: `${name} 님을 모둠에서 내보낼까요?` }))),
      !own && h('div', { cls: 'row' }, team[me] ? btn('모둠 나가기', () => remove(at_(`memberUids/${me}`)), { cls: 'small', ask: '모둠에서 나갈까요?' })
        : g.joinRequests?.[me] ? [tag('승인을 기다리는 중', 'warn'), btn('신청 취소', () => remove(at_(`joinRequests/${me}`)), { cls: 'small' })]
          : [h('span', { cls: 'muted' }, '모둠원만 할 일을 고칠 수 있어요.'), btn('참여 신청', () => set(at_(`joinRequests/${me}`), state.profile.displayName), { cls: 'small', done: '참여를 신청했어요. 만든 사람이 승인하면 할 일을 고칠 수 있어요.' })]),
      table(['할 일', '담당', '중요도', '마감', '상태', ''], t.map((x) => [[x.taskName, h('div', { cls: 'muted' }, x.roleCategory)], x.assigneeName, `⭐${x.contributionWeight ?? 3}`, x.dueDate, !edit ? tag(x.status) : h('select', { 'aria-label': `${x.taskName} 상태`, onchange: async (e) => { const b = e.target; if (!(await run(() => patch('project_tasks', x.id, { status: b.value }), '상태를 바꿨어요.'))) b.value = x.status; } }, ['대기', '진행중', '완료'].map((o) => h('option', { selected: o === x.status }, o))), (own || (edit && x.createdBy === me)) && btn('삭제', () => drop('project_tasks', x.id), { cls: 'small danger', ask: `할 일을 삭제할까요?\n\n${x.taskName}` })]), '아직 할 일이 없어요.'),
      edit && form([field('할 일', 'taskName', { maxlength: 60 }), field('담당', 'assigneeName', { options: (g.membersData || '').split(',').map((m) => m.trim()).filter(Boolean) }), field('역할', 'roleCategory', { options: ['총괄/리더', '자료조사', 'PPT제작', '발표', '보고서작성', '기타'] }), field('마감', 'dueDate', { type: 'date', value: g.dueDate }), field('중요도', 'contributionWeight', { options: ['1', '2', '3', '4', '5'].map((x) => [x, `⭐ ${x}`]), value: '3' })], '할 일 추가',
        (d) => add('project_tasks', { ...d, createdBy: me, gid: g.id, projectId: Number(g.id), status: '대기', contributionWeight: Number(d.contributionWeight) }), { done: '할 일을 추가했어요.' }),
      fold(`${g.id}-progress`, '📅 팀원별 진행 현황', names.map((m) => { const mine = t.filter((x) => x.assigneeName === m), ok = mine.filter((x) => x.status === '완료').length, pc = mine.length ? Math.floor((ok / mine.length) * 100) : 0;
        return h('div', {}, h('div', { cls: 'row between' }, h('span', {}, `👤 ${m}`), h('span', { cls: 'muted' }, `${ok} / ${mine.length}건 완료 (${pc}%)`)), bar(pc)); })),
      !edit && empty('🔒 자료와 평가는 모둠원과 교사만 볼 수 있어요.'),
      edit && fold(`${g.id}-files`, `📂 자료 & 링크 공유함 (${docs.length})`, docs.length ? newest([...docs]).map((x) => h('div', {}, h('div', { cls: 'row' }, h('strong', {}, x.title), tag(x.resourceType), h('span', { cls: 'muted' }, `${x.uploaderName} · ${x.date}`)),
        /^https?:\/\//i.test(x.linkOrContent) ? h('a', { href: x.linkOrContent, target: '_blank', rel: 'noopener noreferrer' }, x.linkOrContent) : h('p', { cls: 'pre' }, x.linkOrContent),
        h('div', { cls: 'row' }, btn('복사하기', () => navigator.clipboard.writeText(x.linkOrContent), { cls: 'small', done: '복사했어요.' }), edit && btn('삭제', () => drop('project_resources', x.id), { cls: 'small danger', ask: '이 자료를 삭제할까요?' })))) : empty('공유된 자료가 없어요.'),
        edit && form([field('자료 제목', 'title', { maxlength: 80 }), field('자료 구분', 'resourceType', { options: ['참고자료/링크', '보고서초안', '발표자료', '회의록'] }), field('웹 주소나 내용', 'linkOrContent', { area: true, wide: true, maxlength: 3000 })], '자료 공유하기',
          (d) => add('project_resources', { ...d, gid: g.id, projectId: Number(g.id), uploaderName: state.profile.displayName, date: today() }), { done: '자료를 공유했어요.' })),
      edit && fold(`${g.id}-score`, '📊 기여도 & 상호평가', contributions(names, t, docs, marks).map((r) => h('div', {}, h('div', { cls: 'row between' }, h('strong', {}, `👤 ${r.name}`), h('span', {}, tag(r.badge, 'ok'), ` 기여도 ${r.percent.toFixed(1)}%`)), bar(r.percent),
        h('span', { cls: 'muted' }, `📌 과제 완료 ${r.done}/${r.total}건 · 📂 자료 공유 ${r.shared}건 · ⭐ 동료 평점 ${r.star.toFixed(1)}`), r.comments.map((c) => h('p', { cls: 'pre' }, `💬 ${c}`)))),
        edit && (others.length ? empty('팀원마다 평가 하나만 남아요. 다시 내면 새 평가로 바뀌어요.') : empty('평가할 다른 팀원이 없어요.')), edit && others.length > 0 && form([field('평가할 팀원', 'targetMemberName', { options: others }), score('책임감 & 약속 준수', 'responsibilityScore'), score('성과물 완성도', 'qualityScore'), score('소통 및 협력', 'collaborationScore'), field('한 줄 피드백 (선택, 모둠원과 교사가 볼 수 있어요)', 'comment', { required: false, maxlength: 300, wide: true })], '상호평가 제출하기',
          (d) => set(col('project_evaluations', `${g.id}_${me}_${d.targetMemberName.replace(/[.#$[\]/]/g, '_')}`), { schoolId: state.profile.schoolId, gid: g.id, projectId: Number(g.id), evaluatorUid: me, evaluatorName: state.profile.displayName, targetMemberName: d.targetMemberName, responsibilityScore: Number(d.responsibilityScore), qualityScore: Number(d.qualityScore), collaborationScore: Number(d.collaborationScore), comment: d.comment, date: today() }), { done: '평가를 제출했어요.' })),
      own && h('div', {}, btn('프로젝트 삭제', () => removeProject(g.id), { cls: 'small danger', ask: '프로젝트와 할 일, 자료, 평가를 모두 삭제할까요?' })));
  }) : [card(null, empty('아직 프로젝트가 없어요.'))])));
  listen(col('project_groups'), (s) => { groups = list(s); follow(); draw(); });
  listen(col('project_tasks'), (s) => { tasks = list(s); draw(); });
  return [box, card('🤝 프로젝트 만들기', form([field('제목', 'title', { maxlength: 60 }), field('과목', 'subject', { maxlength: 20 }), field('마감일', 'dueDate', { type: 'date' }), field('모둠원 (쉼표로 구분)', 'membersData', { maxlength: 300, wide: true })], '만들기',
    (d) => add('project_groups', { ...d, status: '진행중', createdAt: today(), ownerUid: state.user.uid }), { done: '프로젝트를 만들었어요.' }))];
}

/* ---------- 자리 배치 ---------- */
// 반마다 한 벌을 저장하고, 그 반 학생은 보기만 합니다. 섞은 자리는 저장을 눌러야 바뀝니다.
function seats(watch, listen) {
  const saved = new Map(); let draft = null;
  const grid = h('div', { cls: 'seats' }), info = h('p', { cls: 'muted' }), tools = h('div', { cls: 'row' }), edit = can('leader');
  const names = field('이름 (쉼표나 줄바꿈으로 구분)', 'names', { area: true, wide: true, maxlength: 4000 }), area = names.querySelector('textarea');
  const cols = field('한 줄에 앉는 수', 'cols', { type: 'number', min: 1, max: 10, value: 5 });
  const draw = () => {
    const now = saved.get(classKey()), v = draft || now;
    grid.style.gridTemplateColumns = v ? `repeat(${Number(v.cols)}, minmax(64px, 1fr))` : '';
    grid.replaceChildren(...(v ? v.names.split('\n').map((x) => h('div', {}, x)) : []));
    info.textContent = draft ? '아직 저장하지 않았어요. 저장하면 이 반 모두가 볼 수 있어요.' : now ? `${new Date(now.savedAt).toLocaleDateString('ko-KR', { dateStyle: 'medium' })}에 저장한 자리예요.` : now === null ? '저장된 자리 배치가 없어요.' : '불러오는 중…';
    tools.replaceChildren(...[draft && btn('이 자리로 저장', async () => { await set(col('seats', classKey()), { schoolId: state.profile.schoolId, names: draft.names, cols: draft.cols, savedAt: Date.now() }); draft = null; draw(); }, { cls: 'small ok', done: '자리 배치를 저장했어요.' }),
      draft && btn('취소', () => { draft = null; draw(); }, { cls: 'small plain' }),
      edit && !draft && now && btn('지우기', () => drop('seats', classKey()), { cls: 'small danger', ask: `${G()} ${C()} 자리 배치를 지울까요?` })].filter(Boolean));
  };
  const open = () => {
    const key = classKey(); draft = null; area.value = saved.get(key)?.names || ''; draw();
    if (!saved.has(key)) { saved.set(key, undefined); listen(col('seats', key), (s) => { const before = saved.get(key)?.names || ''; saved.set(key, s.val()); if (key !== classKey()) return; if (area.value === before) area.value = s.val()?.names || ''; draw(); }); }
  };
  const picker = classPicker(open, !anyClass()); open();
  return [edit && card('🪑 자리 배치표 제어', picker, form([names, cols], '무작위로 섞기', (d) => {
    const a = d.names.split(/[,\n]+/).map((x) => x.trim()).filter(Boolean);
    if (!a.length) throw new Error('이름을 한 명 이상 적어 주세요.');
    for (let i = a.length - 1; i > 0; i--) { const j = crypto.getRandomValues(new Uint32Array(1))[0] % (i + 1); [a[i], a[j]] = [a[j], a[i]]; }
    draft = { names: a.join('\n'), cols: Number(d.cols) }; draw();
  }, { keep: true })), card('🪑 배치 레이아웃 (위가 칠판 쪽)', !edit && picker, info, tools, grid)];
}

/* ---------- 분실물 ---------- */
// 목록에는 작은 사진(photoBase64)만 두고, 큰 사진은 lost_photos 에 따로 두어 누를 때만 받습니다.
async function shrink(file) {
  if (!file?.size) return ['', ''];
  const img = await createImageBitmap(file).catch(() => { throw new Error('사진을 읽을 수 없어요. JPG나 PNG로 올려 주세요.'); });
  return [[900, 0.75], [240, 0.6]].map(([max, quality]) => {
    const k = Math.min(1, max / Math.max(img.width, img.height)), c = h('canvas', { width: Math.max(1, Math.round(img.width * k)), height: Math.max(1, Math.round(img.height * k)) });
    c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
    return c.toDataURL('image/jpeg', quality).split(',')[1];
  });
}
const jpg = (b64) => `data:image/jpeg;base64,${b64.replace(/^data:[^,]*,/, '')}`;
async function bigPhoto(x) {
  const full = (await get(col('lost_photos', x.id))).val();
  if (!full) throw new Error('큰 사진을 찾을 수 없어요.');
  const d = h('dialog', { 'aria-label': `${x.name} 사진`, onclose: () => d.remove() }, h('h2', {}, x.name), h('img', { cls: 'photo full', alt: `${x.name} 큰 사진`, src: jpg(full) }), h('div', { cls: 'row' }, h('button', { type: 'button', cls: 'plain', onclick: () => d.close() }, '닫기')));
  document.body.append(d); d.showModal();
}
const dropLost = (x) => update(at('/'), Object.fromEntries(['lost_items', 'lost_photos'].map((n) => [`${n}/${state.profile.schoolId}/${x.id}`, null])));
let lostRows = [];
const lost = (watch) => [
  anyClass() && h('div', {}, clearBtn('lost_items', () => lostRows, '우리 학교의 분실물 기록과 사진을 모두 지워요.', () => Object.fromEntries(lostRows.map((x) => [`lost_photos/${state.profile.schoolId}/${x.id}`, null])))),
  watch(col('lost_items'), (s) => { const a = lostRows = newest(list(s)); return a.length ? h('div', { cls: 'grid' }, a.map((x) => card(x.name,
    x.photoBase64 && (x.hasPhoto ? btn(h('img', { cls: 'photo', alt: `${x.name} 사진 크게 보기`, src: jpg(x.photoBase64) }), () => bigPhoto(x), { cls: 'thumb' }) : h('img', { cls: 'photo', alt: `${x.name} 사진`, src: jpg(x.photoBase64) })),
    h('div', { cls: 'row' }, x.status === '찾아감' ? tag('찾아감', 'ok') : tag('보관중', 'warn'), h('span', { cls: 'muted' }, `${x.location} · ${x.date}`), x.claimant && h('span', { cls: 'good' }, `찾아간 사람: ${x.claimant}`)),
    can('leader') && h('div', { cls: 'row' }, x.status !== '찾아감' && btn('찾아감 처리', async () => { const n = await askBox('찾아간 사람 이름을 적어 주세요.', { input: true, yes: '찾아감 처리' }); if (n) await patch('lost_items', x.id, { status: '찾아감', claimant: n }); }, { cls: 'small' }), btn('삭제', () => dropLost(x), { cls: 'small danger', ask: '이 분실물을 삭제할까요?' })))))
    : card(null, empty('등록된 분실물이 없어요.')); }),
  card('📥 분실물 습득 등록', form([field('물건', 'name', { maxlength: 40 }), field('주운 곳', 'location', { maxlength: 40 }), field('주운 날', 'date', { type: 'date', value: today(), max: today() }), field('사진 (선택)', 'photo', { type: 'file', accept: 'image/*', required: false })], '등록',
    async (d) => {
      const [full, small] = await shrink(d.photo), id = newId(), sid = state.profile.schoolId;
      await created(col('lost_items', id), () => update(at('/'), { [`lost_items/${sid}/${id}`]: { id, schoolId: sid, name: d.name, location: d.location, date: d.date, status: '보관중', claimant: '', photoBase64: small, hasPhoto: !!full, fileName: '', fileDataBase64: '' }, ...(full && { [`lost_photos/${sid}/${id}`]: full }) }));
    }, { done: '등록했어요.' })),
];

/* ---------- 구성원 ---------- */
// 학생은 자기 학년과 반을 바꿀 수 없으므로 교사가 여기서 바꿉니다.
const editClass = (u) => { const n = (label, name, max) => field(label, name, { type: 'number', min: 1, max, value: u[name] || 1 });
  formBox(`✏️ ${u.displayName} 학년·반·번호`, [n('학년', 'grade', 6), n('반', 'classNum', 30), n('번호', 'num', 60)], '저장', (d) => update(at(`users/${u.id}`), Object.fromEntries(['grade', 'classNum', 'num'].map((k) => [k, String(Number(d[k]))]))), { done: '학년과 반을 바꿨어요.' }); };
// 번호와 이름은 학생이 스스로 고칠 수 있으므로, 교사가 본인이 맞는지 확인한 기록만 열어 줍니다.
const profileKey = (u) => studentKey(classOf({ ...u, name: u.displayName }));
const openRecords = (u, now, access) => formBox(`📋 ${u.displayName} 님에게 보여 줄 기록`, [h('p', { cls: 'wide muted' }, '이 학생이 맞는지 꼭 확인해 주세요. 출석 명단과 상벌점에 적은 이름과 똑같아야 기록이 보여요.'),
  ...[['학년', 'grade', 6], ['반', 'classNum', 30], ['번호', 'num', 60]].map(([label, name, max]) => field(label, name, { type: 'number', min: 1, max, value: (now ? splitKey(now) : u)[name] || 1 })), field('이름', 'name', { maxlength: 30, value: now ? splitKey(now).name : u.displayName })], '기록 열기', (d) => {
    const k = studentKey(classOf(d));
    if (Object.entries(access).some(([id, v]) => id !== u.id && v === k)) throw new Error('다른 회원에게 이미 열어 준 기록이에요. 번호와 이름을 확인해 주세요.');
    return set(col('record_access', u.id), k);
  }, { done: '기록을 열었어요. 이 학생은 자기 상벌점과 출석을 볼 수 있어요.' });
function members(watch, listen) {
  let users = null, given = null, word = '';
  const slot = h('div', { cls: 'stack' }, empty('불러오는 중…'));
  const draw = () => {
    if (!users || !given) return;
    // 학교를 떠난 사람에게 남은 권한은 세지 않습니다.
    const access = Object.fromEntries(Object.entries(given).filter(([id]) => users.some((u) => u.id === id)));
    // 같은 번호와 이름을 쓰는 회원이 둘이면 누가 진짜인지 모르므로 한꺼번에 열지 않습니다.
    const pupils = users.filter((u) => u.role !== 'teacher'), keys = [...pupils.filter((u) => !access[u.id]).map(profileKey), ...Object.values(access)];
    const ready = pupils.filter((u) => !access[u.id] && keys.filter((k) => k === profileKey(u)).length === 1);
    const found = users.filter((u) => (u.displayName || '').includes(word)).sort(byClass);
    slot.replaceChildren(found.length ? memberTable(found, access) : empty('이름이 맞는 구성원이 없어요.'), ready.length ? h('div', {}, btn(`아직 안 연 학생 ${ready.length}명 기록 열기`, () => update(col('record_access'), Object.fromEntries(ready.map((u) => [u.id, profileKey(u)]))), { cls: 'small', yes: '모두 맞아요', done: '기록을 열었어요.',
      ask: `학생에게 자기 상벌점과 출석을 보여 줄까요?\n번호와 이름이 본인이 맞는지 확인해 주세요.\n\n${ready.map((u) => keyText(profileKey(u))).join('\n')}` })) : '');
  };
  listen(query(at('users'), orderByChild('schoolId'), equalTo(state.profile.schoolId)), (s) => { users = list(s); draw(); });
  listen(col('record_access'), (s) => { given = s.val() || {}; draw(); });
  return card(null, h('input', { type: 'search', placeholder: '이름 검색', 'aria-label': '이름 검색', oninput: (e) => { word = e.target.value.trim(); draw(); } }), slot);
}
// 교사가 먼저, 그다음 학년, 반, 번호 순서입니다.
const byClass = (a, b) => Number(b.role === 'teacher') - Number(a.role === 'teacher') || a.grade - b.grade || a.classNum - b.classNum || a.num - b.num || (a.displayName || '').localeCompare(b.displayName || '', 'ko');
const changeRole = async (u, box) => {
  const role = box.value;
  const yes = await askBox(`${u.displayName} 님의 역할을 '${ROLES[u.role]}'에서 '${ROLES[role]}'(으)로 바꿀까요?${role === 'teacher' ? '\n\n교사는 모든 기록을 보고 지울 수 있고, 다른 사람의 역할도 바꿀 수 있어요.' : ''}`, { yes: '바꾸기', danger: role === 'teacher' });
  if (!yes || !(await run(async () => update(at('/'), { [`users/${u.id}/role`]: role, ...(await (role === 'teacher' ? takeOver(null, u.id) : takeOver(u.id))) }), '역할을 바꿨어요.'))) box.value = u.role;
};
const memberTable = (users, access) => table(['이름', '학년·반·번호', '역할', '기록 보기', ''], users.map((u) => {
  const me = u.id === state.user.uid, now = access[u.id];
  return [u.displayName, u.role === 'teacher' ? '–' : h('span', {}, student(u.grade, u.classNum, u.num), ' ', btn('✏️', () => editClass(u), { cls: 'small icon', 'aria-label': `${u.displayName} 학년과 반 바꾸기` })), me ? tag('나 · 교사') : h('select', { 'aria-label': `${u.displayName} 역할`, onchange: (e) => changeRole(u, e.target) }, Object.entries(ROLES).map(([k, t]) => h('option', { value: k, selected: k === u.role }, t))),
    u.role === 'teacher' ? '–' : h('div', { cls: 'row' }, btn(now ? `✓ ${keyText(now)}` : '열기', () => openRecords(u, now, access), { cls: 'small', 'aria-label': `${u.displayName} 기록 보기 정하기` }), now && btn('닫기', () => drop('record_access', u.id), { cls: 'small plain', yes: '닫기', ask: `${u.displayName} 님이 자기 기록을 못 보게 할까요?\n\n기록은 지워지지 않아요.`, done: '기록을 닫았어요.' })),
    !me && btn('내보내기', () => removeMember(u), { cls: 'small danger' })];
}));

// 이름, 순서, 색은 앱의 메뉴(MainActivity.kt)와 같습니다.
export const PAGES = {
  home: { title: '🏠 홈', accent: 'green', draw: home },
  notices: { title: '📢 공지사항', accent: 'amber', draw: notices },
  timetable: { title: '📅 학급 시간표', accent: 'red', draw: timetable },
  plans: { title: '🗓️ 숙제·시험 일정', accent: 'magenta', draw: plans },
  wrong: { title: '📒 오답노트', accent: 'purple', draw: wrong },
  questions: { title: '🙋 실시간 수준별 Q&A 매칭', accent: 'cyan', draw: questions },
  projects: { title: '🤝 모둠 프로젝트 & 기여도', accent: 'cyan', draw: projects },
  rentals: { title: '📦 대여 대장', accent: 'cyan', draw: rentals },
  suggestions: { title: '💬 익명 건의', accent: 'magenta', draw: suggestions },
  uniform: { title: '🧥 교복 점검', accent: 'amber', role: 'leader', draw: checkPage('uniform_checks', [['착용', 'ok'], ['미착용', 'bad']]) },
  attendance: { title: '📝 출석 점검', accent: 'green', role: 'leader', draw: checkPage('attendances', [['출석', 'ok'], ['지각', 'warn'], ['결석', 'bad']]) },
  merits: { title: '⭐ 상벌점 가감', accent: 'purple', role: 'teacher', draw: merits },
  records: { title: '📋 내 기록', accent: 'cyan', notFor: 'teacher', draw: records },
  cleaning: { title: '🧹 청소 당번', accent: 'red', draw: cleaning },
  funds: { title: '💰 학급 장부', accent: 'cyan', role: 'staff', draw: funds },
  votes: { title: '🗳️ 투표 안건', accent: 'magenta', draw: votes },
  seats: { title: '🪑 자리 배치', accent: 'amber', draw: seats },
  lost: { title: '🔍 분실물 보관', accent: 'green', draw: lost },
  members: { title: '👥 구성원', accent: 'amber', role: 'teacher', draw: members },
};
