import { test, before, after, beforeEach } from 'node:test';
import { readFileSync } from 'node:fs';
import { initializeTestEnvironment, assertFails as no, assertSucceeds as ok } from '@firebase/rules-unit-testing';
import { ref, get, set, update, remove, query, orderByChild, equalTo, increment, serverTimestamp } from 'firebase/database';

let env;
const as = (uid) => (uid ? env.authenticatedContext(uid) : env.unauthenticatedContext()).database();
const row = (g, c) => ({ schoolId: 'A', grade: `${g}학년`, classNum: `${c}반`, classKey: `${g}학년-${c}반`, num: '1', name: '가' });
const user = (uid, role, schoolId = 'A', more = {}) => ({ uid, displayName: uid, role, schoolId, grade: '1', classNum: '1', num: '1', ...more });
const vote = { schoolId: 'A', question: 'q', status: 'open', optionsData: 'a::0\nb::0', total: 0, tally: { o0: 0, o1: 0, o2: 0, o3: 0, o4: 0, o5: 0 } };
before(async () => { env = await initializeTestEnvironment({ projectId: 'demo-portal', database: { host: '127.0.0.1', port: 9000, rules: readFileSync(new URL('../database.rules.json', import.meta.url), 'utf8') } }); });
after(() => env.cleanup());
beforeEach(async () => {
  await env.clearDatabase();
  await env.withSecurityRulesDisabled((c) => set(ref(c.database()), {
    users: { t: user('t', 'teacher'), f: user('f', 'staff'), l: user('l', 'leader'), s: user('s', 'student'), s2: user('s2', 'student'), x: user('x', 'teacher', 'B') },
    schools: { A: { schoolId: 'A', name: '가', ownerUid: 't' }, B: { schoolId: 'B', name: '나', ownerUid: 'x' } },
    invite_codes: { AAAAAAAA: { inviteCode: 'AAAAAAAA', schoolId: 'A' }, BBBBBBBB: { inviteCode: 'BBBBBBBB', schoolId: 'B' } },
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
  await no(set(ref(d, 'schools/C'), { schoolId: 'C', name: '다', inviteCode: 'CCCCCCCC', ownerUid: 'n' })); // 구성원 모두가 읽는 곳에는 코드를 두지 않습니다.
  await ok(set(ref(d, 'schools/C'), { schoolId: 'C', name: '다', ownerUid: 'n' }));
  await ok(set(ref(d, 'invite_codes/CCCCCCCC'), { inviteCode: 'CCCCCCCC', schoolId: 'C' }));
  await ok(set(ref(d, 'users/n'), user('n', 'teacher', 'C')));
});
test('비밀번호는 저장할 수 없다', () => no(update(ref(as('s'), 'users/s'), { password: '1234' })));
test('구성원 목록과 역할 변경은 교사만 한다', async () => {
  const q = (uid, school) => query(ref(as(uid), 'users'), orderByChild('schoolId'), equalTo(school));
  await ok(get(q('t', 'A'))); await no(get(q('t', 'B'))); await no(get(q('s', 'A')));
  await ok(update(ref(as('t'), 'users/s'), { role: 'leader' })); await no(update(ref(as('t'), 'users/s'), { role: 'boss' }));
});
const CLASS = ['roster_names', 'attendances', 'uniform_checks'];
test('역할마다 볼 수 있는 기록이 다르다', async () => {
  for (const [p, min] of [['rentals', 1], ['attendances', 1], ['uniform_checks', 1], ['roster_names', 1], ['funds', 2], ['merit_logs', 3], ['suggestions', 3]])
    for (const [i, uid] of ['s', 'l', 'f', 't'].entries()) if (uid !== 'l' || !CLASS.includes(p)) await (i >= min ? ok : no)(get(ref(as(uid), `${p}/A`)));
  });
const ballot = (uid, change = {}) => update(ref(as(uid), 'votes/A/1'), { 'tally/o0': increment(1), total: increment(1), [`voters/${uid}`]: true, ...change });
test('투표는 한 번, 한 표만 된다', async () => {
  await no(ballot('s', { 'tally/o1': increment(1) })); await no(ballot('s', { 'tally/o0': increment(5) }));
  await no(set(ref(as('s'), 'votes/A/1/tally/o0'), 1)); await no(set(ref(as('s'), 'votes/A/1/voters/s'), true));
  await no(update(ref(as('s'), 'votes/A/1'), { 'tally/o0': 1, total: 1, 'voters/s2': true }));
  await ok(ballot('s')); await no(ballot('s')); await ok(ballot('s2'));
  await no(set(ref(as('s'), 'votes/A/1/status'), 'closed')); await no(set(ref(as('l'), 'votes/A/1/status'), 'closed')); await ok(set(ref(as('f'), 'votes/A/1/status'), 'closed')); await no(ballot('l'));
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
test('질문은 자기 이름으로, 답변 없이 올린다', async () => {
  const q = { id: 9, schoolId: 'A', authorUid: 's', authorName: 's', title: 't', content: 'c', answersData: '', isPublic: true }, at = (id) => ref(as('s'), `questions/A/${id}`);
  await no(set(at(9), { ...q, authorName: 't' })); await no(set(at(9), { ...q, answersData: '👥 [👨‍🏫 교사 t] (2026-01-01):\n답' })); await no(set(at(9), { ...q, answers: { a: { uid: 't', name: 's', role: 'student', text: '답' } } }));
  await ok(set(at(9), q)); await ok(set(at(10), { ...q, answersData: null })); await no(update(at(9), { answersData: '답' }));
});
test('청소 완료 표시는 누구나, 구역 변경은 반장부터', async () => {
  await ok(set(ref(as('s'), 'clean_zones/A/8/doneDate'), '2026-01-01')); await no(set(ref(as('s'), 'clean_zones/A/8/zone'), 'q')); await ok(set(ref(as('l'), 'clean_zones/A/8/zone'), 'q'));
});
test('학생은 분실물을 등록만 할 수 있다', async () => {
  const d = { schoolId: 'A', name: 'n', status: '보관중', photoBase64: '' };
  await ok(set(ref(as('s'), 'lost_items/A/1'), d)); await no(update(ref(as('s'), 'lost_items/A/1'), { status: '찾아감' })); await ok(update(ref(as('l'), 'lost_items/A/1'), { status: '찾아감' }));
});
test('분실물의 큰 사진은 등록할 때만 함께 올리고 하나씩만 읽는다', async () => {
  const d = { schoolId: 'A', name: 'n', status: '보관중', photoBase64: 'small', hasPhoto: true }, both = (uid, id, item, photo) => update(ref(as(uid)), { [`lost_items/A/${id}`]: item, [`lost_photos/A/${id}`]: photo });
  await ok(both('s', 1, d, 'big')); await ok(get(ref(as('s2'), 'lost_photos/A/1'))); await no(get(ref(as('t'), 'lost_photos/A'))); await no(get(ref(as('x'), 'lost_photos/A/1')));
  await no(set(ref(as('s'), 'lost_photos/A/2'), 'big')); await no(both('s', 2, { ...d, hasPhoto: false }, 'big')); await no(both('s', 2, d, 'x'.repeat(700000))); await no(both('s', 2, { ...d, photoBase64: 'x'.repeat(60000) }, 'big'));
  await no(set(ref(as('s2'), 'lost_photos/A/1'), 'other')); await no(set(ref(as('l'), 'lost_photos/A/1'), 'other')); await no(both('s', 1, null, null)); await ok(both('l', 1, null, null));
});
test('대여 기록은 반장부터 보고, 학생은 남은 개수만 본다', async () => {
  await ok(stock(2)); await ok(rent('l', 1));
  await no(get(ref(as('s'), 'rentals/A'))); await no(get(ref(as('s'), 'rentals/A/1'))); await ok(get(ref(as('l'), 'rentals/A'))); await ok(get(ref(as('t'), 'rentals/A'))); await no(get(ref(as('x'), 'rentals/A')));
  const seen = (await get(ref(as('s'), 'item_stocks/A/A-우산'))).val(); if (seen.rented !== 1 || seen.totalQty !== 2) throw new Error('학생도 빌려준 개수를 알아야 한다');
});
test('오답노트는 본인과 교사만 읽고 본인만 쓴다', async () => {
  const w = { schoolId: 'A', studentUid: 's', problemTitle: 'p' }, mine = (uid, of) => query(ref(as(uid), 'wrong_answers/A'), orderByChild('studentUid'), equalTo(of));
  await ok(set(ref(as('s'), 'wrong_answers/A/1'), w)); await no(set(ref(as('s2'), 'wrong_answers/A/2'), w)); await no(remove(ref(as('s2'), 'wrong_answers/A/1')));
  await ok(get(mine('s', 's'))); await no(get(mine('s2', 's'))); await no(get(ref(as('s'), 'wrong_answers/A'))); await no(get(ref(as('t'), 'wrong_answers/A'))); await no(get(mine('t', 's')));
  await ok(update(ref(as('s')), { 'users/s': null, 'class_locks/A/s': '1-1', 'wrong_answers/A/1': null })); // 탈퇴할 때 함께 지운다.
});
const rent = (uid, id, n = 1, item = '우산') => update(ref(as(uid)), { [`rentals/A/${id}`]: { schoolId: 'A', item, status: '대여중' }, [`item_stocks/A/A-${item}/rented`]: increment(n) });
const giveBack = (uid, id, n = -1) => update(ref(as(uid)), { [`rentals/A/${id}/status`]: '반납완료', 'item_stocks/A/A-우산/rented': increment(n) });
const stock = (qty) => update(ref(as('l'), 'item_stocks/A/A-우산'), { schoolId: 'A', itemName: '우산', totalQty: qty });
test('재고보다 많이 빌려줄 수 없다', async () => {
  await ok(stock(1)); await no(rent('s', 1)); await no(rent('l', 1, 0)); await no(rent('l', 1, 1, '없는물품'));
  await no(set(ref(as('l'), 'rentals/A/1'), { schoolId: 'A', item: '우산', status: '대여중' }));
  const both = await Promise.allSettled([rent('l', 1), rent('f', 2)]);
  if (both.filter((x) => x.status === 'fulfilled').length !== 1) throw new Error('동시 대여는 한 건만 되어야 한다');
});
test('반납하면 재고가 돌아오고, 빌려준 수보다 재고를 줄이거나 지울 수 없다', async () => {
  await ok(stock(2)); await ok(rent('l', 1)); await ok(rent('l', 2)); await no(rent('l', 3)); await no(stock(1)); await no(remove(ref(as('l'), 'item_stocks/A/A-우산')));
  await no(set(ref(as('l'), 'rentals/A/1/status'), '반납완료')); await ok(giveBack('l', 1)); await no(giveBack('l', 1)); await ok(rent('l', 3)); await ok(stock(5));
  await ok(update(ref(as('f')), { 'rentals/A/1': null, 'rentals/A/2': null, 'rentals/A/3': null, 'item_stocks/A/A-우산/rented': 0 })); await ok(remove(ref(as('l'), 'item_stocks/A/A-우산')));
});
test('빌려준 기록은 재고와 함께만 지울 수 있다', async () => {
  const del = (n, ...ids) => update(ref(as('f')), { ...Object.fromEntries(ids.map((x) => [`rentals/A/${x}`, null])), ...(n == null ? {} : { 'item_stocks/A/A-우산/rented': n }) });
  await ok(stock(3)); for (const x of [1, 2, 3]) await ok(rent('l', x));
  await no(remove(ref(as('f'), 'rentals/A/1'))); await no(remove(ref(as('f'), 'rentals/A'))); await no(del(null, 1, 2, 3)); await no(del(0, 1)); await no(del(3, 1));
  await no(update(ref(as('s')), { 'rentals/A/1': null, 'item_stocks/A/A-우산/rented': increment(-1) }));
  await ok(del(increment(-1), 1)); await ok(giveBack('l', 2)); await no(remove(ref(as('l'), 'rentals/A/2'))); await ok(remove(ref(as('f'), 'rentals/A/2')));
  await ok(rent('l', 4)); await ok(del(0, 3, 4)); await ok(rent('l', 5));
});
test('명단과 이전 명단은 반장부터 그 학교 안에서만 다룬다', async () => {
  const old = { schoolId: 'A', grade: '1학년', classNum: '1반', names: '강하늘\n\n김바다', savedAt: 1 }, at = (u, s = 'A') => ref(as(u), `roster_backups/${s}/1학년-1반`);
  await ok(update(ref(as('l')), { 'roster_names/A/A-1학년-1반-1': { ...row(1, 1), num: 1 }, 'roster_backups/A/1학년-1반': old }));
  await ok(get(at('l'))); await no(get(at('s'))); await no(get(at('x'))); await no(set(at('s'), old)); await no(set(at('x'), old)); await no(set(at('l'), { ...old, names: 3 }));
});
test('우리 반 투표는 그 반만 참여한다', async () => {
  await ok(set(ref(as('f'), 'votes/A/1'), null)); await ok(set(ref(as('f'), 'votes/A/1'), { ...vote, scope: 'class', grade: '1', classNum: '2' }));
  await no(ballot('s')); await no(update(ref(as('s'), 'users/s'), { classNum: '2' })); await ok(update(ref(as('t'), 'users/s'), { classNum: '2' })); await ok(ballot('s'));
});
test('반장은 자기 반의 명단, 출석, 교복 점검만 보고 고친다', async () => {
  const mine = (uid, p, k) => query(ref(as(uid), `${p}/A`), orderByChild('classKey'), equalTo(k));
  for (const p of CLASS) {
    const at = (uid, id) => ref(as(uid), `${p}/A/${id}`);
    await ok(set(at('l', 'a'), row(1, 1))); await ok(set(at('f', 'b'), row(1, 2))); await ok(set(at('t', 'c'), row(2, 1)));
    await no(get(ref(as('l'), `${p}/A`))); await no(get(mine('l', p, '1학년-2반'))); await no(get(mine('s', p, '1학년-1반')));
    if (Object.keys((await get(mine('l', p, '1학년-1반'))).val()).join() !== 'a') throw new Error('자기 반만 나와야 한다');
    await no(set(at('l', 'd'), row(1, 2))); await no(update(at('l', 'b'), { status: 'x' })); await no(remove(at('l', 'b')));
    await no(set(at('l', 'b'), row(1, 1))); await no(set(at('l', 'a'), row(1, 2)));
    for (const uid of ['l', 't']) await no(set(at(uid, 'd'), { ...row(1, 2), classKey: '1학년-1반' }));
    await ok(remove(at('l', 'a'))); await ok(remove(at('f', 'c')));
  }
  const old = { schoolId: 'A', grade: '1학년', classNum: '2반', names: '가', savedAt: 1 }, two = (uid) => ref(as(uid), 'roster_backups/A/1학년-2반');
  await no(set(two('l'), old)); await ok(set(two('t'), old)); await no(get(two('l'))); await no(get(ref(as('l'), 'roster_backups/A')));
});
test('학년과 반은 교사만 바꾼다', async () => {
  for (const uid of ['s', 'l', 'f']) {
    const me = ref(as(uid), `users/${uid}`);
    await no(update(me, { classNum: '2' })); await no(update(me, { grade: '2' })); await no(update(me, { grade: null })); await ok(update(me, { num: '9', grade: '1', classNum: '1' }));
    // 우리 학교 초대 코드를 다시 적어 반을 바꾸는 길도 막습니다.
    await no(set(me, user(uid, 'student', 'A', { classNum: '2', joinCode: 'AAAAAAAA' })));
  }
  await ok(update(ref(as('t'), 'users/s'), { grade: '3', classNum: '4' })); await ok(update(ref(as('t'), 'users/t'), { grade: '2' })); await no(update(ref(as('x'), 'users/s'), { grade: '1' }));
});
test('초대 코드를 새로 만들면 옛 코드로는 가입할 수 없다', async () => {
  const change = (uid, code, old) => update(ref(as(uid)), { [`invite_codes/${code}`]: { inviteCode: code, schoolId: 'A' }, [`invite_codes/${old}`]: null });
  const join = (code) => set(ref(as('n'), 'users/n'), user('n', 'student', 'A', { joinCode: code }));
  for (const uid of ['s', 'l', 'f', 'x']) await no(change(uid, 'NEWCODE2', 'AAAAAAAA'));
  await no(remove(ref(as('x'), 'invite_codes/AAAAAAAA'))); await ok(change('t', 'NEWCODE2', 'AAAAAAAA'));
  await no(join('AAAAAAAA')); await ok(join('NEWCODE2'));
});
test('초대 코드는 그 학교 교사만 찾아본다', async () => {
  const find = (uid, school) => get(query(ref(as(uid), 'invite_codes'), orderByChild('schoolId'), equalTo(school)));
  if (Object.keys((await ok(find('t', 'A'))).val()).join() !== 'AAAAAAAA') throw new Error('우리 학교 코드만 나와야 한다');
  await no(find('t', 'B')); for (const uid of ['s', 'l', 'f', 'n']) await no(find(uid, 'A'));
  await no(set(ref(as('t'), 'schools/A/inviteCode'), 'AAAAAAAA'));
});
test('학교를 떠났다 돌아와도 다른 반이 될 수 없다', async () => {
  const back = (uid, more = {}) => set(ref(as(uid), `users/${uid}`), user(uid, 'student', 'A', { joinCode: 'AAAAAAAA', ...more }));
  const leave = (uid, lock) => update(ref(as(uid)), { [`users/${uid}`]: null, [`class_locks/A/${uid}`]: lock });
  for (const uid of ['s', 'l', 'f']) {
    await no(remove(ref(as(uid), `users/${uid}`))); await no(leave(uid, '1-2')); await no(leave(uid, null));
    await no(set(ref(as(uid), `class_locks/A/${uid}`), '1-1')); await ok(leave(uid, '1-1'));
    await no(remove(ref(as(uid), `class_locks/A/${uid}`))); await no(set(ref(as(uid), `class_locks/A/${uid}`), '1-2'));
    await no(back(uid, { classNum: '2' })); await no(back(uid, { grade: '2' })); await ok(back(uid));
  }
  // 다른 학교에 다녀오는 길도 막습니다.
  const move = (more) => update(ref(as('s2')), { 'users/s2': user('s2', 'student', 'B', { classNum: '5', joinCode: 'BBBBBBBB' }), ...more });
  await no(move({})); await no(move({ 'class_locks/A/s2': '1-5' })); await ok(move({ 'class_locks/A/s2': '1-1' }));
  const home = (c) => update(ref(as('s2')), { 'users/s2': user('s2', 'student', 'A', { classNum: c, joinCode: 'AAAAAAAA' }), 'class_locks/B/s2': '1-5' });
  await no(home('2')); await ok(home('1'));
  // 직접 학교를 만들어 다녀오는 길도 같습니다.
  await ok(set(ref(as('s2'), 'schools/D'), { schoolId: 'D', name: '라', ownerUid: 's2' })); await ok(set(ref(as('s2'), 'users/s2'), user('s2', 'teacher', 'D')));
  await no(set(ref(as('s2'), 'users/s2'), user('s2', 'student', 'A', { classNum: '2', joinCode: 'AAAAAAAA' }))); await ok(set(ref(as('s2'), 'users/s2'), user('s2', 'student', 'A', { joinCode: 'AAAAAAAA' })));
  await ok(get(ref(as('s2'), 'class_locks/A/s2'))); await no(get(ref(as('s'), 'class_locks/A/s2')));
  // 교사가 바꿔 준 반은 그대로 바뀌고, 교사는 기록 없이 떠날 수 있습니다.
  await ok(update(ref(as('t'), 'users/s'), { classNum: '3' })); await ok(leave('s', '1-3')); await ok(back('s', { classNum: '3' })); await ok(remove(ref(as('t'), 'users/t')));
});
test('학교를 만든 사람을 내보내면 그 교사가 학교를 이어받는다', async () => {
  const own = (uid, to) => set(ref(as(uid), 'schools/A/ownerUid'), to), again = () => set(ref(as('t'), 'users/t'), user('t', 'teacher', 'A'));
  await ok(update(ref(as('t'), 'users/f'), { role: 'teacher' }));
  await no(own('f', 'f')); await no(own('t', 'f')); await no(own('s', 's')); await no(own('x', 'x'));
  await no(update(ref(as('f')), { 'users/t/role': 'student', 'schools/A/ownerUid': 's' }));
  await ok(update(ref(as('f')), { 'users/t/role': 'student', 'schools/A/ownerUid': 'f' })); await no(update(ref(as('t'), 'users/t'), { role: 'teacher' }));
  await ok(update(ref(as('f')), { 'users/t': null })); await no(again()); await no(own('t', 't'));
});
test('역할이 내려간 주인을 다시 교사로 올릴 수 있다', async () => {
  await ok(update(ref(as('t'), 'users/f'), { role: 'teacher' })); await ok(update(ref(as('f'), 'users/t'), { role: 'student' }));
  await no(update(ref(as('f')), { 'users/t/role': 'teacher', 'schools/A/ownerUid': 'f' })); await ok(update(ref(as('f')), { 'users/t/role': 'teacher' }));
});
test('예전 초대 코드 칸이 남아 있는 학교도 이름과 주인을 바꿀 수 있다', async () => {
  await env.withSecurityRulesDisabled((c) => set(ref(c.database(), 'schools/A/inviteCode'), 'AAAAAAAA')); await ok(update(ref(as('t'), 'users/f'), { role: 'teacher' }));
  await ok(update(ref(as('t'), 'schools/A'), { neisOffice: 'B10', neisCode: '7010062' }));
  await ok(update(ref(as('f')), { 'users/t/role': 'student', 'schools/A/ownerUid': 'f' }));
});
test('이미 떠난 주인의 자리도 교사가 이어받는다', async () => {
  await ok(update(ref(as('t'), 'users/f'), { role: 'teacher' })); await ok(remove(ref(as('f'), 'users/t')));
  await no(set(ref(as('l'), 'schools/A/ownerUid'), 'l')); await ok(set(ref(as('f'), 'schools/A/ownerUid'), 'f')); await no(set(ref(as('t'), 'users/t'), user('t', 'teacher', 'A')));
});
test('반장은 자기 반의 시간표와 투표만 바꾼다', async () => {
  const id = (c) => `A-1-${c}-월-1`, cell = (c) => ({ id: id(c), schoolId: 'A', grade: '1', classNum: c, dayOfWeek: '월', period: 1, subject: '국어' }), at = (uid, c) => ref(as(uid), `timetables/A/${id(c)}`);
  await ok(set(at('l', '1'), cell('1'))); await ok(set(at('f', '2'), cell('2'))); await ok(set(at('t', '11'), cell('11'))); await no(set(at('s', '1'), cell('1')));
  for (const c of ['2', '11']) { await no(set(at('l', c), cell(c))); await no(set(at('l', c), cell('1'))); await no(remove(at('l', c))); }
  await no(set(at('l', '1'), cell('2'))); await ok(remove(at('l', '1')));
  const v = (n) => ({ ...vote, scope: 'class', grade: '1', classNum: n }), box = (uid, k) => ref(as(uid), `votes/A/${k}`);
  await no(remove(box('l', 1))); await no(set(box('l', 2), vote)); await no(set(box('l', 2), v('2'))); await ok(set(box('l', 2), v('1'))); await ok(set(box('f', 3), v('2')));
  await no(set(ref(as('l'), 'votes/A/3/status'), 'closed')); await no(remove(box('l', 3))); await ok(set(ref(as('l'), 'votes/A/2/status'), 'closed')); await ok(remove(box('l', 2))); await ok(remove(box('f', 3)));
});
test('자리 배치는 그 반이 보고, 반장은 자기 반만 저장한다', async () => {
  const at = (uid, k = '1학년-1반') => ref(as(uid), `seats/A/${k}`), v = { schoolId: 'A', names: '가\n나', cols: 5, savedAt: 1 }, two = '1학년-2반';
  await ok(set(at('l'), v)); await ok(get(at('s'))); await no(set(at('s'), v)); await no(get(at('x'))); await no(set(at('l', two), v));
  await ok(set(at('t', two), v)); await no(get(at('s', two))); await no(get(at('l', two))); await ok(get(at('f', two)));
  await no(set(at('t'), { ...v, cols: 11 })); await no(set(at('t', 'zz'), v)); await no(remove(at('s'))); await ok(remove(at('l')));
});
test('공지사항은 그 학교 모두가 읽고 교사만 쓴다', async () => {
  const at = (uid, id = '/1') => ref(as(uid), `notices/A${id}`), v = { id: 1, schoolId: 'A', title: '제목', content: '내용', pinned: false, authorName: 't', date: '2026-12-25' };
  for (const uid of ['s', 'l', 'f', 'x', undefined]) await no(set(at(uid), v));
  await ok(set(at('t'), v)); for (const uid of ['s', 'l', 'f', 't']) await ok(get(at(uid, ''))); await no(get(at('x', ''))); await no(get(at(undefined, '')));
  for (const bad of [{ title: '' }, { title: '가'.repeat(81) }, { content: '' }, { content: '가'.repeat(3001) }, { pinned: '1' }, { schoolId: 'B' }, { date: '어제' }]) await no(set(at('t'), { ...v, ...bad }));
  await no(set(at('t', '/abc'), v)); await ok(update(at('t'), { pinned: true })); await no(update(at('s'), { title: 'z' })); await no(remove(at('s'))); await no(remove(at('f'))); await ok(remove(at('t')));
});
test('일정은 그 반과 학교 전체 것만 보고, 반장은 자기 반만 적는다', async () => {
  const at = (uid, k = '1학년-1반', id = '/1') => ref(as(uid), `schedules/A/${k}${id}`), two = '1학년-2반', v = { id: 1, schoolId: 'A', kind: '숙제', title: '수학', memo: '', authorName: 'l', date: '2026-12-28' };
  await ok(set(at('l'), v)); await ok(update(at('l'), { title: '영어' })); await no(set(at('s'), v)); await no(set(at('l', two), v)); await no(set(at('l', 'all'), v)); await no(set(at('x'), v));
  for (const uid of ['f', 't']) for (const k of [two, 'all']) await ok(set(at(uid, k), v));
  for (const uid of ['s', 'l', 'f', 't']) { await ok(get(at(uid, '1학년-1반', ''))); await ok(get(at(uid, 'all', ''))); }
  for (const uid of ['s', 'l']) await no(get(at(uid, two, ''))); await ok(get(at('f', two, ''))); await no(get(at('x', 'all', ''))); await no(get(at(undefined, 'all', ''))); await no(get(ref(as('s'), 'schedules/A')));
  for (const bad of [{ title: '' }, { title: '가'.repeat(61) }, { memo: '가'.repeat(1001) }, { kind: '기타' }, { date: '내일' }, { schoolId: 'B' }]) await no(set(at('t'), { ...v, ...bad }));
  await no(set(at('t', 'zz'), v)); await no(remove(at('s'))); await no(remove(at('l', two))); await ok(remove(at('l'))); await ok(remove(at('t', 'all')));
});
test('내 기록은 교사가 확인해 준 것만 본다', async () => {
  const key = '1학년-1반-7-가', rec = (more = {}) => ({ schoolId: 'A', grade: '1학년', classNum: '1반', classKey: '1학년-1반', num: '7', name: '가', studentKey: key, ...more });
  const mine = (uid, p, k = key) => query(ref(as(uid), `${p}/A`), orderByChild('studentKey'), equalTo(k)), acc = (uid, who = 's') => ref(as(uid), `record_access/A/${who}`), LOGS = ['attendances', 'merit_logs'];
  for (const p of LOGS) { await ok(set(ref(as('t'), `${p}/A/1`), rec())); await ok(set(ref(as('t'), `${p}/A/2`), rec({ num: '8', studentKey: '1학년-1반-8-가' }))); await ok(set(ref(as('t'), `${p}/A/3`), rec({ studentKey: null }))); await no(set(ref(as('t'), `${p}/A/4`), rec({ studentKey: '1학년-1반-8-가' }))); }
  // 확인 전에는 값이 없는 조회로도 볼 수 없다.
  for (const p of LOGS) for (const k of [key, null]) await no(get(mine('s', p, k)));
  for (const uid of ['s', 'l', 'f', 'x']) await no(set(acc(uid), key));
  for (const bad of ['7', '1학년-1반-7-', { a: 1 }, true]) await no(set(acc('t'), bad)); await no(set(acc('t', 'x'), key));
  await ok(set(acc('t'), key)); await ok(get(acc('s'))); await no(get(acc('s2'))); await no(get(acc('f'))); await ok(get(ref(as('t'), 'record_access/A'))); await no(get(ref(as('s'), 'record_access/A')));
  for (const p of LOGS) { await ok(get(mine('s', p))); await no(get(mine('s', p, '1학년-1반-8-가'))); await no(get(mine('s', p, null))); await no(get(mine('s2', p))); await no(get(ref(as('s'), `${p}/A`))); await no(get(ref(as('s'), `${p}/A/1`))); await no(get(query(ref(as('s'), `${p}/A`), orderByChild('studentKey')))); }
  // 번호나 이름을 바꿔도 볼 수 있는 기록은 그대로다.
  await ok(update(ref(as('s'), 'users/s'), { num: '8', displayName: '나' })); await no(get(mine('s', 'merit_logs', '1학년-1반-8-가'))); await ok(get(mine('s', 'merit_logs')));
  await no(set(acc('s'), '1학년-1반-8-가')); await ok(remove(acc('t'))); await no(get(mine('s', 'merit_logs')));
  await ok(set(acc('t'), key)); await ok(update(ref(as('s')), { 'users/s': null, 'class_locks/A/s': '1-1', 'record_access/A/s': null }));
  await ok(set(acc('t', 's2'), key)); await ok(update(ref(as('t')), { 'users/s2': null, 'record_access/A/s2': null }));
});
test('상벌점은 교사만, 학급비는 학생회부터 고치고, 지워진 기록은 되살아나지 않는다', async () => {
  const log = { schoolId: 'A', grade: '1학년', classNum: '1반', num: '7', name: '가', studentKey: '1학년-1반-7-가', score: 1, reason: 'r', date: '2026-12-25' }, fund = { schoolId: 'A', type: '수입', title: 't', amount: 1, memo: '', date: '2026-12-25' };
  const { schoolId: _, ...toLog } = { ...log, num: '8', studentKey: '1학년-1반-8-가', score: -2 }, { schoolId: __, ...toFund } = { ...fund, type: '지출', amount: 500 };
  for (const [p, v, to, yes, not] of [['merit_logs', log, toLog, ['t'], ['f', 'l', 's', 'x']], ['funds', fund, toFund, ['t', 'f'], ['l', 's', 'x']]]) {
    const at = (uid, id = 1) => ref(as(uid), `${p}/A/${id}`), by = (uid) => ({ editedUid: uid, editedBy: uid, editedAt: serverTimestamp() });
    await no(set(at('t'), { ...v, ...by('t') }));
    await ok(set(at('t'), v));
    // 등록 직후 연결이 끊기면 폰이 같은 내용을 다시 보낸다. 똑같으면 받고, 다르면 거절한다.
    await ok(set(at('t', 3), v)); await ok(set(at('t', 3), v)); await no(update(at('t', 3), to)); await no(set(at('t', 3), { ...v, ...to })); await no(set(at('t', 3), { ...v, date: '2020-01-01' }));
    for (const uid of not) await no(update(at(uid), { ...to, ...by(uid) })); for (const uid of yes) await ok(update(at(uid), { ...to, ...by(uid) }));
    // 고친 사람과 때를 빼거나 속일 수 없다. 통째로 덮어써도 마찬가지다.
    await no(update(at('t'), to)); await no(set(at('t'), v)); await no(update(at('t'), { editedBy: null, editedAt: null, editedUid: null }));
    for (const bad of [{ editedUid: 'f' }, { editedBy: '남' }, { editedAt: 1 }]) await no(update(at('t'), { ...to, ...by('t'), ...bad }));
    for (const uid of yes) await no(update(at(uid, 2), { ...to, ...by(uid) }));
    await no(update(at('t'), { schoolId: 'B', ...by('t') }));
    if (p === 'merit_logs') await no(update(at('t'), { num: '9', ...by('t') }));
    await ok(remove(at('t')));
  }
});
test('알림은 글 하나에 한 번만 보낸다', async () => {
  const log = (uid, id, who = uid, school = 'A') => ref(as(uid), `push_log/${school}/${who}${id ? `/${id}` : ''}`);
  for (const uid of ['t', 'f', 'l']) { await ok(set(log(uid, 2), true)); await no(set(log(uid, 2), true)); await ok(set(log(uid, 1), true)); await no(set(log(uid, 2), true)); await no(remove(log(uid, 2))); await no(get(log(uid))); }
  // 예전 방식으로 적힌 번호 하나는 새 기록이 자리를 대신한다.
  await env.withSecurityRulesDisabled((c) => set(ref(c.database(), 'push_log/A/t'), 5)); await ok(set(log('t', 6), true));
  await no(set(log('s', 1), true)); await no(set(log('t', 3, 'f'), true)); await no(set(log('t', 3, 't', 'B'), true)); await no(set(log('t', 3), 'x')); await no(set(log('t', 'x'), true)); await no(set(log('t'), 3));
  // 회원 정보와 함께일 때만 지운다. 따로 지우면 같은 글을 다시 알릴 수 있기 때문이다.
  await no(remove(log('t'))); await no(remove(log('t', null, 'f')));
  await ok(update(ref(as('l')), { 'users/l': null, 'class_locks/A/l': '1-1', 'push_log/A/l': null })); await ok(update(ref(as('t')), { 'users/f': null, 'record_access/A/f': null, 'push_log/A/f': null }));
});
const G = { id: 1766570000001, schoolId: 'A', title: 'g', ownerUid: 's', membersData: 's' }, gid = String(G.id), work = { schoolId: 'A', gid, projectId: G.id, taskName: 't', status: '대기' };
test('모둠 자료는 만든 사람, 승인된 모둠원, 교사만 바꾼다', async () => {
  await ok(set(ref(as('s'), `project_groups/A/${gid}`), G));
  for (const p of ['project_tasks', 'project_resources']) {
    await ok(set(ref(as('s'), `${p}/A/1`), work)); await no(get(ref(as('x'), `${p}/A`)));
    await no(set(ref(as('s2'), `${p}/A/2`), work)); await no(update(ref(as('s2'), `${p}/A/1`), { status: '완료' })); await no(remove(ref(as('l'), `${p}/A/1`)));
    await ok(update(ref(as('t'), `${p}/A/1`), { status: '완료' }));
  }
  await no(set(ref(as('s'), 'project_tasks/A/3'), { ...work, gid: 'none' })); await no(set(ref(as('s'), 'project_tasks/A/3'), { ...work, projectId: 5 }));
  const mine = `project_groups/A/${gid}`;
  await no(set(ref(as('s2'), `${mine}/memberUids/s2`), 's2')); await no(set(ref(as('s2'), `${mine}/joinRequests/s2`), '다른이름')); await no(set(ref(as('s2'), `${mine}/joinRequests/l`), 'l')); await no(set(ref(as('x'), `${mine}/joinRequests/x`), 'x'));
  await ok(set(ref(as('s2'), `${mine}/joinRequests/s2`), 's2')); await no(update(ref(as('s2'), `${mine}`), { 'memberUids/s2': 's2', 'joinRequests/s2': null }));
  await ok(update(ref(as('s'), mine), { 'memberUids/s2': 's2', 'joinRequests/s2': null })); await ok(update(ref(as('s2'), 'project_tasks/A/1'), { status: '진행중' })); await no(update(ref(as('s2'), mine), { title: 'z' }));
  await ok(remove(ref(as('s2'), `${mine}/memberUids/s2`))); await no(remove(ref(as('s2'), 'project_tasks/A/1')));
  await ok(update(ref(as('s')), { [mine]: null, 'project_tasks/A/1': null, 'project_resources/A/1': null }));
});
test('모둠 자료와 평가는 모둠원과 교사만 읽는다', async () => {
  const team = { ...G, memberUids: { s2: 's2' } }, of = (uid, p, id = gid) => query(ref(as(uid), `${p}/A`), orderByChild('gid'), equalTo(id));
  await ok(set(ref(as('s'), `project_groups/A/${gid}`), team)); await ok(set(ref(as('l'), 'project_groups/A/99'), { ...G, id: 99, ownerUid: 'l' }));
  await ok(get(ref(as('l'), 'project_groups/A'))); await ok(get(ref(as('l'), 'project_tasks/A')));
  for (const p of ['project_resources', 'project_evaluations']) {
    for (const uid of ['s', 's2', 't']) await ok(get(of(uid, p)));
    await ok(get(ref(as('t'), `${p}/A`)));
    for (const uid of ['l', 'f', 'x']) await no(get(of(uid, p)));
    for (const uid of ['s', 's2', 'l', 'f', 'x', undefined]) await no(get(ref(as(uid), `${p}/A`)));
    await no(get(of('s2', p, '99'))); await no(get(of('s', p, 'none'))); await no(get(of('s', p, null))); await no(get(query(ref(as('s'), `${p}/A`), orderByChild('gid')))); await no(get(query(ref(as('s'), `${p}/A`), orderByChild('uploaderName'), equalTo(gid)))); await no(get(ref(as('s2'), `${p}/A/1`)));
  }
  await ok(set(ref(as('s2'), `project_groups/A/${gid}/memberUids/s2`), null)); await no(get(of('s2', 'project_resources')));
});
test('할 일은 모둠을 만든 사람, 그 할 일을 만든 사람, 교사만 지운다', async () => {
  const team = { ...G, memberUids: { s2: 's2', l: 'l' } }, at = (uid, id) => ref(as(uid), `project_tasks/A/${id}`), task = { ...work, taskName: 'a', status: '대기' };
  await ok(set(ref(as('s'), `project_groups/A/${gid}`), team));
  await ok(set(at('s2', 1), { ...task, createdBy: 's2' })); await no(set(at('s2', 2), { ...task, createdBy: 's' })); await ok(set(at('s2', 3), task));
  await no(remove(at('l', 1))); await no(update(at('l', 1), { createdBy: 'l' })); await no(update(at('l', 1), { taskName: 'b' })); await no(update(at('l', 3), { createdBy: 'l' })); await ok(update(at('l', 1), { status: '완료' }));
  await ok(set(ref(as('l'), 'project_groups/A/99'), { ...G, id: 99, ownerUid: 'l' })); await no(update(at('l', 1), { gid: '99', projectId: 99 }));
  await no(remove(at('s2', 3))); await ok(remove(at('s2', 1))); await ok(remove(at('s', 3))); await ok(set(at('s2', 4), { ...task, createdBy: 's2' })); await ok(remove(at('t', 4)));
});
test('상호평가는 다른 모둠원에게 한 사람당 하나만 남긴다', async () => {
  const names = { ...G, membersData: 's, s2, 김.수', memberUids: { s2: '둘째' } }, ev = (uid, target, id = `${gid}_${uid}_${target.replace(/[.#$[\]/]/g, '_')}`, more = {}) => set(ref(as(uid), `project_evaluations/A/${id}`), { ...work, evaluatorUid: uid, evaluatorName: uid, targetMemberName: target, ...more });
  await ok(set(ref(as('s'), `project_groups/A/${gid}`), names));
  await ok(ev('s2', 's')); await ok(ev('s2', 's', undefined, { comment: '고침' })); await ok(ev('s2', '김.수')); await no(ev('s2', 's', '123')); await no(ev('s2', 's', `${gid}_s2_다른이름`));
  await no(ev('s2', 's2')); await no(ev('s2', '둘째')); await no(ev('s', 's')); await no(ev('l', 's')); await no(ev('s2', 's', `${gid}_s_s`, { evaluatorUid: 's' }));
  await no(remove(ref(as('s2'), `project_evaluations/A/${gid}_s2_s`))); await ok(remove(ref(as('s'), `project_evaluations/A/${gid}_s2_s`)));
});
