# ECR·ECO 원본에서 신규 변경 객체 생성

`sdxEcCreateFromSource.createFromSource`는 원본 Bus를 유지하고 선택한 연결의 원본 쪽 끝을 새 Bus로 바꾼다. 연결 ID는 관계 인스턴스의 ID다. 상대 Bus ID는 입력하지 않는다.

기존 일반 생성 JPO는 그대로 둔다. 원본 기반 생성은 `sdxEcCreateFromSource_mxJPO.java`를 별도 JPO로 등록해 호출한다. 두 JPO는 서로 호출하지 않는다.

## 이동할 관계 선택

연결을 이동할 때는 `relationshipType`에 `sdxECBSheetItem` 또는 `sdxECBSheetBOM` 중 하나를 정확히 지정한다. `changeKind`와 독립적으로 선택한다. JPO에서 허용하는 두 이름은 고정이며 기존 JVM 설정 `sdx.ec.movableRelationships`는 사용하지 않는다.

선택한 ID 중 하나라도 지정한 타입과 다르면 신규 Bus 생성 전에 `CONNECTION_SELECTION` 단계에서 실패한다. 두 타입을 한 요청에 섞을 수 없다. 연결 이동 없이 생성할 때는 `connectionIds`를 빈 목록이나 빈 문자열로 전달하고 `relationshipType`을 생략할 수 있다.

## UM5Tools 호출

[createFromSource.js](examples/createFromSource.js)의 함수를 기존 위젯 서비스에서 호출한다. 선택한 관계 ID 전체를 한 번만 전송한다. 호출마다 새 Bus가 생성되므로 화면에서 분할 호출하거나 응답 지연 시 자동 재시도하지 않는다.

```javascript
createFromSource(UM5Tools, options.itemId, "ECO", selectedConnectionIds, onOk, onError, "sdxECBSheetItem");
```

- 사내 getJustData 예시 기준이다. Network에서 실제 POST 본문에 findParams가 담기는지 확인한다. 서버가 각 값을 한 번 디코딩하여 JPO.packArgs로 넘겨야 한다. 응답에서 JPO의 status와 movedCount를 확인한다.
- connectionIds는 쉼표 구분 문자열 또는 List다. 선택 건수 connectionCount는 선택 사항이다. 예시는 ID 목록 앞에 건수를 보내고, JPO는 받은 건수가 다르면 생성 전에 거부한다. 이 검사는 요청 크기 제한을 늘리지 않는다.
- 관계 이동이 없으면 빈 배열을 전달한다. UM5Tools가 빈 파라미터를 삭제하면 JPO가 거부하므로 connectionIds 키가 유지되는지 확인한다.

## 서버 호출 예시

활성 트랜잭션이 없는 Context에서 호출한다. 호출자가 원본의 실제 object ID와 선택 행의 connection ID를 전달한다.

```java
Map<String, Object> input = new HashMap<>();
input.put("sourceId", sourceId);
input.put("changeKind", "ECN");
input.put("relationshipType", "sdxECBSheetBOM");
input.put("connectionIds", new ArrayList<>(Arrays.asList(connectionId1, connectionId2)));

Map<?, ?> result = (Map<?, ?>) JPO.invoke(context, "sdxEcCreateFromSource", null,
        "createFromSource", JPO.packArgs(input), Map.class);
if (!"SUCCESS".equals(result.get("status"))) {
    throw new IllegalStateException("변경 객체 생성 및 관계 이동 실패 " + result.get("failedStage"));
}
String newId = (String) result.get("id");
```

- 원본 타입은 `sdxECChangeAction`, 정책은 `sdxECR` 또는 `sdxECO`다. 대상은 같은 타입에 ECR, ECO, ECN 중 하나를 지정한다.
- `connectionIds`는 필수다. 이동 없이 생성하려면 빈 `ArrayList<String>` 또는 빈 문자열을 전달한다. ID 누락, 중복, 다른 객체 간 연결, 양쪽이 모두 원본인 연결, Classified Item과 Subclass는 거부한다.
- 성공 결과에는 status, id, name, movedCount가 문자열로 담긴다. 실패 시 status는 FAIL, id는 null이다. 실패 단계는 failedStage에 담긴다. 상세 원인은 서버의 sdx.createFromSource 로그에서 확인한다.
- 기존 `sdxEcrEcoCreateService.createEcrEco` 호출은 organization과 changeKind(ECR 또는 ECO)를 그대로 사용한다.

## 처리 기준

1. 원본의 sdxECOrganization으로 임시 이름을 만들어 생성한다. 대상 정책의 최초 성숙도를 사용하고 Create Action 채번 결과를 확인한다. 원본의 성숙도와 소유자를 복사하지 않는다.
2. 기존 생성 서비스와 동일하게 EC Library 하위의 활성 EC_사업부 분류 한 개를 적용한다. 기존 JPO의 ClassUsage 조건은 Definition이다.
3. 분류 적용 후 양쪽 getAttributeMap에 있는 모든 공통 문자열 속성을 복사한다. 빈 문자열도 반영하며 null은 건너뛴다. sdxECType과 sdxECOrganization은 생성 시 설정한 값을 유지한다. 복사 대상에 문자열이 아닌 값이 있거나 저장에 실패하면 전체 작업을 취소한다.
4. 최초 조회와 최종 검증은 각각 최대 500건씩 처리한다. 결과를 ID로 대조하고 누락 및 중복을 거부한다. 각 이동 직전에 해당 연결의 양 끝과 타입을 개별 재확인하고 원본 쪽만 setFromObject 또는 setToObject로 변경한다. 모든 이동이 끝나면 커밋 전에 각 ID의 관계 타입, 방향, 상대 객체와 새 Bus를 재확인한다. 불일치하면 생성과 이전 이동을 한 트랜잭션에서 취소한다. 별도 권한 상승은 없다.

| 항목 | 처리 방식 |
|---|---|
| Synopsis, Description | 제목과 설명을 복사한다. Description은 별도로 저장한다. |
| 일반 속성 | 신규 Bus에도 있는 업무 속성 전체가 대상이다. 결재 관련 속성도 포함한다. |
| 대표모델 | sdxECModel, sdxECModelStep, sdxECModelCategory, sdxECModelProduct, sdxECModelProjectName, sdxECModelProjectCode |
| 분류 속성 | 접미사와 관계없이 공통 분류 속성 전체 |
| 리치 텍스트 | sdxECPlan, sdxECReason, sdxECCondition의 HTML을 유지하고 대상에 대응하는 Text 속성이 있으면 HTML에서 다시 추출한다. |
| 제외 | 신규 Bus에 없는 속성, 파일, 이력, 미선택 연결 |

## 12월 14일 로컬 검증

- 서버 SDK로 JPO를 컴파일하고 sdxECN 정책 및 sdxEcrNumbering의 즉시 실행 Create Action 등록을 확인한다.
- 허용하지 않은 관계 ID를 전달해 생성 전 거부되는지 확인한다. 서버 JDK의 java.desktop 모듈과 CKEditor 표, 목록, 줄바꿈의 PlainText 결과도 확인한다.
- 테스트용 원본에서 연결 ID, From, To, 관계 속성을 기록한다. 일부만 선택해 이동 후 같은 ID와 관계 속성, 반대편 객체, 미선택 연결, 원본 분류가 유지되는지 비교한다.
- 이동 불가한 두 번째 연결로 실패시켜 신규 Bus와 첫 번째 이동이 모두 취소되는지 확인한다. 실제 관계의 방향 제약과 트리거, 동시 요청은 서버에서 검증한다.
- 원본별로 제목, 대표모델, 리치 텍스트와 분류 속성을 비교하고 신규 정책의 초기 상태와 새 번호가 유지되는지 확인한다.

## 모의 테스트

JDK 17 이상에서 이 폴더의 `sh tests/run.sh`를 실행한다. tests/stubs는 로컬 테스트 전용이다. 서버에는 jpo 폴더의 소스만 사용한다.
