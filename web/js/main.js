import { onAuthStateChanged } from 'https://www.gstatic.com/firebasejs/11.10.0/firebase-auth.js';
import { auth, at, onValue, state, can, ROLES, emulated } from './db.js';
import { h, btn, live, message } from './ui.js';
import { authPage, schoolPage, logout, editProfile, withdraw } from './auth.js';
import { PAGES } from './pages.js';

const root = document.getElementById('app');
let stops = [];        // 지금 화면이 듣고 있는 실시간 연결
let sessionStops = []; // 로그인한 동안 유지하는 연결
const stopAll = (a) => a.splice(0).forEach((f) => f());

const allowed = () => Object.entries(PAGES).filter(([, p]) => can(p.role || 'student') && p.notFor !== state.profile.role);

const badge = h('span', { cls: 'badge off' }, 'OFFLINE');
onValue(at('.info/connected'), (s) => {
  badge.className = `badge ${s.val() ? 'on' : 'off'}`;
  badge.textContent = s.val() ? 'FIREBASE // ONLINE ⚡' : 'FIREBASE // OFFLINE ⚠️';
});

function render() {
  stopAll(stops);
  if (!state.user) return root.replaceChildren(authPage());
  if (!state.profile) return root.replaceChildren(schoolPage());
  if (!state.school) return root.replaceChildren(h('p', { cls: 'center muted' }, '학교 정보를 불러오는 중…'));
  const pages = allowed();
  const key = pages.some(([k]) => k === location.hash.slice(1)) ? location.hash.slice(1) : 'home';
  const page = PAGES[key];
  const { profile, school } = state;
  const links = () => pages.map(([k, p]) => h('a', { href: `#${k}`, cls: `a-${p.accent}`, 'aria-current': k === key ? 'page' : null }, p.title));
  const open = (on) => { nav.classList.toggle('open', on); toggle.setAttribute('aria-expanded', on); (on ? nav.querySelector('button') : toggle).focus(); };
  const nav = h('nav', { 'aria-label': '메뉴', id: 'menu', onkeydown: (e) => e.key === 'Escape' && open(false) },
    h('div', { cls: 'brand' }, h('div', {}, h('strong', {}, '🏫 메뉴 전체 카테고리'), h('span', { cls: 'muted' }, '이동할 기능 메뉴를 선택하세요')),
      h('button', { type: 'button', cls: 'small plain for-phone', 'aria-label': '메뉴 닫기', onclick: () => open(false) }, '✕')),
    links());
  const toggle = h('button', { type: 'button', cls: 'small for-phone', 'aria-expanded': 'false', 'aria-controls': 'menu', onclick: () => open(true) }, '☰ 메뉴');
  const tabs = h('div', { cls: 'tabs', role: 'navigation', 'aria-label': '빠른 메뉴' }, links());
  const body = h('div', { cls: `stack a-${page.accent}` });
  // 폰에서 메뉴 바깥을 누르면 닫습니다.
  const shell = h('div', { cls: 'shell', onclick: (e) => nav.classList.contains('open') && !nav.contains(e.target) && !toggle.contains(e.target) && open(false) }, nav, h('main', {},
    h('header', { cls: 'top' }, toggle, h('div', {}, h('strong', {}, '🏫 스쿨노트'), h('h1', { cls: 'now' }, `현재: ${page.title}`)), badge),
    h('div', { cls: 'who' }, h('div', {}, h('strong', {}, `👤 ${profile.displayName} (${ROLES[profile.role]})`), h('div', { cls: 'muted' }, `🏫 소속: ${school.name}`)), h('div', { cls: 'row' }, btn('✏️ 정보수정', editProfile, { cls: 'small' }), btn('로그아웃', logout, { cls: 'small plain' }), btn('회원탈퇴', withdraw, { cls: 'small danger' }))),
    tabs, emulated && h('p', { cls: 'muted' }, '테스트용 에뮬레이터에 연결됨'), body));
  document.querySelectorAll('dialog').forEach((d) => d.close('no'));
  root.replaceChildren(shell);
  const on = tabs.querySelector('[aria-current]');
  tabs.scrollLeft = on.offsetLeft - (tabs.clientWidth - on.offsetWidth) / 2;
  document.title = `${page.title.replace(/^\S+ /, '')} · 스쿨노트`;
  // watch: 데이터가 바뀔 때마다 그 부분만 다시 그립니다.
  const watch = (ref, draw) => {
    const slot = h('div', { cls: 'stack' }, h('p', { cls: 'muted' }, '불러오는 중…'));
    const redraw = live(slot);
    stops.push(onValue(ref, (s) => redraw(() => slot.replaceChildren(...[draw(s)].flat(9).filter(Boolean))), (e) => slot.replaceChildren(h('p', { cls: 'error' }, message(e)))));
    return slot;
  };
  body.append(...[page.draw(watch, (r, f, no = (e) => console.error(e)) => { const stop = onValue(r, f, no); stops.push(stop); return stop; })].flat(9).filter(Boolean));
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
