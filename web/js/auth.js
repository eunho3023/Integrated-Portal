import { createUserWithEmailAndPassword, signInWithEmailAndPassword, sendPasswordResetEmail, signOut, EmailAuthProvider, reauthenticateWithCredential, deleteUser } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-auth.js';
import { query, orderByChild, equalTo } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-database.js';
import { auth, at, get, set, update, created, state, list } from './db.js';
import { h, form, field, card, btn, run, empty, clockCard, formBox } from './ui.js';
import { findSchools } from './neis.js';

// 예전 버전에서 아이디로 가입한 회원은 아이디와 비밀번호를 그대로 씁니다. 앱의 AuthRepository.kt 와 같아야 합니다.
const signIn = ({ email, password }) => {
  if (email.includes('@')) return signInWithEmailAndPassword(auth, email, password);
  const id = email.toLowerCase();
  const local = /^[a-z0-9_-]+$/.test(id) ? id : `u-${[...new TextEncoder().encode(id)].map((b) => b.toString(16).padStart(2, '0')).join('')}`;
  return signInWithEmailAndPassword(auth, `${local}@ip-users.example.com`, `ip:${password.trim()}`);
};

const features = () => h('div', { cls: 'a-purple' }, card('🛠️ 포털 주요 제공 기능', [
  ['📦 통합 대여 대장', '학교 비품, 교복 등 대여 물품을 스마트하게 관리하고 승인하세요.'],
  ['💬 익명 소통 창구', '이름이 보이지 않는 건의함으로 학교 생활을 개선하세요.'],
  ['📊 편리한 학급 도구', '출석 체크, 교복 상태 점검, 벌점 관리, 청소 당번, 학급 장부, 자리 배치까지!'],
  ['🔍 스마트 분실물 센터', '잃어버린 물건을 실시간 사진 및 장소 정보로 쉽게 찾으세요.'],
].map(([t, d]) => h('div', {}, h('strong', {}, t), empty(d)))));

export function authPage() {
  const box = h('div', { cls: 'auth stack' });
  const clock = clockCard();
  const show = (mode) => {
    const email = mode === 'login' ? field('이메일 (예전 회원은 아이디)', 'email', { autocomplete: 'username', autocapitalize: 'none', wide: true })
      : field('이메일', 'email', { type: 'email', autocomplete: 'email', wide: true });
    const pw = field('비밀번호', 'password', { type: 'password', wide: true, minlength: mode === 'join' ? 8 : null, autocomplete: mode === 'join' ? 'new-password' : 'current-password' });
    const views = {
      login: () => card('🔐 로그인', empty('웹과 앱에서 같은 계정을 씁니다.'), form([email, pw], '로그인', signIn, { keep: true }),
        h('div', { cls: 'row' }, btn('회원가입', () => show('join'), { cls: 'small' }), btn('비밀번호 재설정', () => show('reset'), { cls: 'small' }))),
      join: () => card('🔐 회원가입', empty('비밀번호는 8자 이상으로 정해 주세요. 학교는 다음 화면에서 선택해요.'),
        form([email, pw], '가입하기', (d) => createUserWithEmailAndPassword(auth, d.email, d.password), { keep: true }),
        h('div', { cls: 'row' }, btn('로그인으로 돌아가기', () => show('login'), { cls: 'small' }))),
      reset: () => card('🔐 비밀번호 재설정', h('p', { cls: 'muted' }, '예전에 아이디로 가입한 계정은 메일이 없어서 여기서 재설정할 수 없어요. 스쿨노트 관리자에게 문의해 주세요.'), form([email], '재설정 메일 받기', (d) => sendPasswordResetEmail(auth, d.email), { done: '가입된 이메일이면 재설정 메일이 도착해요.' }),
        h('div', { cls: 'row' }, btn('로그인으로 돌아가기', () => show('login'), { cls: 'small' }))),
    };
    box.replaceChildren(h('h1', {}, '🏫 스쿨노트'), clock, views[mode](), features());
  };
  show('login');
  return box;
}

const code8 = () => [...crypto.getRandomValues(new Uint8Array(8))].map((n) => 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'[n % 32]).join('');
const clean = (v) => String(Number(v));

// 학교를 떠날 때 있던 반을 남깁니다. 돌아올 때 다른 반이 되지 못하게 서버가 이 기록과 견줍니다.
const lockClass = () => { const p = state.profile; return p?.grade && p.role !== 'teacher' ? { [`class_locks/${p.schoolId}/${state.user.uid}`]: `${p.grade}-${p.classNum}` } : {}; };
async function saveProfile(d, role, schoolId, joinCode) {
  await update(at('/'), { ...lockClass(), [`users/${state.user.uid}`]: {
    uid: state.user.uid, displayName: d.displayName, role, schoolId, joinCode: joinCode || null,
    grade: clean(d.grade || 1), classNum: clean(d.classNum || 1), num: clean(d.num || 1), createdAt: Date.now(),
  } });
}
async function join(d) {
  const code = d.code.toUpperCase();
  if (!/^[A-Z0-9]{8}$/.test(code)) throw new Error('초대 코드는 영문과 숫자 8자리예요.');
  const invite = (await get(at(`invite_codes/${code}`))).val();
  if (!invite) throw new Error('초대 코드를 찾을 수 없어요. 다시 확인해 주세요.');
  if (invite.schoolId === state.profile?.schoolId) throw new Error('이미 이 학교에 있어요. 초대 코드 칸을 비우고 저장해 주세요.');
  const [grade, room] = (await get(at(`class_locks/${invite.schoolId}/${state.user.uid}`))).val()?.split('-') ?? [];
  if (grade && (grade !== clean(d.grade || 1) || room !== clean(d.classNum || 1))) throw new Error(`전에 이 학교에서 ${grade}학년 ${room}반이었어요. 그 반으로 들어온 뒤 선생님께 바꿔 달라고 해 주세요.`);
  await saveProfile(d, 'student', invite.schoolId, code);
  // 자기가 만든 학교로 돌아온 사람은 다시 교사가 됩니다. 앱의 AuthRepository.joinSchool 과 같습니다.
  if ((await get(at(`schools/${invite.schoolId}/ownerUid`))).val() === state.user.uid) await update(at(`users/${state.user.uid}`), { role: 'teacher' });
}
// 하나뿐인 교사가 떠나면 학교를 관리할 사람이 없으므로 막습니다. 혼자 있는 학교는 떠날 수 있습니다.
async function keepTeacher() {
  if (state.profile?.role !== 'teacher') return;
  const others = list(await get(query(at('users'), orderByChild('schoolId'), equalTo(state.profile.schoolId)))).filter((u) => u.id !== state.user.uid);
  if (others.length && !others.some((u) => u.role === 'teacher')) throw new Error('이 학교에 교사가 한 분뿐이에요. 구성원 메뉴에서 다른 분을 먼저 교사로 정해 주세요.');
}
async function create(d, school) {
  const schoolId = `sch_${crypto.randomUUID().replaceAll('-', '').slice(0, 16)}`, inviteCode = code8();
  await set(at(`schools/${schoolId}`), { schoolId, name: school.name, createdAt: Date.now(), ownerUid: state.user.uid, neisOffice: school.office || null, neisCode: school.code || null });
  const codeAt = at(`invite_codes/${inviteCode}`);
  await created(codeAt, () => set(codeAt, { inviteCode, schoolId }));
  await saveProfile(d, 'teacher', schoolId);
}

// 로그인은 했지만 아직 소속 학교가 없는 사람에게 보입니다.
export function schoolPage() {
  const number = (label, name, max) => field(label, name, { type: 'number', min: 1, max, inputmode: 'numeric' });
  const name = () => field('이름', 'displayName', { maxlength: 30, wide: true, autocomplete: 'name' });
  const results = h('div', { cls: 'stack' });
  const pick = (school) => results.replaceChildren(h('h3', {}, school.name), empty(school.address || '직접 입력한 이름이에요. 급식은 조회할 수 없어요.'),
    form([name()], '이 학교로 만들기', (d) => create(d, school), { done: '학교를 만들었어요.', keep: true }));
  const search = form([field('학교 이름', 'q', { minlength: 2, wide: true })], '학교 찾기', async ({ q }) => {
    const found = await findSchools(q);
    results.replaceChildren(...found.map((s) => h('div', { cls: 'row between' }, h('div', {}, s.name, empty(s.address || s.region)), btn('선택', () => pick(s), { cls: 'small' }))),
      found.length ? empty('5곳까지만 보여요. 없으면 이름을 더 정확히 적어 주세요.') : empty('찾는 학교가 없어요.'),
      btn(`"${q}" 이름 그대로 만들기`, () => pick({ name: q }), { cls: 'small' }));
  }, { keep: true });
  return h('div', { cls: 'auth stack' }, h('h1', {}, '🏫 학교 연결'),
    card('🔑 초대 코드로 참여', empty('선생님께 받은 8자리 코드를 입력해 주세요.'),
      form([field('초대 코드', 'code', { maxlength: 8, wide: true, autocapitalize: 'characters' }), name(), number('학년', 'grade', 6), number('반', 'classNum', 30), number('번호', 'num', 60)], '들어가기', join, { keep: true })),
    card('🏫 새 학교 만들기', empty('교사용이에요. 만든 사람이 이 학교의 교사가 되고, 초대 코드를 나눠 줄 수 있어요.'), search, results),
    btn('로그아웃', () => signOut(auth)));
}
const ofSchool = (name) => query(at(name), orderByChild('schoolId'), equalTo(state.profile.schoolId));
/** 우리 학교의 초대 코드. 교사만 읽을 수 있습니다. */
export const inviteCodes = () => ofSchool('invite_codes');
// 학교를 만든 사람은 코드 없이도 교사가 될 수 있습니다. 그 사람이 교사가 아니게 되면 지금 바꾸는 교사가 이어받습니다. back 은 다시 교사가 되는 사람입니다. 앱의 takeOver 와 같습니다.
export async function takeOver(gone, back) {
  const { schoolId, ownerUid } = state.school;
  if (ownerUid === back) return {};
  if (ownerUid !== gone && list(await get(ofSchool('users'))).some((u) => u.id === ownerUid && u.role === 'teacher')) return {};
  return { [`schools/${schoolId}/ownerUid`]: state.user.uid };
}
// 옛 코드를 함께 지워, 퍼진 코드로는 더 이상 가입할 수 없게 합니다.
const changeCode = async (more) => {
  const code = code8(), old = list(await get(inviteCodes()));
  return created(at(`invite_codes/${code}`), () => update(at('/'), { ...more, ...Object.fromEntries(old.map((x) => [`invite_codes/${x.id}`, null])), [`invite_codes/${code}`]: { inviteCode: code, schoolId: state.profile.schoolId } }));
};
export const newInviteCode = async () => changeCode(await takeOver());
// 내보낸 사람이 알고 있는 코드로 바로 다시 들어오지 않게, 코드도 함께 바꿀 수 있습니다.
export const removeMember = (u) => formBox(`${u.displayName} 님을 내보낼까요?`, [h('p', { cls: 'wide' }, '학교 자료를 볼 수 없게 돼요. 지금 초대 코드를 알고 있으면 다시 들어올 수 있어요.'),
  h('label', { cls: 'wide check' }, h('input', { type: 'checkbox', name: 'code', checked: true }), '초대 코드도 새로 만들기'), h('p', { cls: 'wide muted' }, '새로 만들면 예전 코드로는 아무도 가입할 수 없어요. 이미 가입한 사람은 그대로예요.')], '내보내기',
async (d) => { const sid = state.profile.schoolId; const gone = { ...(await takeOver(u.id)), [`users/${u.id}`]: null, [`record_access/${sid}/${u.id}`]: null, [`push_log/${sid}/${u.id}`]: null }; return d.code ? changeCode(gone) : update(at('/'), gone); }, { danger: true, done: '내보냈어요.' });
export const logout = () => run(() => signOut(auth), '로그아웃했어요.');


const OLD_ID = '@ip-users.example.com';
export function editProfile() {
  const p = state.profile, mail = state.user.email || '';
  const number = (label, name, max) => field(label, name, { type: 'number', min: 1, max, value: p[name] || 1 });
  // 학년과 반은 교사만 바꿉니다. 다른 학교로 옮길 때는 새 학년과 반을 적습니다.
  const room = [number('학년', 'grade', 6), number('반', 'classNum', 30)], moving = (code) => !!code;
  const lock = (code = '') => room.forEach((x) => { const box = x.querySelector('input'); box.disabled = p.role !== 'teacher' && !moving(code); if (box.disabled) box.value = box.defaultValue; });
  lock();
  formBox('✏️ 회원 정보 수정', [field('이름', 'displayName', { maxlength: 30, value: p.displayName, wide: true, autocomplete: 'name' }),
    room, number('번호', 'num', 60), p.role !== 'teacher' && h('p', { cls: 'muted wide' }, '학년과 반은 선생님이 바꿔 줄 수 있어요.'),
    field('다른 학교 초대 코드 (선택)', 'code', { maxlength: 8, required: false, wide: true, autocapitalize: 'characters', oninput: (e) => lock(e.target.value.trim()) }), h('p', { cls: 'muted wide' }, '초대 코드를 적으면 그 학교로 옮기고, 역할은 학생이 돼요. 내가 만든 학교로 돌아갈 때만 교사가 돼요.')], '저장하기', async (d) => {
    d.grade ??= p.grade || 1; d.classNum ??= p.classNum || 1; // 잠긴 칸은 값이 오지 않습니다.
    if (moving(d.code)) { await keepTeacher(); await join(d); }
    await update(at(`users/${state.user.uid}`), { displayName: d.displayName, phoneNumber: null /* 예전에 받던 전화번호는 쓰지 않으므로 지웁니다. */, grade: clean(d.grade), classNum: clean(d.classNum), num: clean(d.num) });
  }, { done: '회원 정보를 고쳤어요.', extra: mail && !mail.endsWith(OLD_ID) && btn('🔑 비밀번호 변경 메일 받기', () => sendPasswordResetEmail(auth, mail), { cls: 'small', done: '비밀번호를 바꾸는 메일을 보냈어요.' }) });
}
// 되돌릴 수 없으므로 비밀번호를 다시 확인한 뒤에만 지웁니다.
export function withdraw() {
  formBox('회원 탈퇴', [h('p', { cls: 'wide' }, '계정과 회원 정보가 영구히 삭제되며 되돌릴 수 없어요. 지금 학교의 오답노트는 함께 지워지고, 학교에 남긴 다른 기록은 그대로 남아요.'), field('비밀번호 확인', 'password', { type: 'password', wide: true, autocomplete: 'current-password' })], '탈퇴하기', async ({ password }) => {
    const user = state.user, old = user.email.endsWith(OLD_ID);
    await reauthenticateWithCredential(user, EmailAuthProvider.credential(user.email, old ? `ip:${password.trim()}` : password));
    await keepTeacher();
    const sid = state.profile?.schoolId, mine = sid ? list(await get(query(at(`wrong_answers/${sid}`), orderByChild('studentUid'), equalTo(user.uid)))) : [];
    await update(at('/'), { ...lockClass(), [`users/${user.uid}`]: null, ...Object.fromEntries(mine.map((x) => [`wrong_answers/${sid}/${x.id}`, null])), ...(state.profile && { [`record_access/${state.profile.schoolId}/${user.uid}`]: null, [`push_log/${state.profile.schoolId}/${user.uid}`]: null }) });
    await deleteUser(user);
  }, { danger: true, done: '탈퇴했어요. 이용해 주셔서 고마워요.' });
}
