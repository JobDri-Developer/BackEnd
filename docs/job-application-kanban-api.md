# 지원관리 칸반 API (#303)

선행 브랜치: `feat/#301-job-application-domain`. 모든 API는 로그인 사용자 소유 카드만 처리한다.

## 보드 조회

`GET /api/job-applications/board?query=&sort=MANUAL`

- `sort`: `MANUAL`(기본), `CREATED_DESC`, `CREATED_ASC`. 알 수 없는 값은 400.
- `query`: 앞뒤 공백을 제거하고 회사명·공고명·직무명을 대소문자 구분 없이 부분 검색한다. `%`, `_`, `!`도 일반 문자로 검색한다.
- 응답은 공통 `ApiResponse.result` 안의 `sort`, `columns`이다.
- `columns`는 항상 `PLANNED`, `DOCUMENT`, `INTERVIEW`, `COMPLETED` 순서이며 각 열은 `stage`, `count`, `cards`를 가진다. 빈 열도 반환한다.
- `stage`는 선택한 지원 단계 하나를 조회한다. `PLANNED`, `DOCUMENT`, `INTERVIEW`, `COMPLETED`를 지원하며 생략하면 모든 단계를 조회한다. 알 수 없는 값은 400을 반환한다.
- 보관된 카드는 제외하며 `count`는 검색, 즐겨찾기, 단계 조건을 모두 만족하는 카드 수다. 선택하지 않은 열은 `count: 0`과 `cards: []`를 반환한다.
- MANUAL은 저장된 `stageOrder`, ID 순서다. CREATED_DESC는 생성 시각, ID 내림차순이다. CREATED_ASC는 생성 시각, ID 오름차순이다. 각 열 안에만 정렬을 적용하고 두 모드 모두 저장된 stageOrder를 변경하지 않는다.
- 카드 필드: `jobApplicationId`, `companyName`, `postingName`, `jobTitle`, `requiredSkills`, `essayQuestionCount`, `deadlineAt`, `currentLabel`, `currentAt`, `stage`, `stageOrder`, `createdAt`, `updatedAt`.
- 일시는 ISO LocalDateTime, Asia/Seoul 기준이며 D-day와 표시 색상은 클라이언트에서 계산한다.
- 자소서 개수는 지원 카드 소유 `job_application_essays`의 실제 개수다. 상세 편집 API는 #302에서 추가한다. MockApply 문항은 집계하지 않는다.

## 카드 이동

`PATCH /api/job-applications/{jobApplicationId}/position`

```json
{"targetStage":"INTERVIEW","targetIndex":0}
```

- targetIndex는 이동 카드를 제거한 뒤 도착 열에 삽입할 0 기반 위치다. 같은 열에서 맨 뒤는 원래 카드 수 - 1, 다른 열에서 맨 뒤는 도착 열의 카드 수다.
- 검색으로 감춰진 카드까지 포함한 **전체 열** 기준 위치다. 필터된 목록의 인덱스를 그대로 전송하면 안 된다.
- 클라이언트는 CREATED_ASC·CREATED_DESC에서 드래그를 비활성화한다. 서버 이동 API는 기존대로 전체 열의 수동 인덱스를 받으며 정렬 조회가 이동 계약을 바꾸지 않는다.
- 저장 후 전체 MANUAL 보드를 반환한다. 양쪽 열 순서와 갱신된 updatedAt을 함께 반영할 수 있다.
- 잘못된 단계·누락/음수/범위 초과 인덱스: 400. 존재하지 않는 카드: JOB_APPLICATION_4041. 다른 사용자 카드: 403. 보관된 카드: JOB_APPLICATION_4091 (409).
- 이동은 사용자 잠금 → 출발/도착 열의 활성 카드 잠금 → 양쪽 열 재정렬 → flush 순서의 단일 트랜잭션이다. 사용자 잠금은 빈 열과 #301의 동시 등록을 보호한다.
- 후속 보관·복원·삭제 구현에서도 순서 변경 전에 동일 사용자 잠금을 획득해야 한다.
- JOB_APPLICATION_MOVE 감사 이벤트를 기록한다.

## 조회와 DB 적용

기술 태그는 fetch join, 문항 개수는 사용자별 GROUP BY 한 번으로 조회한다. 사용자 인증 조회를 포함해 카드가 늘어도 조회 쿼리는 최대 3개다.

운영에는 #301 마이그레이션 적용 후 `ops/db/migrations/20260914_job_application_essays.sql`을 적용한다. 지원 카드 삭제 시 자소서는 함께 삭제되며 공고와 모의지원은 영향을 받지 않는다.

## 등록순 정렬과 필터 조합 (#393 일부)

`GET /api/job-applications/board?sort=CREATED_ASC&favoritesOnly=true&query=회사&stage=DOCUMENT`

오래된 등록순에서 시각이 같으면 ID가 작은 카드부터 반환한다. 검색·즐겨찾기·활성 공고 조건은 동일하게 적용한다.
기본 MANUAL 및 기존 CREATED_DESC 계약은 유지한다. 공고명순·일정 임박순·기본 정렬 변경은 이번 범위에 포함하지 않는다.

## 일정 배지와 자동 지원일 (#403)

각 카드의 `scheduleBadge`는 상세 GET·PUT과 동일한 단계별 배지 계약을 제공한다.
`revision`도 카드에 포함해 자동 지원일 기록 후의 상세 저장·되돌리기에 사용할 수 있다.

DOCUMENT로 이동할 때 지원일이 비어 있으면 서울 기준 오늘 날짜를 자동 기록하고 revision을
1 올린다. 기존 날짜가 있거나 같은 컬럼 내 순서만 바꾸면 날짜와 revision을 유지한다.
면접·결과 일정이 비어 있어도 이동은 가능하며 배지의 `inputSuggested`로 입력 안내를 구분한다.
다른 단계의 일정·결과는 삭제하지 않는다.

상세 규칙과 되돌리기 요청 방식은 [상세 API](job-application-details-api.md)의 #403 항목을 따른다.
