import { test, before, after, beforeEach } from 'node:test';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertFails as no, assertSucceeds as ok } from '@firebase/rules-unit-testing';
import { ref, get, set, update, remove, query, orderByChild, equalTo, increment } from 'firebase/database';

let env;
const as = (uid) => (uid ? env.authenticatedContext(uid) : env.unauthenticatedContext()).database();
const user = (uid, role, schoolId = 'A', more = {}) => ({ uid, displayName: uid, role, schoolId, grade: '1', classNum: '1', num: '1', ...more });
const vote = { schoolId: 'A', question: 'q', status: 'open', optionsData: 'a::0\nb::0', total: 0, tally: { o0: 0, o1: 0, o2: 0, o3: 0, o4: 0, o5: 0 } };
before(async () => { env = await initializeTestEnvironment({ projectId: 'demo-portal', database: { host: '127.0.0.1', port: 9000, rules: readFileSync(new URL('../database.rules.json', import.meta.url), 'utf8') } }); });
after(() => env.cleanup());
beforeEach(async () => {
  await env.clearDatabase();
  await env.withSecurityRulesDisabled((c) => set(ref(c.database()), {
    users: { t: user('t', 'teacher'), f: user('f', 'staff'), l: user('l', 'leader'), s: user('s', 'student'), s2: user('s2', 'student'), x: user('x', 'teacher', 'B') },
    schools: { A: { schoolId: 'A', name: '가', inviteCode: 'AAAAAAAA', ownerUid: 't' }, B: { schoolId: 'B', name: '나', inviteCode: 'BBBBBBBB', ownerUid: 'x' } },
    invite_codes: { AAAAAAAA: { inviteCode: 'AAAAAAAA', schoolId: 'A' } },
    votes: { A: { 1: vote } },
    suggestions: { A: { 5: { schoolId: 'A', content: 'c', status: '접수대기', comment: '' } } }, suggestion_authors: { A: { s: { 5: true } } },
    questions: { A: { 7: { schoolId: 'A', authorUid: 's', isPublic: true, title: 't' } } }, clean_zones: { A: { 8: { schoolId: 'A', zone: 'z', doneDate: '' } } },
  }));
});

test('로그인하지 않으면 아무것도 읽을 수 없다', async () => { for (const p of ['/', 'users', 'users/s', 'schools/A', 'rentals/A', 'invite_codes/AAAAAAAA']) await no(get(ref(as(), p))); });
test('다른 학교 자료는 읽거나 쓸 수 없다', async () => {
  for (const p of ['schools/A', 'rentals/A', 'attendances/A', 'suggestions/A', 'users/s']) await no(get(ref(as('x'), p)));
  await no(set(ref(as('x'), 'rentals/A/1'), { schoolId: 'A' }));
  await no(update(ref(as('x'), 'users/s'), { role: 'teacher' }));
});
test('학생은 자기 역할이나 학교를 올릴 수 없다', async () => {
  await no(update(ref(as('s'), 'users/s'), { role: 'teacher' }));
  await no(update(ref(as('s'), 'users/s'), { schoolId: 'B' }));
  await no(set(ref(as('n'), 'users/n'), user('n', 'teacher')));
  await ok(update(ref(as('s'), 'users/s'), { displayName: '새이름' }));
});
test('가입에는 맞는 초대 코드가 필요하고 코드 목록은 볼 수 없다', async () => {
  await no(set(ref(as('n'), 'users/n'), user('n', 'student')));
  await no(set(ref(as('n'), 'users/n'), user('n', 'student', 'B', { joinCode: 'AAAAAAAA' })));
  await no(get(ref(as('n'), 'invite_codes')));
  await ok(set(ref(as('n'), 'users/n'), user('n', 'student', 'A', { joinCode: 'AAAAAAAA' })));
});
test('학교를 만든 사람만 그 학교의 교사가 된다', async () => {
  const d = as('n');
  await no(set(ref(d, 'invite_codes/ZZZZZZZZ'), { inviteCode: 'ZZZZZZZZ', schoolId: 'A' }));
  await ok(set(ref(d, 'schools/C'), { schoolId: 'C', name: '다', inviteCode: 'CCCCCCCC', ownerUid: 'n' }));
  await ok(set(ref(d, 'invite_codes/CCCCCCCC'), { inviteCode: 'CCCCCCCC', schoolId: 'C' }));
  await ok(set(ref(d, 'users/n'), user('n', 'teacher', 'C')));
});
test('비밀번호는 저장할 수 없다', () => no(update(ref(as('s'), 'users/s'), { password: '1234' })));
test('구성원 목록과 역할 변경은 교사만 한다', async () => {
  const q = (uid, school) => query(ref(as(uid), 'users'), orderByChild('schoolId'), equalTo(school));
  await ok(get(q('t', 'A'))); await no(get(q('t', 'B'))); await no(get(q('s', 'A')));
  await ok(update(ref(as('t'), 'users/s'), { role: 'leader' })); await no(update(ref(as('t'), 'users/s'), { role: 'boss' }));
});
test('역할마다 볼 수 있는 기록이 다르다', async () => {
  for (const [p, min] of [['rentals', 0], ['attendances', 1], ['uniform_checks', 1], ['roster_names', 1], ['funds', 2], ['merit_logs', 3], ['suggestions', 3]])
    for (const [i, uid] of ['s', 'l', 'f', 't'].entries()) await (i >= min ? ok : no)(get(ref(as(uid), `${p}/A`)));
  await no(set(ref(as('s'), 'rentals/A/1'), { schoolId: 'A' })); await ok(set(ref(as('l'), 'rentals/A/1'), { schoolId: 'A' }));
});
const ballot = (uid, change = {}) => update(ref(as(uid), 'votes/A/1'), { 'tally/o0': increment(1), total: increment(1), [`voters/${uid}`]: true, ...change });
test('투표는 한 번, 한 표만 된다', async () => {
  await no(ballot('s', { 'tally/o1': increment(1) })); await no(ballot('s', { 'tally/o0': increment(5) }));
  await no(set(ref(as('s'), 'votes/A/1/tally/o0'), 1)); await no(set(ref(as('s'), 'votes/A/1/voters/s'), true));
  await no(update(ref(as('s'), 'votes/A/1'), { 'tally/o0': 1, total: 1, 'voters/s2': true }));
  await ok(ballot('s')); await no(ballot('s')); await ok(ballot('s2'));
  await no(set(ref(as('s'), 'votes/A/1/status'), 'closed')); await ok(set(ref(as('l'), 'votes/A/1/status'), 'closed')); await no(ballot('l'));
});
test('건의는 쓴 사람과 교사만 읽고, 교사도 작성자를 알 수 없다', async () => {
  await ok(get(ref(as('s'), 'suggestions/A/5'))); await no(get(ref(as('s2'), 'suggestions/A/5'))); await no(get(ref(as('l'), 'suggestions/A')));
  await no(get(ref(as('t'), 'suggestion_authors/A'))); await no(get(ref(as('t'), 'suggestion_authors/A/s')));
  await no(set(ref(as('s2'), 'suggestion_authors/A/s2/5'), true));
  const s = { schoolId: 'A', content: 'c', status: '접수대기', comment: '' };
  await no(set(ref(as('s2'), 'suggestions/A/6'), s));
  await ok(update(ref(as('s2')), { 'suggestion_authors/A/s2/6': true, 'suggestions/A/6': s }));
  await no(update(ref(as('s2'), 'suggestions/A/6'), { status: '완료' })); await ok(update(ref(as('t'), 'suggestions/A/6'), { status: '완료', comment: '네' }));
});
test('답변은 자기 이름과 역할로만 단다', async () => {
  const a = { uid: 's2', name: 's2', role: 'student', text: '답' };
  await ok(set(ref(as('s2'), 'questions/A/7/answers/a'), a)); await no(set(ref(as('s2'), 'questions/A/7/answers/b'), { ...a, role: 'teacher' })); await no(set(ref(as('s2'), 'questions/A/7/answers/c'), { ...a, name: 't' }));
  await no(remove(ref(as('l'), 'questions/A/7/answers/a'))); await no(remove(ref(as('s2'), 'questions/A/7'))); await ok(remove(ref(as('s'), 'questions/A/7')));
});
test('청소 완료 표시는 누구나, 구역 변경은 반장부터', async () => {
  await ok(set(ref(as('s'), 'clean_zones/A/8/doneDate'), '2026-01-01')); await no(set(ref(as('s'), 'clean_zones/A/8/zone'), 'q')); await ok(set(ref(as('l'), 'clean_zones/A/8/zone'), 'q'));
});
test('학생은 분실물을 등록만 할 수 있다', async () => {
  const d = { schoolId: 'A', name: 'n', status: '보관중', photoBase64: '' };
  await ok(set(ref(as('s'), 'lost_items/A/1'), d)); await no(update(ref(as('s'), 'lost_items/A/1'), { status: '찾아감' })); await ok(update(ref(as('l'), 'lost_items/A/1'), { status: '찾아감' }));
});
test('오답노트는 본인과 교사만 읽고 본인만 쓴다', async () => {
  const w = { schoolId: 'A', studentUid: 's', problemTitle: 'p' }, mine = (uid, of) => query(ref(as(uid), 'wrong_answers/A'), orderByChild('studentUid'), equalTo(of));
  await ok(set(ref(as('s'), 'wrong_answers/A/1'), w)); await no(set(ref(as('s2'), 'wrong_answers/A/2'), w)); await no(remove(ref(as('s2'), 'wrong_answers/A/1')));
  await ok(get(mine('s', 's'))); await no(get(mine('s2', 's'))); await no(get(ref(as('s'), 'wrong_answers/A'))); await ok(get(ref(as('t'), 'wrong_answers/A')));
});
test('모둠 자료는 같은 학교만, 친구 목록은 본인만 본다', async () => {
  for (const p of ['project_resources', 'project_evaluations']) { await ok(set(ref(as('s'), `${p}/A/1`), { schoolId: 'A' })); await ok(get(ref(as('s2'), `${p}/A`))); await no(get(ref(as('x'), `${p}/A`))); }
  await ok(set(ref(as('s'), 'friends/s/s2'), { friendUid: 's2' })); await ok(get(ref(as('s'), 'friends/s'))); await no(get(ref(as('s2'), 'friends/s'))); await no(set(ref(as('s2'), 'friends/s/x'), { friendUid: 'x' }));
});
