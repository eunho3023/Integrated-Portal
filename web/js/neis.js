// 교육부 NEIS 공개 API. 키 없이 한 번에 5건까지 조회합니다.
async function call(service, params) {
  const r = await fetch(`https://open.neis.go.kr/hub/${service}?${new URLSearchParams({ Type: 'json', pIndex: 1, pSize: 5, ...params })}`);
  if (!r.ok) throw new Error('교육청 서버가 응답하지 않아요. 잠시 뒤 다시 해 주세요.');
  const j = await r.json();
  if (j[service]) return j[service][1].row;
  if (j.RESULT?.CODE === 'INFO-200') return []; // 자료 없음
  throw new Error('교육청 서버에서 자료를 받지 못했어요.');
}
export const findSchools = async (name) => (await call('schoolInfo', { SCHUL_NM: name }))
  .map((s) => ({ name: s.SCHUL_NM, region: s.LCTN_SC_NM || '', address: s.ORG_RDNMA || '', office: s.ATPT_OFCDC_SC_CODE, code: s.SD_SCHUL_CODE }));
// 학교 급식의 알레르기 번호(1~19). NEIS 급식식단정보의 번호와 같고, 앱의 Meal.kt 와 같은 규칙입니다.
const ALLERGIES = ['난류(달걀)', '우유', '메밀', '땅콩', '대두(콩)', '밀', '고등어', '게', '새우', '돼지고기', '복숭아', '토마토',
  '아황산류', '호두', '닭고기', '쇠고기', '오징어', '조개류(굴·전복·홍합 포함)', '잣'];
// "제육볶음 (5.6.10)"을 이름과 알레르기로 나눕니다. 모르는 번호가 섞인 괄호는 지우지 않고 그대로 보여줍니다.
export const readDishes = (text) => text.split(/<br\s*\/?>/i).map((line) => {
  const found = new Set();
  const name = line.replace(/\s*\(([\d.,\s]+)\)/g, (all, inner) => {
    const codes = (inner.match(/\d+/g) || []).map(Number);
    if (!codes.length || !codes.every((n) => n >= 1 && n <= ALLERGIES.length)) return all;
    codes.forEach((n) => found.add(n));
    return '';
  }).trim() || line.trim();
  return { name, allergies: [...found].sort((a, b) => a - b).map((n) => ALLERGIES[n - 1]) };
}).filter((d) => d.name);
export const meals = async (school, date) => (await call('mealServiceDietInfo', { ATPT_OFCDC_SC_CODE: school.neisOffice, SD_SCHUL_CODE: school.neisCode, MLSV_YMD: date.replaceAll('-', '') }))
  .map((m) => ({ type: m.MMEAL_SC_NM, kcal: m.CAL_INFO || '', dishes: readDishes(m.DDISH_NM || '') }));
