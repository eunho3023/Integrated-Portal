import { at, col, add, patch, drop, list, newId, state, can, ROLES, set, update, remove, push, get, increment } from './db.js';
import { query, orderByChild, equalTo } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-database.js';
import { h, card, form, field, btn, tag, table, empty, num, won, ymd, run, live } from './ui.js';
import { meals } from './neis.js';

const newest = (a) => a.sort((x, y) => Number(y.id) - Number(x.id));
const today = () => ymd();
const DAYS = ['월', '화', '수', '목', '금'];
// 앱의 명단은 "1학년"/"1반", 시간표는 "1"/"1" 형식이라 그대로 맞춥니다.
const pickClass = { grade: null, cls: null };
function classPicker(onchange) {
  pickClass.grade ??= state.profile.grade || '1'; pickClass.cls ??= state.profile.classNum || '1';
  const sel = (key, max, unit) => h('select', { 'aria-label': unit, onchange: (e) => { pickClass[key] = e.target.value; onchange(); } },
    Array.from({ length: max }, (_, i) => h('option', { value: i + 1, selected: String(i + 1) === pickClass[key] }, `${i + 1}${unit}`)));
  return h('div', { cls: 'row' }, sel('grade', 6, '학년'), sel('cls', 20, '반'));
}
const G = () => `${pickClass.grade}학년`, C = () => `${pickClass.cls}반`;
const student = (g, c, n) => `${String(g).replace('학년', '')}학년 ${String(c).replace('반', '')}반 ${n}번`;
const person = () => [field('학년', 'grade', { type: 'number', min: 1, max: 6, value: state.profile.grade }), field('반', 'classNum', { type: 'number', min: 1, max: 30, value: state.profile.classNum }), field('번호', 'num', { type: 'number', min: 1, max: 60 }), field('이름', 'name', { maxlength: 30 })];
const classOf = (d) => ({ grade: `${Number(d.grade)}학년`, classNum: `${Number(d.classNum)}반`, num: String(Number(d.num)), name: d.name });

/* ---------- 홈 ---------- */
function mealCard() {
  const s = state.school;
  if (!s.neisCode) return card('급식', empty('이 학교는 교육청 정보와 연결되지 않아 급식을 볼 수 없어요.'));
  const out = h('div', { cls: 'grid' });
  const load = async (date) => {
    out.replaceChildren(empty('불러오는 중…'));
    try {
      const m = await meals(s, date);
      if (input.value !== date) return;
      out.replaceChildren(...(m.length ? m.map((x) => h('div', {}, h('h3', {}, x.type), x.dishes.map((d) => h('div', {}, d)), empty(x.kcal))) : [empty('이날은 등록된 급식이 없어요.')]));
    } catch (e) { out.replaceChildren(h('p', { cls: 'error' }, e.message)); }
  };
  const input = h('input', { type: 'date', value: today(), 'aria-label': '급식 날짜', onchange: () => input.value && load(input.value) });
  load(today());
  return card('급식', h('div', { cls: 'row' }, input), out);
}
const home = (watch) => [
  can('teacher') && card('초대 코드', h('div', { cls: 'row between' }, h('span', { cls: 'big' }, state.school.inviteCode),
    btn('코드 복사', () => navigator.clipboard.writeText(state.school.inviteCode), { done: '복사했어요.' })), empty('학생에게 이 코드를 알려 주세요. 가입한 뒤 구성원 메뉴에서 역할을 바꿀 수 있어요.')),
  mealCard(),
  h('div', { cls: 'grid' },
    card('오늘 시간표', watch(col('timetables'), (s) => {
      const d = '일월화수목금토'[new Date().getDay()];
      const rows = list(s).filter((t) => t.grade === state.profile.grade && t.classNum === state.profile.classNum && t.dayOfWeek === d).sort((a, b) => a.period - b.period);
      return rows.length ? rows.map((t) => h('div', { cls: 'row between' }, h('span', {}, `${t.period}교시`), h('strong', {}, t.subject))) : empty('오늘 등록된 수업이 없어요.');
    })),
    card('진행 중인 투표', watch(col('votes'), (s) => { const v = newest(list(s)).filter((x) => x.status === 'open' && inScope(x)); return v.length ? v.slice(0, 5).map((x) => h('a', { href: '#votes' }, x.question)) : empty('진행 중인 투표가 없어요.'); })),
    card('대여 중인 물품', watch(col('rentals'), (s) => { const r = list(s).filter((x) => x.status === '대여중'); const late = r.filter((x) => x.returnDate && x.returnDate < today()).length; return [h('span', { cls: 'big' }, `${r.length}건`), late ? tag(`반납일 지남 ${late}건`, 'bad') : null]; }))),
];

/* ---------- 시간표 ---------- */
function timetable(watch, listen) {
  let rows = null;
  const slot = h('div', { cls: 'stack' });
  // 연결은 한 번만 만들고, 반을 바꾸면 받아 둔 자료로 화면만 다시 그립니다.
  const draw = () => {
    if (!rows) return slot.replaceChildren(empty('불러오는 중…'));
    const map = Object.fromEntries(rows.filter((t) => t.grade === pickClass.grade && t.classNum === pickClass.cls).map((t) => [`${t.dayOfWeek}${t.period}`, t]));
    slot.replaceChildren(h('div', { cls: 'scroll' }, h('table', { cls: 'tt' }, h('thead', {}, h('tr', {}, h('th', {}, '교시'), DAYS.map((d) => h('th', {}, d)))),
      h('tbody', {}, [1, 2, 3, 4, 5, 6, 7].map((p) => h('tr', {}, h('th', {}, p), DAYS.map((d) => { const t = map[d + p]; return h('td', {}, t ? [h('strong', {}, t.subject), t.teacherName && h('div', { cls: 'muted' }, t.teacherName)] : '–'); })))))));
  };
  const picker = classPicker(draw); draw();
  listen(col('timetables'), (s) => { rows = list(s); draw(); });
  return [card(null, picker, slot), can('leader') && card('수업 입력', empty('위에서 고른 반에 저장돼요. 과목을 비우면 그 칸을 지워요.'), form([
    field('요일', 'day', { options: DAYS }), field('교시', 'period', { options: ['1', '2', '3', '4', '5', '6', '7'] }),
    field('과목', 'subject', { required: false, maxlength: 20 }), field('선생님', 'teacherName', { required: false, maxlength: 20 }), field('교실', 'classroom', { required: false, maxlength: 20 })],
  '저장', (d) => { const id = `${state.profile.schoolId}-${pickClass.grade}-${pickClass.cls}-${d.day}-${d.period}`;
    return d.subject ? add('timetables', { grade: pickClass.grade, classNum: pickClass.cls, dayOfWeek: d.day, period: Number(d.period), subject: d.subject, teacherName: d.teacherName, classroom: d.classroom }, id) : drop('timetables', id); }, { done: '시간표를 저장했어요.' }))];
}

/* ---------- 대여 ---------- */
function rentals(watch, listen) {
  let stocks = [], rents = [], word = '', only = '대여중';
  const stockBox = h('div', { cls: 'stack' }), rentBox = h('div', { cls: 'stack' }), itemSel = h('select', { name: 'item', required: true });
  const out = (name) => rents.filter((r) => r.item === name && r.status === '대여중').length;
  const draw = () => {
    stockBox.replaceChildren(table(['물품', '남은 수량', ''], stocks.map((s) => [s.itemName, num(`${s.totalQty - out(s.itemName)} / ${s.totalQty}`),
      can('leader') && btn('삭제', () => { if (out(s.itemName)) throw new Error('빌려준 물품이 있어요. 모두 반납받은 뒤 삭제해 주세요.'); return drop('item_stocks', s.id); }, { cls: 'small danger', ask: `${s.itemName} 물품을 삭제할까요?` })]), '등록된 물품이 없어요.'));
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
  listen(col('rentals'), (s) => { rents = list(s); draw(); });
  const week = new Date(); week.setDate(week.getDate() + 7);
  return [
    can('leader') && card('대여 등록', form([...person(), h('label', {}, '물품', itemSel), field('반납 예정일', 'returnDate', { type: 'date', value: ymd(week) })], '대여 등록', (d) => {
      const s = stocks.find((x) => x.itemName === d.item);
      if (!s || s.totalQty - out(d.item) <= 0) throw new Error('남은 물품이 없어요.');
      const id = newId();
      return move(d.item, 1, { [id]: { id, schoolId: state.profile.schoolId, ...classOf(d), item: d.item, rentDate: today(), returnDate: d.returnDate, status: '대여중' } });
    }, { done: '대여를 등록했어요.' })),
    card('대여 기록', h('div', { cls: 'row' }, h('input', { type: 'search', placeholder: '이름이나 물품 검색', 'aria-label': '검색', oninput: (e) => { word = e.target.value.trim(); draw(); } }),
      h('select', { 'aria-label': '상태', onchange: (e) => { only = e.target.value; draw(); } }, ['대여중', '반납완료', '전체'].map((x) => h('option', {}, x)))), rentBox),
    card('물품 재고', stockBox, can('leader') && form([field('물품 이름', 'itemName', { maxlength: 30, pattern: '[^.#$\\[\\]\\/]+', title: '. # $ [ ] / 는 쓸 수 없어요' }), field('전체 수량', 'totalQty', { type: 'number', min: 1, max: 9999 })], '추가·수량 변경',
      (d) => {
        const id = `${state.profile.schoolId}-${d.itemName}`;
        if (Number(d.totalQty) < out(d.itemName)) throw new Error(`지금 ${out(d.itemName)}개를 빌려줬어요. 그보다 적게 줄일 수 없어요.`);
        return patch('item_stocks', id, { id, schoolId: state.profile.schoolId, itemName: d.itemName, totalQty: Number(d.totalQty) });
      }, { done: '물품을 저장했어요.' })),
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
const checkPage = (name, states) => (watch, listen) => {
  let roster = null, backups = [], checks = [], date = today();
  const inClass = (r) => r.grade === G() && r.classNum === C();
  const box = h('div', { cls: 'stack' }), undo = h('div');
  const mine = () => (roster || []).filter((r) => inClass(r) && r.name).sort((a, b) => a.num - b.num);
  const found = (n) => checks.find((c) => c.grade === G() && c.classNum === C() && c.num === String(n) && c.date === date);
  const mark = (r, status) => add(name, { grade: G(), classNum: C(), num: String(r.num), name: r.name, status, date }, found(r.num)?.id && Number(found(r.num).id));
  const draw = () => {
    const rows = mine();
    const count = (s) => rows.filter((r) => found(r.num)?.status === s).length;
    box.replaceChildren(h('div', { cls: 'row' }, states.map(([s, k]) => tag(`${s} ${count(s)}`, k)), tag(`미확인 ${rows.filter((r) => !found(r.num)).length}`)),
      rows.length ? h('div', {}, btn(`남은 학생 모두 ${states[0][0]}`, () => Promise.all(mine().filter((r) => !found(r.num)).map((r) => mark(r, states[0][0]))), { cls: 'small', done: '저장했어요.' })) : '',
      table(['번호', '이름', '상태'], rows.map((r) => [r.num, r.name, h('div', { cls: 'row' }, states.map(([s]) => btn(s, () => mark(r, s), { cls: 'small', 'aria-pressed': String(found(r.num)?.status === s) })))]), '이 반의 명단이 없어요. 아래에서 이름을 먼저 등록해 주세요.'));
    const b = backups.find(inClass);
    undo.replaceChildren(b ? h('div', { cls: 'row' }, btn('이전 명단으로 되돌리기', () => { const x = backups.find(inClass); return saveRoster(x.names.split('\n'), '이전 명단으로 되돌릴까요?'); }, { cls: 'small', done: '이전 명단으로 되돌렸어요.' }),
      h('span', { cls: 'muted' }, `${new Date(b.savedAt).toLocaleString('ko-KR', { dateStyle: 'medium', timeStyle: 'short' })}에 바꾸기 전 명단`)) : '');
  };
  // 바뀌는 학생을 먼저 보여주고, 지금 명단을 남겨 둔 채 한 번에 바꿉니다.
  const saveRoster = (names, title) => {
    if (!roster) throw new Error('명단을 불러오는 중이에요. 잠시 뒤 다시 해 주세요.');
    const now = []; for (const r of mine()) now[r.num - 1] = r.name;
    const before = Array.from(now, (n) => n || ''), next = names.map((n) => n.trim());
    while (next.length && !next.at(-1)) next.pop();
    if (!next.length) throw new Error('이름을 한 명 이상 적어 주세요.');
    if (before.join('\n') === next.join('\n')) throw new Error('지금 명단과 같아요.');
    if (!confirm(`${G()} ${C()} ${title}\n\n${rosterDiff(before, next)}`)) throw new Error('명단을 바꾸지 않았어요.');
    const sid = state.profile.schoolId, up = {}, key = `${G()}-${C()}`;
    for (const r of roster.filter(inClass)) up[`roster_names/${sid}/${r.id}`] = null;
    next.forEach((n, i) => { const id = `${sid}-${key}-${i + 1}`; if (n) up[`roster_names/${sid}/${id}`] = { id, schoolId: sid, grade: G(), classNum: C(), num: i + 1, name: n }; });
    if (before.length) up[`roster_backups/${sid}/${key}`] = { schoolId: sid, grade: G(), classNum: C(), names: before.join('\n'), savedAt: Date.now() };
    return update(at('/'), up);
  };
  const picker = classPicker(draw);
  picker.append(h('input', { type: 'date', value: date, max: today(), 'aria-label': '날짜', onchange: (e) => { if (e.target.value) { date = e.target.value; draw(); } } }));
  listen(col('roster_names'), (s) => { roster = list(s); draw(); });
  listen(col('roster_backups'), (s) => { backups = list(s); draw(); });
  listen(col(name), (s) => { checks = list(s); draw(); });
  return [card(null, picker, box), card('반 명단 등록', empty('번호 순서대로 한 줄에 한 명씩 적어 주세요. 위에서 고른 반의 기존 명단을 바꿔요.'),
    form([field('이름', 'names', { area: true, wide: true, placeholder: '강하늘\n김바다' })], '명단 저장', (d) => saveRoster(d.names.split('\n'), '명단을 바꿀까요?'), { done: '명단을 저장했어요.' }), undo)];
};

/* ---------- 상벌점 ---------- */
const merits = (watch) => [
  card('상벌점 등록', form([...person(), field('구분', 'kind', { options: ['상점', '벌점'] }), field('점수', 'score', { type: 'number', min: 1, max: 100, value: 1 }), field('사유', 'reason', { maxlength: 100, wide: true })], '등록',
    (d) => add('merit_logs', { ...classOf(d), score: d.kind === '벌점' ? -Number(d.score) : Number(d.score), reason: d.reason, date: today() }), { done: '등록했어요.' })),
  watch(col('merit_logs'), (s) => {
    const logs = newest(list(s)), sum = new Map();
    for (const l of logs) { const k = `${student(l.grade, l.classNum, l.num)} ${l.name}`; sum.set(k, (sum.get(k) || 0) + Number(l.score)); }
    const sign = (n) => (n > 0 ? `+${n}` : n);
    return [card('학생별 합계', table(['학생', '합계'], [...sum].sort((a, b) => b[1] - a[1]).map(([k, n]) => [k, num(sign(n))]))),
      card('기록', table(['날짜', '학생', '사유', '점수', ''], logs.map((l) => [l.date, [l.name, h('div', { cls: 'muted' }, student(l.grade, l.classNum, l.num))], l.reason, num(sign(Number(l.score))), btn('삭제', () => drop('merit_logs', l.id), { cls: 'small danger', ask: '이 기록을 삭제할까요?' })])))];
  }),
];

/* ---------- 청소 ---------- */
const cleaning = (watch) => [
  card('오늘 청소', watch(col('clean_zones'), (s) => table(['구역', '담당', '상태', ''], list(s).map((z) => { const done = z.doneDate === today(); return [z.zone, z.assignee, done ? tag('완료', 'ok') : tag('아직', 'warn'),
    h('div', { cls: 'row' }, btn(done ? '완료 취소' : '완료', () => set(col('clean_zones', `${z.id}/doneDate`), done ? '' : today()), { cls: 'small' }), can('leader') && btn('삭제', () => drop('clean_zones', z.id), { cls: 'small danger', ask: `${z.zone} 구역을 삭제할까요?` }))]; }), '등록된 청소 구역이 없어요.'))),
  can('leader') && card('구역 추가', form([field('구역', 'zone', { maxlength: 40 }), field('담당', 'assignee', { maxlength: 40 })], '추가', (d) => add('clean_zones', { ...d, doneDate: '' }), { done: '구역을 추가했어요.' })),
];

/* ---------- 학급비 ---------- */
const funds = (watch) => [
  card('내역 등록', form([field('구분', 'type', { options: ['수입', '지출'] }), field('항목', 'title', { maxlength: 50 }), field('금액(원)', 'amount', { type: 'number', min: 1, max: 100000000 }), field('메모', 'memo', { required: false, maxlength: 100 })], '등록',
    (d) => add('funds', { ...d, amount: Number(d.amount), date: today() }), { done: '등록했어요.' })),
  watch(col('funds'), (s) => {
    const a = newest(list(s)), total = (t) => a.filter((x) => x.type === t).reduce((n, x) => n + Number(x.amount), 0);
    return [h('div', { cls: 'grid' }, [['잔액', total('수입') - total('지출')], ['수입', total('수입')], ['지출', total('지출')]].map(([t, n]) => card(t, h('span', { cls: 'big' }, won(n))))),
      card('내역', table(['날짜', '항목', '금액', ''], a.map((x) => [x.date, [x.title, x.memo && h('div', { cls: 'muted' }, x.memo)], num(`${x.type === '지출' ? '−' : '+'}${won(x.amount)}`), btn('삭제', () => drop('funds', x.id), { cls: 'small danger', ask: '이 내역을 삭제할까요?' })])))];
  }),
];

/* ---------- 투표: 누가 투표했는지만 남고 무엇을 골랐는지는 저장하지 않습니다 ---------- */
// scope 가 'class' 면 그 반만, 없거나 'school' 이면 학교 전체가 참여합니다.
const inScope = (v) => v.scope !== 'class' || (v.grade === state.profile.grade && v.classNum === state.profile.classNum);
const votes = (watch) => [
  watch(col('votes'), (s) => { const a = newest(list(s)).filter((v) => inScope(v) || can('teacher')); return a.length ? a.map((v) => {
    const labels = v.optionsData.split('\n').map((o) => o.split('::')[0]), total = v.total || 0, voted = v.voters?.[state.user.uid], open = v.status === 'open';
    return card(v.question, h('div', { cls: 'row' }, tag(v.scope === 'class' ? `${v.grade}학년 ${v.classNum}반` : '학교 전체'), open ? tag('진행 중', 'ok') : tag('마감'), tag(`${total}명 참여`), voted && tag('참여함')),
      labels.map((l, i) => { const n = v.tally?.[`o${i}`] || 0; return open && !voted && inScope(v)
        ? btn(l, () => update(col('votes', v.id), { [`tally/o${i}`]: increment(1), total: increment(1), [`voters/${state.user.uid}`]: true }), { done: '투표했어요.' })
        : h('div', {}, h('div', { cls: 'row between' }, h('span', {}, l), h('span', {}, `${n}표`)), h('div', { cls: 'bar' }, h('i', { style: `width:${total ? (n / total) * 100 : 0}%` }))); }),
      can('leader') && h('div', { cls: 'row' }, open && btn('마감', () => set(col('votes', `${v.id}/status`), 'closed'), { cls: 'small', ask: '투표를 마감할까요? 다시 열 수 없어요.' }), btn('삭제', () => drop('votes', v.id), { cls: 'small danger', ask: '투표와 결과를 삭제할까요?' })));
  }) : card(null, empty('아직 투표가 없어요.')); }),
  can('leader') && card('투표 만들기', form([field('질문', 'question', { maxlength: 100, wide: true }), field('선택지 (한 줄에 하나, 2~6개)', 'options', { area: true, wide: true }),
    field('참여 범위', 'scope', { options: [['school', '학교 전체'], ['class', `우리 반 (${state.profile.grade}학년 ${state.profile.classNum}반)`]] })], '만들기', (d) => {
    const o = [...new Set(d.options.split('\n').map((x) => x.replaceAll('::', ':').trim()).filter(Boolean))];
    if (o.length < 2 || o.length > 6) throw new Error('서로 다른 선택지를 2~6개 적어 주세요.');
    return add('votes', { question: d.question, scope: d.scope, grade: state.profile.grade, classNum: state.profile.classNum, status: 'open', date: today(), optionsData: o.map((x) => `${x}::0`).join('\n'), votersData: '', total: 0, tally: { o0: 0, o1: 0, o2: 0, o3: 0, o4: 0, o5: 0 } });
  }, { done: '투표를 만들었어요.' })),
];

/* ---------- 건의함: 건의 기록에는 작성자를 남기지 않고, 본인만 읽는 별도 목록으로 내 건의를 찾습니다 ---------- */
const STATUS = { 접수대기: 'warn', 처리중: '', 완료: 'ok' };
const suggestCard = (x, admin) => card(null, h('div', { cls: 'row between' }, tag(x.status, STATUS[x.status]), h('span', { cls: 'muted' }, ymd(new Date(Number(x.id))))), h('p', { cls: 'pre' }, x.content),
  x.comment && h('p', { cls: 'pre' }, h('strong', {}, '답변 '), x.comment),
  admin && form([field('상태', 'status', { options: Object.keys(STATUS), value: x.status }), field('답변', 'comment', { required: false, value: x.comment, maxlength: 1000 })], '저장', (d) => patch('suggestions', x.id, d), { done: '저장했어요.' }),
  admin && h('div', {}, btn('삭제', () => drop('suggestions', x.id), { cls: 'small danger', ask: '이 건의를 삭제할까요?' })));
const suggestions = (watch) => can('teacher')
  ? watch(col('suggestions'), (s) => { const a = newest(list(s)); return a.length ? a.map((x) => suggestCard(x, true)) : card(null, empty('들어온 건의가 없어요.')); })
  : [card('건의하기', empty('선생님 화면에 이름이 보이지 않아요. 내용에 이름을 적으면 누군지 알 수 있으니 주의해 주세요.'), form([field('내용', 'content', { area: true, wide: true, maxlength: 3000 })], '보내기', async (d) => {
    const id = newId(), sid = state.profile.schoolId;
    await update(at('/'), { [`suggestion_authors/${sid}/${state.user.uid}/${id}`]: true, [`suggestions/${sid}/${id}`]: { id, schoolId: sid, type: '온라인', studentId: '익명', content: d.content, status: '접수대기', comment: '' } });
  }, { done: '건의를 보냈어요.' })),
  h('h2', {}, '내가 보낸 건의'), watch(col('suggestion_authors', state.user.uid), (s) => { const ids = Object.keys(s.val() || {}).sort().reverse(); return ids.length ? ids.map((id) => watch(col('suggestions', id), (x) => (x.exists() ? suggestCard({ ...x.val(), id }) : empty('삭제된 건의예요.')))) : empty('아직 보낸 건의가 없어요.'); })];

/* ---------- 질문 ---------- */
const questions = (watch) => [
  card('질문하기', form([field('과목', 'subject', { maxlength: 20 }), field('난이도', 'level', { options: ['기초', '기본', '심화'] }), field('제목', 'title', { maxlength: 80, wide: true }), field('내용', 'content', { area: true, wide: true, maxlength: 3000 })], '질문 올리기',
    (d) => add('questions', { ...d, authorUid: state.user.uid, authorName: state.profile.displayName, status: '답변대기', date: today(), answersData: '', isPublic: true }), { done: '질문을 올렸어요.' })),
  watch(col('questions'), (s) => { const a = newest(list(s)); return a.length ? a.map((q) => { const ans = Object.entries(q.answers || {}); return card(q.title,
    h('div', { cls: 'row' }, tag(q.subject), tag(q.level), ans.length || q.answersData ? tag('답변 있음', 'ok') : tag('답변 대기', 'warn'), h('span', { cls: 'muted' }, `${q.authorName} · ${q.date}`)), h('p', { cls: 'pre' }, q.content),
    q.answersData && h('p', { cls: 'pre' }, q.answersData),
    ans.map(([id, x]) => h('div', {}, h('div', { cls: 'row' }, h('strong', {}, x.name), tag(ROLES[x.role]), h('span', { cls: 'muted' }, x.date), (x.uid === state.user.uid || can('teacher')) && btn('삭제', () => remove(col('questions', `${q.id}/answers/${id}`)), { cls: 'small danger', ask: '답변을 삭제할까요?' })), h('p', { cls: 'pre' }, x.text))),
    form([field('답변', 'text', { area: true, wide: true, maxlength: 3000 })], '답변 달기', (d) => push(col('questions', `${q.id}/answers`), { uid: state.user.uid, name: state.profile.displayName, role: state.profile.role, text: d.text, date: today() }).then(() => {}), { done: '답변을 달았어요.' }),
    (q.authorUid === state.user.uid || can('teacher')) && h('div', {}, btn('질문 삭제', () => drop('questions', q.id), { cls: 'small danger', ask: '질문과 답변을 모두 삭제할까요?' }))); }) : card(null, empty('아직 질문이 없어요.')); }),
];

/* ---------- 모둠 프로젝트: 만든 사람과 승인된 모둠원, 교사만 고칩니다 ---------- */
async function removeProject(gid) {
  const sid = state.profile.schoolId, up = { [`project_groups/${sid}/${gid}`]: null };
  for (const name of ['project_tasks', 'project_resources', 'project_evaluations'])
    for (const x of list(await get(col(name)))) if (x.gid === gid) up[`${name}/${sid}/${x.id}`] = null;
  await update(at('/'), up);
}
function projects(watch, listen) {
  let groups = [], tasks = [];
  const box = h('div', { cls: 'stack' });
  const redraw = live(box);
  const draw = () => redraw(() => box.replaceChildren(...(groups.length ? newest([...groups]).map((g) => {
    const t = tasks.filter((x) => String(x.projectId) === g.id), done = t.filter((x) => x.status === '완료').length, own = g.ownerUid === state.user.uid || can('teacher');
    const me = state.user.uid, team = g.memberUids || {}, asks = Object.entries(g.joinRequests || {}), edit = own || !!team[me], at_ = (p) => col('project_groups', `${g.id}/${p}`);
    const accept = (uid, name) => { const names = g.membersData.split(',').map((m) => m.trim()).filter(Boolean);
      return patch('project_groups', g.id, { [`memberUids/${uid}`]: name, [`joinRequests/${uid}`]: null, membersData: (names.includes(name) ? names : [...names, name]).join(', ') }); };
    return card(g.title, h('div', { cls: 'row' }, tag(g.subject), tag(`마감 ${g.dueDate}`, g.dueDate < today() ? 'bad' : 'warn'), tag(`${done}/${t.length} 완료`, 'ok')), empty(`모둠원: ${g.membersData}`),
      own && asks.map(([uid, name]) => h('div', { cls: 'row' }, h('span', {}, `${name} 님이 참여를 신청했어요.`), btn('승인', () => accept(uid, name), { cls: 'small', done: '모둠원으로 추가했어요.' }), btn('거절', () => patch('project_groups', g.id, { [`joinRequests/${uid}`]: null }), { cls: 'small danger' }))),
      own && Object.keys(team).length > 0 && h('div', { cls: 'row' }, h('span', { cls: 'muted' }, '함께 고칠 수 있는 회원:'), Object.entries(team).map(([uid, name]) => btn(`${name} ✕`, () => patch('project_groups', g.id, { [`memberUids/${uid}`]: null }), { cls: 'small', 'aria-label': `${name} 내보내기`, ask: `${name} 님을 모둠에서 내보낼까요?` }))),
      !own && h('div', { cls: 'row' }, team[me] ? btn('모둠 나가기', () => remove(at_(`memberUids/${me}`)), { cls: 'small', ask: '모둠에서 나갈까요?' })
        : g.joinRequests?.[me] ? [tag('승인을 기다리는 중', 'warn'), btn('신청 취소', () => remove(at_(`joinRequests/${me}`)), { cls: 'small' })]
          : [h('span', { cls: 'muted' }, '모둠원만 할 일을 고칠 수 있어요.'), btn('참여 신청', () => set(at_(`joinRequests/${me}`), state.profile.displayName), { cls: 'small', done: '참여를 신청했어요. 만든 사람이 승인하면 할 일을 고칠 수 있어요.' })]),
      table(['할 일', '담당', '마감', '상태', ''], t.map((x) => [x.taskName, x.assigneeName, x.dueDate, !edit ? tag(x.status) : h('select', { 'aria-label': `${x.taskName} 상태`, onchange: (e) => run(() => patch('project_tasks', x.id, { status: e.target.value }), '상태를 바꿨어요.') }, ['대기', '진행중', '완료'].map((o) => h('option', { selected: o === x.status }, o))), edit && btn('삭제', () => drop('project_tasks', x.id), { cls: 'small danger', ask: '할 일을 삭제할까요?' })]), '아직 할 일이 없어요.'),
      edit && form([field('할 일', 'taskName', { maxlength: 60 }), field('담당', 'assigneeName', { options: g.membersData.split(',').map((m) => m.trim()).filter(Boolean) }), field('역할', 'roleCategory', { options: ['총괄/리더', '자료조사', 'PPT제작', '발표', '보고서작성', '기타'] }), field('마감', 'dueDate', { type: 'date', value: g.dueDate })], '할 일 추가',
        (d) => add('project_tasks', { ...d, gid: g.id, projectId: Number(g.id), status: '대기', contributionWeight: 3 }), { done: '할 일을 추가했어요.' }),
      own && h('div', {}, btn('프로젝트 삭제', () => removeProject(g.id), { cls: 'small danger', ask: '프로젝트와 할 일, 자료, 평가를 모두 삭제할까요?' })));
  }) : [card(null, empty('아직 프로젝트가 없어요.'))])));
  listen(col('project_groups'), (s) => { groups = list(s); draw(); });
  listen(col('project_tasks'), (s) => { tasks = list(s); draw(); });
  return [box, card('프로젝트 만들기', form([field('제목', 'title', { maxlength: 60 }), field('과목', 'subject', { maxlength: 20 }), field('마감일', 'dueDate', { type: 'date' }), field('모둠원 (쉼표로 구분)', 'membersData', { maxlength: 300, wide: true })], '만들기',
    (d) => add('project_groups', { ...d, status: '진행중', createdAt: today(), ownerUid: state.user.uid }), { done: '프로젝트를 만들었어요.' }))];
}

/* ---------- 자리 배치 ---------- */
function seats() {
  const grid = h('div', { cls: 'seats' });
  return [card('자리 뽑기', form([field('이름 (쉼표나 줄바꿈으로 구분)', 'names', { area: true, wide: true }), field('한 줄에 앉는 수', 'cols', { type: 'number', min: 1, max: 10, value: 5 })], '무작위로 섞기', (d) => {
    const a = d.names.split(/[,\n]+/).map((x) => x.trim()).filter(Boolean);
    for (let i = a.length - 1; i > 0; i--) { const j = crypto.getRandomValues(new Uint32Array(1))[0] % (i + 1); [a[i], a[j]] = [a[j], a[i]]; }
    grid.style.gridTemplateColumns = `repeat(${Number(d.cols)}, minmax(64px, 1fr))`; grid.replaceChildren(...a.map((x) => h('div', {}, x)));
  }, { keep: true }), empty('결과는 저장되지 않아요.')), card('칠판 쪽', grid)];
}

/* ---------- 분실물 ---------- */
async function shrink(file) {
  if (!file?.size) return '';
  const img = await createImageBitmap(file).catch(() => { throw new Error('사진을 읽을 수 없어요. JPG나 PNG로 올려 주세요.'); });
  const k = Math.min(1, 900 / Math.max(img.width, img.height)), c = h('canvas', { width: Math.round(img.width * k), height: Math.round(img.height * k) });
  c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
  return c.toDataURL('image/jpeg', 0.75).split(',')[1];
}
const lost = (watch) => [
  watch(col('lost_items'), (s) => { const a = newest(list(s)); return a.length ? h('div', { cls: 'grid' }, a.map((x) => card(x.name,
    x.photoBase64 && h('img', { cls: 'photo', alt: `${x.name} 사진`, src: `data:image/jpeg;base64,${x.photoBase64.replace(/^data:[^,]*,/, '')}` }),
    h('div', { cls: 'row' }, x.status === '찾아감' ? tag('찾아감', 'ok') : tag('보관중', 'warn'), h('span', { cls: 'muted' }, `${x.location} · ${x.date}`)),
    can('leader') && h('div', { cls: 'row' }, x.status !== '찾아감' && btn('찾아감 처리', async () => { const n = prompt('찾아간 사람 이름을 적어 주세요.')?.trim(); if (n) await patch('lost_items', x.id, { status: '찾아감', claimant: n }); }, { cls: 'small' }), btn('삭제', () => drop('lost_items', x.id), { cls: 'small danger', ask: '이 분실물을 삭제할까요?' })))))
    : card(null, empty('등록된 분실물이 없어요.')); }),
  card('분실물 등록', form([field('물건', 'name', { maxlength: 40 }), field('주운 곳', 'location', { maxlength: 40 }), field('주운 날', 'date', { type: 'date', value: today(), max: today() }), field('사진 (선택)', 'photo', { type: 'file', accept: 'image/*', required: false })], '등록',
    async (d) => add('lost_items', { name: d.name, location: d.location, date: d.date, status: '보관중', claimant: '', photoBase64: await shrink(d.photo), fileName: '', fileDataBase64: '' }), { done: '등록했어요.' })),
];

/* ---------- 구성원 ---------- */
const members = (watch) => card(null, watch(query(at('users'), orderByChild('schoolId'), equalTo(state.profile.schoolId)), (s) => table(['이름', '학년·반·번호', '역할', ''], list(s).map((u) => {
  const me = u.id === state.user.uid;
  return [u.displayName, u.role === 'teacher' ? '–' : student(u.grade, u.classNum, u.num), me ? tag('나 · 교사') : h('select', { 'aria-label': `${u.displayName} 역할`, onchange: (e) => run(() => update(at(`users/${u.id}`), { role: e.target.value }), '역할을 바꿨어요.') }, Object.entries(ROLES).map(([k, t]) => h('option', { value: k, selected: k === u.role }, t))),
    !me && btn('내보내기', () => remove(at(`users/${u.id}`)), { cls: 'small danger', ask: `${u.displayName} 님을 학교에서 내보낼까요?` })];
}))));

export const PAGES = {
  home: { title: '홈', draw: home },
  timetable: { title: '시간표', draw: timetable },
  questions: { title: '질문과 답변', draw: questions },
  projects: { title: '모둠 프로젝트', draw: projects },
  rentals: { title: '대여 장부', draw: rentals },
  suggestions: { title: '익명 건의함', draw: suggestions },
  votes: { title: '투표', draw: votes },
  cleaning: { title: '청소 당번', draw: cleaning },
  lost: { title: '분실물', draw: lost },
  seats: { title: '자리 배치', draw: seats },
  attendance: { title: '출결', role: 'leader', draw: checkPage('attendances', [['출석', 'ok'], ['지각', 'warn'], ['결석', 'bad']]) },
  uniform: { title: '교복 점검', role: 'leader', draw: checkPage('uniform_checks', [['착용', 'ok'], ['미착용', 'bad']]) },
  funds: { title: '학급비', role: 'staff', draw: funds },
  merits: { title: '상벌점', role: 'teacher', draw: merits },
  members: { title: '구성원', role: 'teacher', draw: members },
};
