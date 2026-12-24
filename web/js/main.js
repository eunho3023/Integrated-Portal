import { onAuthStateChanged } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-auth.js';
import { auth, at, onValue, state, can, ROLES, emulated } from './db.js';
import { h, btn, live, message } from './ui.js';
import { authPage, schoolPage, logout } from './auth.js';
import { PAGES } from './pages.js';

const root = document.getElementById('app');
let stops = [];        // 지금 화면이 듣고 있는 실시간 연결
let sessionStops = []; // 로그인한 동안 유지하는 연결
const stopAll = (a) => a.splice(0).forEach((f) => f());

const allowed = () => Object.entries(PAGES).filter(([, p]) => can(p.role || 'student'));

function render() {
  stopAll(stops);
  if (!state.user) return root.replaceChildren(authPage());
  if (!state.profile) return root.replaceChildren(schoolPage());
  if (!state.school) return root.replaceChildren(h('p', { cls: 'center muted' }, '학교 정보를 불러오는 중…'));
  const pages = allowed();
  const key = pages.some(([k]) => k === location.hash.slice(1)) ? location.hash.slice(1) : 'home';
  const page = PAGES[key];
  const nav = h('nav', { 'aria-label': '메뉴', id: 'menu' },
    h('div', { cls: 'brand' }, h('strong', {}, state.school.name), h('span', { cls: 'muted' }, `${state.profile.displayName} · ${ROLES[state.profile.role]}`)),
    pages.map(([k, p]) => h('a', { href: `#${k}`, 'aria-current': k === key ? 'page' : null }, p.title)));
  const toggle = h('button', { type: 'button', cls: 'small', 'aria-expanded': 'false', 'aria-controls': 'menu', onclick: () => toggle.setAttribute('aria-expanded', nav.classList.toggle('open')) }, '메뉴');
  const body = h('div', { cls: 'stack' });
  root.replaceChildren(h('div', { cls: 'topbar' }, toggle, h('strong', {}, state.school.name)),
    h('div', { cls: 'shell' }, nav, h('main', {}, h('header', {}, h('h1', {}, page.title), btn('로그아웃', logout, { cls: 'small' })), emulated && h('p', { cls: 'muted' }, '테스트용 에뮬레이터에 연결됨'), body)));
  document.title = `${page.title} · 통합 관리 시스템`;
  // watch: 데이터가 바뀔 때마다 그 부분만 다시 그립니다.
  const watch = (ref, draw) => {
    const slot = h('div', { cls: 'stack' }, h('p', { cls: 'muted' }, '불러오는 중…'));
    const redraw = live(slot);
    stops.push(onValue(ref, (s) => redraw(() => slot.replaceChildren(...[draw(s)].flat(9).filter(Boolean))), (e) => slot.replaceChildren(h('p', { cls: 'error' }, message(e)))));
    return slot;
  };
  body.append(...[page.draw(watch, (r, f) => stops.push(onValue(r, f, (e) => console.error(e))))].flat(9).filter(Boolean));
}

window.addEventListener('hashchange', () => { render(); scrollTo(0, 0); });
onAuthStateChanged(auth, (user) => {
  stopAll(sessionStops);
  Object.assign(state, { user, profile: null, school: null });
  if (!user) return render();
  let schoolStop = null, schoolId = null;
  sessionStops.push(() => schoolStop?.());
  sessionStops.push(onValue(at(`users/${user.uid}`), (s) => {
    state.profile = s.val();
    if (state.profile?.schoolId !== schoolId) {
      schoolStop?.(); schoolStop = null; state.school = null; schoolId = state.profile?.schoolId;
      if (schoolId) schoolStop = onValue(at(`schools/${schoolId}`), (x) => { state.school = x.val(); render(); }, (e) => root.replaceChildren(h('p', { cls: 'center error' }, message(e))));
    }
    render();
  }, (e) => root.replaceChildren(h('div', { cls: 'center' }, h('p', { cls: 'error' }, message(e)), h('p', { cls: 'muted' }, '데이터베이스 규칙이 아직 배포되지 않았을 수 있어요.'), btn('로그아웃', logout)))));
});
