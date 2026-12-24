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
export const meals = async (school, date) => (await call('mealServiceDietInfo', { ATPT_OFCDC_SC_CODE: school.neisOffice, SD_SCHUL_CODE: school.neisCode, MLSV_YMD: date.replaceAll('-', '') }))
  .map((m) => ({ type: m.MMEAL_SC_NM, kcal: m.CAL_INFO || '', dishes: m.DDISH_NM.split(/<br\s*\/?>/i).map((d) => d.replace(/\s*\([0-9.\s]+\)\s*$/, '').trim()) }));
