import { createUserWithEmailAndPassword, signInWithEmailAndPassword, sendPasswordResetEmail, signOut } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-auth.js';
import { auth, at, get, set, state } from './db.js';
import { h, form, field, card, btn, run, empty } from './ui.js';
import { findSchools } from './neis.js';

// 예전 버전에서 아이디로 가입한 회원은 아이디와 비밀번호를 그대로 씁니다. 앱의 AuthRepository.kt 와 같아야 합니다.
const signIn = ({ email, password }) => {
  if (email.includes('@')) return signInWithEmailAndPassword(auth, email, password);
  const id = email.toLowerCase();
  const local = /^[a-z0-9_-]+$/.test(id) ? id : `u-${[...new TextEncoder().encode(id)].map((b) => b.toString(16).padStart(2, '0')).join('')}`;
  return signInWithEmailAndPassword(auth, `${local}@ip-users.example.com`, `ip:${password.trim()}`);
};

export function authPage() {
  const box = h('div', { cls: 'auth stack' });
  const show = (mode) => {
    const email = mode === 'login' ? field('이메일 (예전 회원은 아이디)', 'email', { autocomplete: 'username', autocapitalize: 'none', wide: true })
      : field('이메일', 'email', { type: 'email', autocomplete: 'email', wide: true });
    const pw = field('비밀번호', 'password', { type: 'password', wide: true, minlength: mode === 'join' ? 8 : null, autocomplete: mode === 'join' ? 'new-password' : 'current-password' });
    const views = {
      login: () => card('로그인', form([email, pw], '로그인', signIn, { keep: true }),
        h('div', { cls: 'row' }, btn('회원가입', () => show('join'), { cls: 'small' }), btn('비밀번호 재설정', () => show('reset'), { cls: 'small' }))),
      join: () => card('회원가입', empty('비밀번호는 8자 이상으로 정해 주세요. 학교는 다음 화면에서 선택해요.'),
        form([email, pw], '가입하기', (d) => createUserWithEmailAndPassword(auth, d.email, d.password), { keep: true }),
        h('div', { cls: 'row' }, btn('로그인으로 돌아가기', () => show('login'), { cls: 'small' }))),
      reset: () => card('비밀번호 재설정', h('p', { cls: 'muted' }, '예전에 아이디로 가입한 계정은 메일이 없어서 여기서 재설정할 수 없어요. 스쿨노트 관리자에게 문의해 주세요.'), form([email], '재설정 메일 받기', (d) => sendPasswordResetEmail(auth, d.email), { done: '가입된 이메일이면 재설정 메일이 도착해요.' }),
        h('div', { cls: 'row' }, btn('로그인으로 돌아가기', () => show('login'), { cls: 'small' }))),
    };
    box.replaceChildren(h('h1', {}, '스쿨노트'), views[mode]());
  };
  show('login');
  return box;
}

const code8 = () => [...crypto.getRandomValues(new Uint8Array(8))].map((n) => 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'[n % 32]).join('');
const clean = (v) => String(Number(v));

async function saveProfile(d, role, schoolId, joinCode) {
  await set(at(`users/${state.user.uid}`), {
    uid: state.user.uid, displayName: d.displayName, role, schoolId, joinCode: joinCode || null,
    grade: clean(d.grade || 1), classNum: clean(d.classNum || 1), num: clean(d.num || 1), createdAt: Date.now(),
  });
}
async function join(d) {
  const code = d.code.toUpperCase();
  if (!/^[A-Z0-9]{8}$/.test(code)) throw new Error('초대 코드는 영문과 숫자 8자리예요.');
  const invite = (await get(at(`invite_codes/${code}`))).val();
  if (!invite) throw new Error('초대 코드를 찾을 수 없어요. 다시 확인해 주세요.');
  await saveProfile(d, 'student', invite.schoolId, code);
}
async function create(d, school) {
  const schoolId = `sch_${crypto.randomUUID().replaceAll('-', '').slice(0, 16)}`, inviteCode = code8();
  await set(at(`schools/${schoolId}`), { schoolId, name: school.name, inviteCode, createdAt: Date.now(), ownerUid: state.user.uid, neisOffice: school.office || null, neisCode: school.code || null });
  await set(at(`invite_codes/${inviteCode}`), { inviteCode, schoolId });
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
  return h('div', { cls: 'auth stack' }, h('h1', {}, '학교 연결하기'),
    card('초대 코드로 들어가기', empty('선생님께 받은 8자리 코드를 입력해 주세요.'),
      form([field('초대 코드', 'code', { maxlength: 8, wide: true, autocapitalize: 'characters' }), name(), number('학년', 'grade', 6), number('반', 'classNum', 30), number('번호', 'num', 60)], '들어가기', join, { keep: true })),
    card('학교 새로 만들기', empty('교사용이에요. 만든 사람이 이 학교의 교사가 되고, 초대 코드를 나눠 줄 수 있어요.'), search, results),
    btn('로그아웃', () => signOut(auth)));
}
export const logout = () => run(() => signOut(auth), '로그아웃했어요.');

