import { initializeApp } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-app.js';
import { getAuth, connectAuthEmulator } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-auth.js';
import { getDatabase, connectDatabaseEmulator, ref, onValue, get, set, update, remove, push, increment } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-database.js';
import { firebaseConfig } from './config.js';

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
export { ref, onValue, get, set, update, remove, push, increment };

export const state = { user: null, profile: null, school: null };
const RANK = { student: 0, leader: 1, staff: 2, teacher: 3 };
export const ROLES = { student: '학생', leader: '반장·실장', staff: '학생회', teacher: '교사' };
export const can = (role) => RANK[state.profile?.role] >= RANK[role];

export const at = (path) => ref(db, path);
export const col = (name, id) => at(`${name}/${state.profile.schoolId}${id != null ? `/${id}` : ''}`);

// 앱은 밀리초 시각을 기록 번호로 씁니다. 연속으로 만들어도 겹치지 않게 합니다.
let last = 0;
export const newId = () => (last = Math.max(Date.now(), last + 1));
export async function add(name, data, id = newId()) { await set(col(name, id), { id, schoolId: state.profile.schoolId, ...data }); return id; }
export const patch = (name, id, data) => update(col(name, id), data);
export const drop = (name, id) => remove(col(name, id));
export const list = (snap) => { const out = []; snap.forEach((c) => { out.push({ ...c.val(), id: c.key }); }); return out; };
