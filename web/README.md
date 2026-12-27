# 스쿨노트 웹

빌드 과정이 없는 정적 웹입니다. 앱과 같은 Firebase 프로젝트(`integrated-portal-ea306`)와 같은 데이터 경로를 씁니다.

## 처음 한 번 설정

1. [Firebase 콘솔](https://console.firebase.google.com/project/integrated-portal-ea306/authentication/providers)의 Authentication → Sign-in method 에서 **이메일/비밀번호**를 켭니다.
2. 저장소 폴더에서 배포합니다. `database` 배포는 **지금 콘솔에 있는 접근 규칙을 바꿉니다.** 필요하면 콘솔의 규칙을 먼저 복사해 두세요.

```
npx firebase-tools login
npx firebase-tools deploy --only database --project integrated-portal-ea306
npx wrangler pages deploy web --project-name school-note --branch main
```

`functions` 폴더도 함께 올라가야 하므로 저장소 맨 위 폴더에서 실행합니다.

주소는 `https://school-note.pages.dev` 한 곳입니다. `firebase deploy --only hosting` 을 실행하면 내린 web.app 주소가 다시 열리니 쓰지 마세요. `firebase.json` 의 hosting 설정은 내 컴퓨터에서 시험할 때만 씁니다.

3. 교사가 먼저 가입해 학교를 만들고, 홈에 나오는 초대 코드를 학생에게 알려 줍니다. 역할은 구성원 메뉴에서 바꿉니다. 코드가 퍼졌으면 홈에서 새 코드를 만드세요. 옛 코드로는 더 이상 가입할 수 없습니다.

## 권한

| 역할 | 할 수 있는 일 |
|---|---|
| 학생 | 공지사항·숙제와 시험 일정·시간표·급식·대여 물품의 남은 개수 보기, 오답노트(본인만 봄), 질문, 프로젝트, 투표, 건의, 청소 완료 표시, 분실물 등록, 우리 반 자리 보기, 내 상벌점과 출석 보기(교사가 확인해 준 뒤) |
| 반장·실장 | + 대여·반납, 물품·청소 구역·분실물 관리, 자기 반의 시간표, 투표, 숙제·시험 일정, 출석·교복 점검과 명단, 자리 배치 |
| 학생회 | + 모든 반과 학교 전체의 투표와 숙제·시험 일정, 모든 반의 시간표, 출석·교복 점검과 명단, 자리 배치, 학급 장부 쓰기와 고치기, 대여 기록과 분실물 모두 지우기 |
| 교사 | + 공지 쓰기, 상벌점 주기와 고치기, 건의 처리, 구성원 관리(역할, 학년·반, 내 기록 열어 주기), 초대 코드 바꾸기 |

화면을 숨기는 것과 별개로 `database.rules.json` 이 서버에서 막습니다.
학년과 반은 교사만 바꿉니다. 다른 학교로 옮길 때는 본인이 새로 적습니다. 학교를 떠나면 있던 반이 `class_locks` 에 남아, 같은 계정은 그 반으로만 돌아올 수 있습니다.
초대 코드는 `invite_codes` 에만 두고 그 학교 교사만 찾아볼 수 있습니다. 구성원 모두가 읽는 `schools` 에는 넣지 마세요.
학교를 만든 사람(`ownerUid`)은 코드 없이도 교사가 될 수 있습니다. 그 사람을 내보내거나 역할을 내리면, 그렇게 한 교사가 이어받습니다.
명단·출석·교복 점검 기록에는 `classKey`(예: `1학년-1반`)가 꼭 있어야 하고, 반장은 이 값이 자기 반인 기록만 읽습니다.
대여, 건의, 출석(고른 반의 한 달), 상벌점, 학급비는 `엑셀용 복사`로 복사해 엑셀에 붙여 넣을 수 있습니다.
상벌점과 학급비를 고치면 마지막으로 고친 사람과 때(`editedUid`, `editedBy`, `editedAt`)가 남고, 이 값이 없거나 본인과 다르면 서버가 거절합니다.
한 번에 모두 지우는 버튼은 그 화면을 관리하는 역할에게만 보이고(대여와 분실물은 학생회부터), 누르기 전에 확인합니다.
AI는 앱과 웹 모두 아직 연결되어 있지 않습니다. 이 저장소와 앱은 공개되므로 AI 키를 넣지 말고, 연결할 때는 키를 서버에 둬야 합니다.

누가 무엇을 빌렸는지는 반장부터 봅니다. 학생은 `item_stocks` 의 빌려준 개수(`rented`)만 읽습니다.
모둠의 할 일은 모둠을 만든 사람, 그 할 일을 만든 사람(`createdBy`), 교사만 지웁니다. 상호평가는 자기 자신에게 할 수 없고, 한 사람이 팀원마다 하나만 남깁니다.
모둠에 올린 자료(`project_resources`)와 상호평가(`project_evaluations`)는 모둠을 만든 사람, 승인된 모둠원, 교사만 읽습니다. 교사가 아니면 `gid` 로 자기 모둠 것만 물어봐야 합니다. 모둠 이름과 할 일은 같은 학교 회원이 모두 봅니다.
분실물 목록(`lost_items`)에는 작은 사진만 두고, 큰 사진은 `lost_photos` 에 따로 두어 볼 때만 받습니다.

건의 작성자는 교사 화면에 나오지 않지만, Firebase 콘솔 관리자는 `suggestion_authors` 에서 볼 수 있습니다.

## 안드로이드 앱과의 관계

앱도 같은 Firebase 계정과 접근 규칙을 쓰므로 자료가 웹과 공유됩니다. 로그인을 바꾸기 전(v1.7.1 이하)의 앱 계정은 폰에만 있던 것이라 이어지지 않습니다. 앱이나 웹에서 이메일로 새로 가입하세요.

앱을 실제 서버 대신 아래 에뮬레이터에 연결해 시험하려면 가상 기기용으로 이렇게 빌드합니다. 배포용에는 쓰지 마세요.

```
gradlew :app:assembleDebug -PfirebaseEmulator=true
adb reverse tcp:9000 tcp:9000
```

두 번째 줄이 없으면 앱이 재접속할 때 오프라인으로 남습니다. 에뮬레이터가 재접속 주소로 `127.0.0.1` 을 알려 주기 때문입니다.

## 휴대폰 알림

새 공지나 일정을 올리면 웹과 앱이 `/api/notify`(`functions/api/notify.js`, Cloudflare Pages Functions)를 부르고, 이 서버가 Firebase Cloud Messaging 으로 앱에 알림을 보냅니다.

- 부른 사람의 로그인 토큰으로 글과 역할을 확인하고, 글 하나에 한 번만 보냅니다(`push_log`).
- 앱은 학교 묶음과 자기 반 묶음의 알림을 받습니다. 묶음 이름은 비밀이 아니므로 알림에 제목, 내용, 이름을 넣지 마세요.
- 비밀 값 `FCM_KEY` 는 Cloudflare 에만 등록합니다. 저장소, 앱, 웹에는 넣지 마세요. 값은 알림 보내기 권한(Firebase Cloud Messaging API 관리자)만 준 서비스 계정의 JSON 키입니다.

```
npx wrangler pages secret put FCM_KEY --project-name school-note
```

## 학교 찾기, 급식, 시간표, 학사일정

웹과 앱이 `/api/neis`(`functions/api/neis.js`)를 부르면, 이 서버가 교육부 나이스 자료를 정리해 줍니다. 누구나 볼 수 있는 자료라 로그인은 확인하지 않고, 결과를 3시간 동안 다시 씁니다(급식이 아직 없으면 10분).

- 시간표는 최근 수업한 20일에서 요일과 교시마다 가장 자주 나온 과목입니다. 시험 기간과 공휴일은 빼고, 선택과목처럼 한 교시에 과목이 여러 개면 비워 둡니다.
- 학사일정은 저장하지 않고 보여 주기만 합니다.
- 비밀 값 `NEIS_KEY`([나이스 교육정보 개방 포털](https://open.neis.go.kr)의 인증키)는 Cloudflare 에만 등록합니다. 저장소, 앱, 웹에는 넣지 마세요. 키가 없으면 이 기능들은 꺼집니다.

```
npx wrangler pages secret put NEIS_KEY --project-name school-note
```

## 내 컴퓨터에서 테스트

자바 17 이상이 필요합니다. 실제 데이터를 건드리지 않습니다.

```
cd tests
npm install
npm test
npx firebase emulators:start --config ../firebase.json --project demo-portal
```

그다음 `http://localhost:5055/?emu=1` 을 엽니다. 이 연습용 서버에는 `/api/neis` 와 `/api/notify` 가 없어서 학교 찾기, 급식, 학교 시간표, 학사일정, 휴대폰 알림은 되지 않습니다.
