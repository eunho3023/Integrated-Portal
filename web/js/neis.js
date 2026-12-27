// 교육부 나이스 자료. 인증키는 서버에만 있어서 우리 서버(functions/api/neis.js)를 거칩니다.
async function ask(params) {
  const r = await fetch(`/api/neis?${new URLSearchParams(params)}`).catch(() => ({}));
  if (!r.ok) throw new Error('교육청 자료를 받지 못했어요. 잠시 뒤 다시 해 주세요.');
  return r.json();
}
const tidy = (school, params) => ask({ office: school.neisOffice, school: school.neisCode, ...params });
/** 한 반의 요즘 시간표 { from, to, week: { 월: [1교시, …], … } }. 자료가 없으면 week 가 null 입니다. */
export const schoolWeek = (school, grade, cls) => tidy(school, { kind: 'timetable', grade, class: cls });
const saved = new Map();
/** 아직 끝나지 않은 학사일정. 같은 학교는 한 번만 받고, 받지 못하면 다음에 다시 받습니다. */
export function schoolPlans(school) {
  const k = `${school.neisCode}${new Date().toDateString()}`;
  if (!saved.has(k)) saved.set(k, tidy(school, { kind: 'schedule' }).then((j) => j.plans).catch((e) => { saved.delete(k); throw e; }));
  return saved.get(k);
}
/** 이름이 들어간 학교를 20곳까지 찾습니다. */
export const findSchools = async (name) => (await ask({ kind: 'schools', name })).schools;
/** 하루의 급식 [{ type, kcal, dishes: [{ name, allergies }] }] */
export const meals = async (school, date) => (await tidy(school, { kind: 'meals', date: date.replaceAll('-', '') })).meals;
