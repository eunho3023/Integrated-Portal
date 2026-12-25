// 화면을 만드는 작은 도우미. 글자는 항상 텍스트로 넣어 스크립트가 실행되지 않습니다.
export function h(tag, props = {}, ...kids) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(props || {})) {
    if (v == null || v === false) continue;
    if (k.startsWith('on')) el.addEventListener(k.slice(2), v);
    else if (k === 'value') { if (tag === 'input' || tag === 'textarea') el.defaultValue = v; else el.value = v; }
    else el.setAttribute(k === 'cls' ? 'class' : k, v === true ? '' : v);
  }
  el.append(...kids.flat(9).filter((x) => x != null && x !== false).map((x) => (x instanceof Node ? x : String(x))));
  return el;
}
export function toast(text) {
  const el = h('div', { cls: 'toast' }, text);
  document.getElementById('toasts').append(el);
  setTimeout(() => el.remove(), 3500);
}
const MESSAGES = {
  PERMISSION_DENIED: '권한이 없거나 허용되지 않는 요청이에요.',
  'auth/invalid-credential': '이메일 또는 비밀번호가 맞지 않아요.',
  'auth/requires-recent-login': '로그아웃했다가 다시 로그인한 뒤 해 주세요.',
  'auth/user-not-found': '이메일 또는 비밀번호가 맞지 않아요.',
  'auth/wrong-password': '이메일 또는 비밀번호가 맞지 않아요.',
  'auth/email-already-in-use': '이미 가입된 이메일이에요. 로그인해 주세요.',
  'auth/invalid-email': '이메일 주소를 다시 확인해 주세요.',
  'auth/weak-password': '비밀번호를 더 길게 정해 주세요.',
  'auth/too-many-requests': '시도가 너무 많았어요. 잠시 뒤 다시 해 주세요.',
  'auth/network-request-failed': '인터넷 연결을 확인해 주세요.',
  'auth/operation-not-allowed': 'Firebase 콘솔에서 이메일/비밀번호 로그인을 먼저 켜야 해요.',
};
export function message(e) {
  const code = e?.code || '';
  if (/client is offline/i.test(e?.message)) return MESSAGES['auth/network-request-failed'];
  if (/permission.denied/i.test(code + e?.message)) return MESSAGES.PERMISSION_DENIED;
  return MESSAGES[code] || (code ? `처리하지 못했어요. (${code})` : e?.message || '처리하지 못했어요.');
}
// 앱처럼 화면 안에서 묻는 창. input 을 주면 적은 글을, 아니면 true 를 돌려주고, 취소하면 null 입니다.
export function askBox(text, { yes = '확인', danger, input, value = '' } = {}) {
  return new Promise((resolve) => {
    const box = input && h('input', { name: 'answer', 'aria-label': text, required: true, maxlength: 40, value });
    const d = h('dialog', { cls: danger ? 'a-red' : '', 'aria-label': text, onclose: () => { d.remove(); resolve(d.returnValue !== 'yes' ? null : box ? box.value.trim() || null : true); } },
      h('form', { method: 'dialog' }, h('p', { cls: 'pre' }, text), box,
        h('div', { cls: 'row' }, h('button', { cls: 'plain', value: 'no', type: 'button', onclick: () => d.close('no') }, '취소'), h('button', { cls: 'primary', value: 'yes' }, yes))));
    document.body.append(d); d.showModal();
  });
}
// 여러 칸을 적는 창. 저장에 실패하면 이유를 창 안에 보여 주고 닫지 않습니다.
export function formBox(title, fields, yes, work, { done, danger, extra } = {}) {
  const error = h('p', { cls: 'error', role: 'alert' }), save = h('button', { cls: 'primary' }, yes);
  const d = h('dialog', { cls: danger ? 'a-red' : '', 'aria-label': title, onclose: () => d.remove() }, h('h2', {}, title),
    h('form', { cls: 'fields', onsubmit: async (e) => {
      e.preventDefault(); save.disabled = true; error.textContent = '';
      try {
        await work(Object.fromEntries([...new FormData(e.currentTarget)].map(([k, v]) => [k, k === 'password' ? v : v.trim()])));
        d.close(); if (done) toast(done);
      } catch (x) { console.error(x); error.textContent = message(x); }
      save.disabled = false;
    } }, fields, h('div', { cls: 'wide' }, error, extra), h('div', { cls: 'row wide' }, h('button', { type: 'button', cls: 'plain', onclick: () => d.close() }, '취소'), save)));
  document.body.append(d); d.showModal();
}
// 엑셀에 붙여 넣으면 칸이 나뉘는 표. 칸은 탭으로 나누고, 글이 수식 기호로 시작하면 엑셀이 계산하지 않게 앞에 한 칸을 띄웁니다. 앱의 excelText(ExcelText.kt)와 같습니다.
export const excel = (rows) => rows.map((r) => r.map((c) => {
  if (typeof c === 'number') return c;
  const t = String(c ?? '').replace(/\s+/g, ' ').trim(), safe = /^[=+\-@]/.test(t) ? ` ${t}` : t;
  return safe.includes('"') ? `"${safe.replaceAll('"', '""')}"` : safe;
}).join('\t')).join('\n');
// rows 의 첫 줄은 제목입니다.
export const copyBtns = (what, rows, label = '엑셀용 복사') => {
  const text = () => { const r = rows(); if (r.length < 2) throw new Error(`복사할 ${what} 기록이 없어요.`); return excel(r); };
  return [btn(label, () => navigator.clipboard.writeText(text()), { cls: 'small', done: `${what} 기록을 복사했어요. 엑셀에 붙여 넣으세요.` }),
    navigator.share && btn('공유하기', () => navigator.share({ title: `${what} 기록`, text: text() }).catch((e) => { if (e.name !== 'AbortError') throw e; }), { cls: 'small' })];
};
// 버튼과 폼이 저장 중 두 번 눌리지 않게 하고, 실패하면 이유를 알립니다.
export async function run(work, done) {
  try { await work(); if (done) toast(done); return true; } catch (e) { console.error(e); toast(message(e)); return false; }
}
export function btn(label, work, { cls = '', done, ask, yes = label, ...rest } = {}) {
  return h('button', { type: 'button', cls, ...rest, onclick: async (e) => {
    const b = e.currentTarget;
    if (ask && !(await askBox(ask, { yes, danger: cls.includes('danger') }))) return;
    b.disabled = true;
    await run(work, done); b.disabled = false;
  } }, label);
}
export const field = (label, name, props = {}) => h('label', { cls: props.wide && 'wide' }, label,
  props.options ? h('select', { name }, props.options.map((o) => { const [v, t] = Array.isArray(o) ? o : [o, o]; return h('option', { value: v, selected: v === props.value }, t); }))
    : h(props.area ? 'textarea' : 'input', { name, required: true, ...props, area: null, wide: null }));
export function form(fields, submit, work, { done, keep } = {}) {
  const b = h('button', { cls: 'primary' }, submit);
  return h('form', { cls: 'fields', onsubmit: async (e) => {
    e.preventDefault(); const f = e.currentTarget; b.disabled = true;
    const data = Object.fromEntries([...new FormData(f)].map(([k, v]) => [k, typeof v === 'string' ? v.trim() : v]));
    const ok = await run(() => work(data), done); b.disabled = false;
    if (ok && !keep) f.reset();
  } }, fields, b);
}
export const card = (title, ...kids) => h('section', { cls: 'card' }, title && h('h2', {}, title), kids);
// 앱 홈 화면의 시계. 화면을 떠나면 스스로 멈춥니다.
export function clockCard() {
  const date = h('div', { cls: 'muted' }), time = h('div', { cls: 'time' }), hello = h('p', { cls: 'pre' });
  const tick = () => {
    const d = new Date(), two = (n) => String(n).padStart(2, '0'), hour = d.getHours();
    date.textContent = `${d.getFullYear()}년 ${two(d.getMonth() + 1)}월 ${two(d.getDate())}일 (${'일월화수목금토'[d.getDay()]})`;
    time.textContent = `${two(hour)}:${two(d.getMinutes())}:${two(d.getSeconds())}`;
    const text = hour >= 6 && hour < 12 ? '좋은 아침입니다! ☀️\n활기찬 하루를 시작해 보세요.' : hour >= 12 && hour < 18 ? '즐거운 오후입니다! ☕\n오늘 하루도 힘내세요!'
      : hour >= 18 && hour < 22 ? '편안한 저녁 시간입니다! ✨\n하루를 기분 좋게 마무리해 보세요.' : '고요한 밤입니다! 🌙\n오늘 하루도 정말 수고 많으셨습니다.';
    if (hello.textContent !== text) hello.textContent = text;
  };
  tick();
  const timer = setInterval(() => (time.isConnected ? tick() : clearInterval(timer)), 1000);
  return h('section', { cls: 'card clock a-cyan', 'aria-label': '시계' }, date, time, h('hr'), hello);
}
export const tag = (t, kind = '') => h('span', { cls: `tag ${kind}` }, t);
export const empty = (t) => h('p', { cls: 'muted' }, t);
export const table = (heads, rows, none = '아직 기록이 없어요.') => rows.length
  ? h('div', { cls: 'scroll' }, h('table', {}, h('thead', {}, h('tr', {}, heads.map((x) => h('th', {}, x)))), h('tbody', {}, rows.map((r) => h('tr', {}, r.map((c) => (c instanceof HTMLTableCellElement ? c : h('td', {}, c))))))))
  : empty(none);
export const num = (t) => h('td', { cls: 'n' }, t);
export const won = (n) => `${Number(n || 0).toLocaleString('ko-KR')}원`;
export function ymd(d = new Date()) { return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`; }
// 실시간 갱신이 입력 중인 글을 지우지 않게, 쓰던 내용이 있으면 저장하거나 비울 때까지 기다립니다.
export function live(slot) {
  let waiting = null;
  const picked = new WeakMap(); // 선택창은 처음 값을 기억해 두고 비교합니다.
  const remember = () => slot.querySelectorAll('form select').forEach((x) => picked.set(x, x.value));
  const dirty = () => [...slot.querySelectorAll('form input, form textarea')].some((x) => x.value !== x.defaultValue)
    || [...slot.querySelectorAll('form select')].some((x) => picked.has(x) && x.value !== picked.get(x));
  const flush = () => { if (waiting && !dirty()) { const f = waiting; waiting = null; f(); remember(); } };
  slot.addEventListener('reset', (e) => setTimeout(() => { e.target.querySelectorAll('select').forEach((x) => picked.set(x, x.value)); flush(); }));
  slot.addEventListener('input', flush);
  return (draw) => { waiting = draw; flush(); };
}
