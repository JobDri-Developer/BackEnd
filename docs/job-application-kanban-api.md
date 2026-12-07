# 지원관리 칸반 API (#303)

선행 브랜치: `feat/#301-job-application-domain`. 모든 API는 로그인 사용자 소유 카드만 처리한다.

## 보드 조회

`GET /api/job-applications/board?query=&sort=CREATED_ASC`

- `sort`: `CREATED_ASC`(기본), `CREATED_DESC`, `NAME_ASC`, `SCHEDULE_ASC`, 호환용 `MANUAL`. 알 수 없는 값은 400.
- `query`: 앞뒤 공백을 제거하고 회사명·공고명·직무명을 대소문자 구분 없이 부분 검색한다. `%`, `_`, `!`도 일반 문자로 검색한다.
- 응답은 공통 `ApiResponse.result` 안의 `sort`, `columns`이다.
- `columns`는 항상 `PLANNED`, `DOCUMENT`, `INTERVIEW`, `COMPLETED` 순서이며 각 열은 `stage`, `count`, `cards`를 가진다. 빈 열도 반환한다.
- `stage`는 선택한 지원 단계 하나를 조회한다. `PLANNED`, `DOCUMENT`, `INTERVIEW`, `COMPLETED`를 지원하며 생략하면 모든 단계를 조회한다. 알 수 없는 값은 400을 반환한다.
- 보관된 카드는 제외하며 `count`는 검색, 즐겨찾기, 단계 조건을 모두 만족하는 카드 수다. 선택하지 않은 열은 `count: 0`과 `cards: []`를 반환한다.
- MANUAL은 저장된 `stageOrder`, ID 순서다. CREATED_DESC는 생성 시각, ID 내림차순이다. CREATED_ASC는 생성 시각, ID 오름차순이다. 모든 정렬은 각 열 안에만 적용하며 저장된 stageOrder를 변경하지 않는다.
- 카드 필드: `jobApplicationId`, `companyName`, `postingName`, `jobTitle`, `requiredSkills`, `essayQuestionCount`, `deadlineAt`, `currentLabel`, `currentAt`, `stage`, `stageOrder`, `createdAt`, `updatedAt`.
- 일시는 ISO LocalDateTime, Asia/Seoul 기준이다. 서버가 scheduleBadge로 일정 상태·문구를 제공하며 표시 색상은 클라이언트에서 적용한다.
- 자소서 개수는 지원 카드 소유 `job_application_essays`의 실제 개수다. 상세 편집 API는 #302에서 추가한다. MockApply 문항은 집계하지 않는다.

## 카드 이동

`PATCH /api/job-applications/{jobApplicationId}/position`

```json
{"targetStage":"INTERVIEW","targetIndex":0}
```

- targetIndex는 이동 카드를 제거한 뒤 도착 열에 삽입할 0 기반 위치다. 같은 열에서 맨 뒤는 원래 카드 수 - 1, 다른 열에서 맨 뒤는 도착 열의 카드 수다.
- 검색으로 감춰진 카드까지 포함한 **전체 열** 기준 위치다. 필터된 목록의 인덱스를 그대로 전송하면 안 된다.
- Figma의 현재 화면은 드래그 이동 없이 공고 상세에서 단계를 변경한다. 호환용 서버 이동 API는 전체 열의 수동 인덱스를 계속 받으며 정렬 조회가 저장 순서나 이동 인덱스를 변경하지 않는다.
- 저장 후 전체 MANUAL 보드를 반환한다. 양쪽 열 순서와 갱신된 updatedAt을 함께 반영할 수 있다.
- 잘못된 단계·누락/음수/범위 초과 인덱스: 400. 존재하지 않는 카드: JOB_APPLICATION_4041. 다른 사용자 카드: 403. 보관된 카드: JOB_APPLICATION_4091 (409).
- 이동은 사용자 잠금 → 출발/도착 열의 활성 카드 잠금 → 양쪽 열 재정렬 → flush 순서의 단일 트랜잭션이다. 사용자 잠금은 빈 열과 #301의 동시 등록을 보호한다.
- 후속 보관·복원·삭제 구현에서도 순서 변경 전에 동일 사용자 잠금을 획득해야 한다.
- JOB_APPLICATION_MOVE 감사 이벤트를 기록한다.

## 조회와 DB 적용

기술 태그는 fetch join, 문항 개수는 사용자별 GROUP BY 한 번으로 조회한다. 면접 배지·정렬용 면접 목록은 BatchSize 50으로 조회해 카드별 쿼리를 줄인다.

운영에는 #301 마이그레이션 적용 후 `ops/db/migrations/20260914_job_application_essays.sql`을 적용한다. 지원 카드 삭제 시 자소서는 함께 삭제되며 공고와 모의지원은 영향을 받지 않는다.

## 보드 정렬과 필터 조합 (#393)

`GET /api/job-applications/board?sort=CREATED_ASC&favoritesOnly=true&query=회사&stage=DOCUMENT`

오래된 등록순에서 시각이 같으면 ID가 작은 카드부터 반환한다. 검색·즐겨찾기·활성 공고 조건은 동일하게 적용한다.
Figma의 기본 정렬은 등록순이며 sort 생략 시 CREATED_ASC를 반환한다.
NAME_ASC는 공고명 기준 가나다순이다. 빈 공고명은 회사명으로 대체해 한국어 Collator로
비교하고, 같은 비교 결과는 ID 오름차순으로 고정한다.

SCHEDULE_ASC는 #403 배지와 동일한 대표 날짜를 사용한다. 지원예정은 서류 마감일,
서류지원은 지원 완료일, 면접진행은 대표 면접일, 진행완료는 저장된 결과 발표일을 사용한다.
합격·불합격으로 확정돼도 저장된 발표일을 정렬 기준으로 사용한다.
오늘은 서울 기준 날짜로 판정하며 시간은 정렬에 사용하지 않는다.

1. 오늘 포함 다가오는 일정은 날짜 오름차순으로 배치한다.
2. 지난 일정은 최근 날짜부터 내림차순으로 배치한다.
3. 일정 없는 공고는 마지막에 배치한다.
4. 같은 그룹·날짜의 카드는 ID 오름차순으로 고정한다.

면접은 오늘 포함 미래 최소 날짜, 모두 과거면 과거 최대 날짜를 대표로 선택한다.
같은 날짜의 면접 ID 선택 규칙도 #403과 동일하다. 배지와 정렬은 요청당 동일한 서울 날짜 및
카드별 배지 계산 결과를 재사용한다.

검색·즐겨찾기·단계 조건을 적용한 후 컬럼 내부에서 정렬한다. count는 반환 카드 수이며,
네 컬럼을 유지하고 선택하지 않은 컬럼은 0건과 빈 배열로 반환한다.
조회는 stageOrder를 변경하지 않는다. 호환용 MANUAL 조회와 /position의 전체 MANUAL 응답도
계속 지원한다.

기준은 [Figma 보드](https://www.figma.com/design/WWLdnxNs9Gv4wpNWEFZI6z?node-id=442-2091),
[정렬 메뉴](https://www.figma.com/design/WWLdnxNs9Gv4wpNWEFZI6z?node-id=443-2091)와
2026-12-07 사용자 결정(다가오는 일정 → 지난 일정 → 일정 없음)이다.

## 일정 배지와 자동 지원일 (#403)

각 카드의 `scheduleBadge`는 상세 GET·PUT과 동일한 단계별 배지 계약을 제공한다.
`revision`도 카드에 포함해 자동 지원일 기록 후의 상세 저장·되돌리기에 사용할 수 있다.

DOCUMENT로 이동할 때 지원일이 비어 있으면 서울 기준 오늘 날짜를 자동 기록하고 revision을
1 올린다. 기존 날짜가 있거나 같은 컬럼 내 순서만 바꾸면 날짜와 revision을 유지한다.
면접·결과 일정이 비어 있어도 이동은 가능하며 배지의 `inputSuggested`로 입력 안내를 구분한다.
다른 단계의 일정·결과는 삭제하지 않는다.

상세 규칙과 되돌리기 요청 방식은 [상세 API](job-application-details-api.md)의 #403 항목을 따른다.

## 기간 필터 (#405)

`GET /api/job-applications/board`에 선택 `period`를 추가했다. 기간을 생략하면 일정 유무와
관계없이 기존 검색·즐겨찾기·단계·정렬 조건만 적용한다.

| period | 포함 날짜 |
| --- | --- |
| TODAY | 서울 기준 오늘 |
| THIS_WEEK | 이번 주 월요일부터 일요일 |
| LAST_WEEK | 지난주 월요일부터 일요일 |
| NEXT_WEEK | 다음 주 월요일부터 일요일 |
| CUSTOM | startDate부터 endDate까지, 양 끝 포함 |
| UNSCHEDULED | 현재 단계의 대표 날짜가 없는 공고 |

`startDate`·`endDate`는 ISO 날짜 YYYY-MM-DD이며 CUSTOM에서 모두 전달한다.
시작일이 종료일보다 뒤면 두 날짜를 맞바꾸고 같은 날이면 하루 범위로 처리한다.
CUSTOM 날짜 누락, 다른 기간에서 날짜 전달, period 없이 날짜만 전달, 알 수 없는 enum 및
잘못된 날짜 형식은 400이다. 상대 기간으로 바꾸거나 필터를 해제할 때 직접 선택 날짜도 제거한다.

날짜 기준은 #403 배지·#393 정렬과 동일하다. 지원예정은 서류 마감일, 서류지원은 지원 완료일,
면접진행은 대표 면접일, 진행완료는 저장된 결과 발표일이다. 면접은 오늘 포함 미래 최소 날짜,
모두 과거면 과거 최대 날짜를 선택하며 기간 내 면접이 하나라도 있는지를 검사하지 않는다.
합격·불합격 공고도 저장된 발표일로 필터링한다. 다른 단계에 저장된 날짜는 현재 단계의
일정 미정 여부에 영향을 주지 않는다.

기간은 검색·즐겨찾기·단계와 AND로 적용하고 결과를 각 컬럼 안에서 정렬한다.
count는 기간 필터까지 적용한 뒤 반환한 카드 수이며 빈 컬럼도 유지한다.
stage는 기존 단일 단계 파라미터다. 조회는 stageOrder나 일정 데이터를 수정하지 않는다.

예시 요청은 다음과 같다.

```text
GET /api/job-applications/board?period=THIS_WEEK&favoritesOnly=true&stage=INTERVIEW&sort=SCHEDULE_ASC&query=개발
GET /api/job-applications/board?period=CUSTOM&startDate=2026-12-07&endDate=2026-12-13
GET /api/job-applications/board?period=UNSCHEDULED&sort=NAME_ASC
```

기준은 [Figma 기간 필터](https://www.figma.com/design/WWLdnxNs9Gv4wpNWEFZI6z?node-id=443-2091)와
[직접 선택](https://www.figma.com/design/WWLdnxNs9Gv4wpNWEFZI6z?node-id=497-3495)이다.

## 홈 서류 마감 목록 (#392)

`GET /api/job-applications/upcoming-deadlines`는 로그인 사용자의 보관하지 않은 공고 중
서울 기준 오늘 이후의 서류 마감 공고와 마감일 없는 공고를 최대 4개 반환한다.
지원 단계에 관계없이 deadlineAt만 사용하며, 하루의 시각이 이미 지났어도 같은 날짜면 포함한다.

이번 구현에서는 홈의 다가오는 목록 성격에 따라 오늘보다 이전인 마감일을 제외했다.
정렬 순서는 마감 날짜 오름차순 → 같은 날짜의 표시 제목 가나다순 → 카드 ID 오름차순이다.
일정 없는 공고는 마지막에서 제목·ID순으로 정렬하고, 날짜 있는 공고가 4개보다 적으면
남은 자리를 채운다. 표시 제목은 공고명이 비어 있으면 회사명을 사용한다.

정렬·소유권·보관·지난 날짜 제외를 적용한 뒤 4개를 선택한다. 제목의 한국어 Collator 비교가
전체 후보에 적용되도록 스칼라 후보를 조회한 뒤 애플리케이션에서 정렬·제한한다.

응답은 공통 ApiResponse.result의 배열이며 대상이 없으면 빈 배열이다.
각 항목은 jobApplicationId, companyName, postingName(표시 제목), jobTitle, stage, deadlineAt과
deadlineBadge를 포함한다. deadlineBadge는 #403 서류 마감 배지 계산을 재사용한다.
오늘은 D-Day, 미래는 D-n, 마감일 없음은 기한 미정으로 표시한다.
홈의 deadlineBadge는 다른 단계의 면접·결과 배지와 독립적으로 서류 마감만 표현한다.

조회는 일정·revision·stageOrder를 변경하지 않는다. 인증 없이 호출하면 401이다.
최대 개수는 4개로 고정되며 요청 파라미터로 변경하지 않는다.
