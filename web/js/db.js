import { initializeApp } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-app.js';
import { getAuth, connectAuthEmulator } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-auth.js';
import { getDatabase, connectDatabaseEmulator, ref, onValue, get, set as rawSet, update as rawUpdate, remove as rawRemove, push as rawPush, increment } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-database.js';
import { firebaseConfig } from './config.js';
import { toast } from './ui.js';

// 내 컴퓨터에서 ?emu=1 로 열면 실제 데이터 대신 에뮬레이터를 씁니다.
const local = ['localhost', '127.0.0.1'].includes(location.hostname);
if (local && new URLSearchParams(location.search).has('emu')) sessionStorage.emu = '1';
export const emulated = local && sessionStorage.emu === '1';

const app = initializeApp(emulated ? { ...firebaseConfig, projectId: 'demo-portal', databaseURL: 'https://demo-portal-default-rtdb.firebaseio.com' } : firebaseConfig);
export const auth = getAuth(app);
export const db = getDatabase(app);
if (emulated) {
  connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
  connectDatabaseEmulator(db, '127.0.0.1', 9000);
}
export { ref, onValue, get, increment };

// 인터넷이 끊기면 저장이 아무 말 없이 멈추므로, 잠깐 기다려 보고 안 되면 알립니다. 적은 글은 화면에 그대로 남습니다.
let online = false, waiting = 0, slow;
const wakers = new Set();
onValue(ref(db, '.info/connected'), (s) => { online = !!s.val(); if (online) { wakers.forEach((f) => f()); wakers.clear(); } });
const after = (ms, text) => new Promise((_, no) => setTimeout(() => no(new Error(text)), ms));
const connected = () => online || Promise.race([new Promise((ok) => wakers.add(ok)), after(3000, '인터넷에 연결되지 않아 저장하지 못했어요. 연결을 확인하고 다시 해 주세요.')]);
const saving = (work) => async (...a) => {
  await connected();
  // 답을 끝까지 기다립니다. 도중에 그만두면 버튼이 다시 켜져 같은 기록이 두 번 저장될 수 있습니다.
  // 한 반을 한꺼번에 저장해도 안내는 한 번만 띄웁니다.
  if (!waiting++) slow = setTimeout(() => toast('연결이 느려요. 연결되면 저절로 저장되니 화면을 닫지 말고 기다려 주세요.'), 10000);
  try { await work(...a); } finally { if (!--waiting) clearTimeout(slow); }
};
export const set = saving(rawSet), update = saving(rawUpdate), remove = saving(rawRemove);
// 저장한 뒤 답을 받기 전에 끊기면 한 번 더 보내다 거절됩니다. 새로 만든 기록이 서버에 있으면 저장된 것입니다.
export const created = async (where, work) => { try { return await work(); } catch (e) { if (!(await get(where).catch(() => null))?.exists()) throw e; } };
export const push = (to, value) => { const r = rawPush(to); return created(r, () => set(r, value)); };
addEventListener('beforeunload', (e) => { if (waiting) e.preventDefault(); });

export const state = { user: null, profile: null, school: null };
const RANK = { student: 0, leader: 1, staff: 2, teacher: 3 };
export const ROLES = { student: '학생', leader: '반장·실장', staff: '학생회', teacher: '교사' };
export const can = (role) => RANK[state.profile?.role] >= RANK[role];

export const at = (path) => ref(db, path);
export const col = (name, id) => at(`${name}/${state.profile.schoolId}${id != null ? `/${id}` : ''}`);

// 앱은 밀리초 시각을 기록 번호로 씁니다. 연속으로 만들어도 겹치지 않게 합니다.
let last = 0;
export const newId = () => (last = Math.max(Date.now(), last + 1));
export async function add(name, data, old) {
  const id = old ?? newId(), save = () => set(col(name, id), { id, schoolId: state.profile.schoolId, ...data });
  await (old == null ? created(col(name, id), save) : save());
  return id;
}
export const patch = (name, id, data) => update(col(name, id), data);
export const drop = (name, id) => remove(col(name, id));
export const list = (snap) => { const out = []; snap.forEach((c) => { out.push({ ...c.val(), id: c.key }); }); return out; };
