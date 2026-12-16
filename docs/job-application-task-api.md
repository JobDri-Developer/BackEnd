# 공고별 할 일 API

기본 경로는 `/api/job-applications/{jobApplicationId}/tasks`다. 본인 공고에 한해 조회하고 변경할 수 있다. 다른 사용자의 공고에는 403을 반환하고, 공고 또는 해당 공고에 속한 할 일이 없으면 404를 반환한다. 보관 상태와 관계없이 기존 공고 상세와 같은 소유권 기준을 적용한다.

| 메서드 | 경로 | 동작 |
| --- | --- | --- |
| GET | 기본 경로 | 노트 표시 순서로 목록 조회 |
| POST | 기본 경로 | 미완료 할 일 등록 |
| GET | `/{taskId}` | 상세 조회 |
| PUT | `/{taskId}` | 완료 상태를 유지하며 나머지 내용 교체 |
| PATCH | `/{taskId}/completion` | `{"completed": true}` 또는 `{"completed": false}`로 상태 설정 |
| DELETE | `/{taskId}` | 할 일과 하위 체크리스트 삭제 |

POST와 PUT 요청 예시

```json
{
  "title": "지원서 제출 준비",
  "dueDate": "2026-11-15",
  "memo": "지원 양식 확인",
  "checklistItems": [
    {"content": "공고 확인", "completed": true},
    {"content": "자기소개서 검토", "completed": false}
  ]
}
```

- 제목과 하위 항목 내용은 공백만 입력할 수 없으며 각각 최대 200자다. 메모는 최대 2000자다.
- 하위 체크리스트는 할 일당 최대 100개다. POST 또는 PUT 요청에서 초과하면 400을 반환한다.
- `dueDate`는 선택 날짜(YYYY-MM-DD)다. PUT에서 기한·메모를 생략하거나 null을 보내면 값을 비운다. 하위 목록을 생략하거나 빈 배열을 보내면 하위 항목을 모두 비운다.
- 응답은 공통 `ApiResponse.result`에 담긴다. 할 일에는 `taskId`, 입력 필드, `completed`, `completedChecklistCount`, `totalChecklistCount`가 포함된다. 하위 항목은 요청 순서로 반환된다.
- 할 일 완료 여부와 하위 항목 완료 여부는 독립적이다. 같은 완료 상태를 다시 설정해도 결과는 같다. 변경 요청은 같은 공고 행 잠금으로 직렬화하며, PUT은 마지막으로 반영된 요청의 내용을 저장한다.
- 신규 테이블은 `V202611101200__create_job_application_tasks.sql`에서 추가한다. 기존 공고 상세의 체크리스트는 별도로 유지한다. 기존 데이터는 이전하거나 삭제하지 않는다.

## 노트 목록과 필터

[피그마 노트 패널](https://www.figma.com/design/WWLdnxNs9Gv4wpNWEFZI6z/?node-id=835-4893)의 기본 목록은 필터를 생략해 조회한다. 헤더 숫자는 전체 결과 중 `completed=false`인 항목 수다. 제목만 수정하는 화면에서도 PUT 시 기존 기한·메모·하위 목록을 함께 보낸다.

| filter | 서울 날짜 기준 포함 항목 |
| --- | --- |
| ALL (기본) | 미완료 다음에 완료 |
| TODAY | 오늘 또는 기한이 지난 미완료 |
| UPCOMING | 내일 이후 또는 기한 없는 미완료 |
| COMPLETED | 완료만 |

미완료는 ID 내림차순이다. 완료 시 목록 끝에 추가하고 해제하면 기존 ID 위치로 복귀한다. 완료 시각 오름차순으로 정렬하며 같은 시각은 ID 내림차순이다. 재차 완료 요청을 보내도 시각을 갱신하지 않는다. `V202612151200__add_task_completion_time.sql` 적용 전 완료한 항목은 시각을 추정하지 않고 완료 그룹 앞에 둔다.

## 사용자 전체 미완료 할 일 조회

`GET /api/job-applications/tasks/incomplete`는 로그인 사용자의 보관 공고를 포함한 모든 공고에서 미완료 할 일을 조회한다. 응답의 `result`는 배열이며 대상이 없으면 `[]`다. 각 항목에는 `taskId`, `jobApplicationId`, `postingName`, `companyName`, `title`, `dueDate`, `completedChecklistCount`, `totalChecklistCount`가 포함된다. 체크리스트가 비어 있으면 두 건수는 모두 0이다.

기한과 관계없이 전체를 반환한다. 홈 목록은 아래 별도 경로를 사용한다. 완료 처리는 기존 공고별 API를 사용한다.

## 홈 카드 (#413)

홈은 섹션별로 조회한다. 할 일 필터를 바꾸거나 완료를 처리한 뒤에는 할 일 목록만 다시 요청한다.

- `GET /api/job-applications/tasks/home?filter=ALL`은 본인의 보관하지 않은 공고에서 필터 적용 후 최대 4건을 반환한다. 결과가 없으면 `result`는 빈 배열이다.
- 홈의 기본값인 `ALL`은 미완료 전체다. `TODAY`와 `UPCOMING`은 노트와 같은 서울 날짜 기준이다. 지난 기한부터 날짜 오름차순, 같은 날짜는 할 일 제목 가나다순, 동률은 ID 오름차순이다. 기한 없는 항목은 뒤에 둔다.
- `COMPLETED`는 완료만 노트의 완료 순서로 반환한다. 응답은 미완료 요약 필드에 `completed`를 추가하고 빈 공고명은 회사명으로 표시한다. 체크박스는 응답의 두 ID로 기존 `PATCH /api/job-applications/{jobApplicationId}/tasks/{taskId}/completion`을 호출한다.
- 최근 임시저장은 `GET /api/mock-applies/me/recent?draftsOnly=true&limit=4`로 조회한다. 수정일과 ID 내림차순이며 이어쓰기는 `resumePath`를 사용한다. 마감 목록은 #392의 `GET /api/job-applications/upcoming-deadlines`를 유지한다.

### 홈 조회와 배포 호환성

- 미완료 홈 조회는 날짜 필터를 적용한 뒤 네 번째 기한과 동률인 후보까지 ID·기한·제목을 읽는다. 같은 기한의 제목을 Java 한국어 Collator로 정렬한 뒤 최대 4건만 체크리스트를 집계한다. 기한이 모두 같거나 모두 없으면 후보는 전체가 될 수 있다.
- PostgreSQL 14 이상에서 완료 시각 열을 추가한 다음 `V202612171200__sync_task_completion_time.sql`을 적용한다. dev·prod의 `schema.sql`에도 같은 트리거가 있다. 구버전과 혼용하거나 롤백할 때도 열과 트리거를 유지한다.
- 구버전이 완료 여부만 바꾸면 DB가 완료 시각을 기록하거나 지운다. 같은 상태 재요청은 시각을 유지한다. 설치 전에 누락되거나 잘못 기록된 시각은 소급 복구하지 않는다.
