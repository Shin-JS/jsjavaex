# ECR·ECO·ECN 복사 생성과 관계 이동

[sdxEcCreateFromSource_mxJPO.java](jpo/sdxEcCreateFromSource_mxJPO.java) 한 파일에 세 메소드가 있다. 모두 `Context, String[] args`를 받고 입력 Map은 `JPO.packArgs`로 전달한다.

| 메소드 | 처리 범위 | 반환값 | 트랜잭션 관리 |
|---|---|---|---|
| `createFromSource` | 선택 검증 후 아래 두 메소드를 순서대로 호출 | 기존 결과 Map | 이 메소드에서 시작하고 종료 |
| `createBusFromSource` | 신규 Bus 생성, 분류 적용, 속성 복사 | 신규 Bus ID (String) | 호출하는 업무 JPO |
| `moveRelationships` | 기존 Bus 사이에서 선택한 관계 이동 | 이동 건수 (Integer) | 호출하는 업무 JPO |

## 적용 방법

`sdxEcCreateFromSource` 하나를 갱신한다. 외부 JPO 환경에서는 이 소스에서 컴파일한 `sdxEcCreateFromSource_mxJPO.class` 한 개만 배포하면 된다. 위젯과 일반 생성 JPO `sdxEcrEcoCreateService`는 그대로 사용한다. 이전 버전의 별도 공통 JPO를 직접 호출하던 코드가 있으면 아래 예시처럼 프로그램명을 `sdxEcCreateFromSource`로 바꾼다.

## 다른 업무 JPO에서 단독 호출

다음 두 메소드는 **호출자가 이미 시작한 UPDATE 트랜잭션 안에서** 실행한다. 트랜잭션이 없으면 쓰기 전에 거부한다. 두 메소드는 성공 시 ID 또는 건수를 반환하며 실패 시 예외를 전달한다. 상위 업무에서 커밋하거나 실패 시 전체 작업을 롤백한다.

### ECR에서 ECO만 복사 생성

`targetPolicy`는 실제 정책명 `sdxECR`, `sdxECO`, `sdxECN` 중 하나다. 원본에 BSheet 연결이 없어도 된다. 신규 Bus를 채번하고 Definition 분류를 적용한 뒤 공통 속성과 Description을 복사한다. `sdxECType`은 대상 정책에 맞춰 설정하고 `sdxECProcessStep`은 `STEP1`로 초기화한다. 원본의 BSheet 연결은 조회하거나 이동하지 않는다. ECR과 ECO 사이에 별도의 업무 관계가 필요하면 호출자가 이어서 연결한다.

```java
Map<String, Object> input = new HashMap<>();
input.put("sourceId", ecrId);
input.put("targetPolicy", "sdxECO");
String ecoId = (String) JPO.invoke(context, "sdxEcCreateFromSource", null,
        "createBusFromSource", JPO.packArgs(input), String.class);
```

### 기존 Bus 사이에서 관계만 이동

`targetId`는 연결을 받을 기존 변경 객체 ID다. `targetObjectIds`는 반대쪽에 연결된 품목 또는 BOM의 **Bus ID 목록**이다. 기존 연결 ID를 넘기지 않는다. 원본과 목적지는 모두 허용된 변경 객체여야 한다. 목적지가 원본 또는 선택한 상대 Bus와 같거나, 목적지에 같은 타입의 연결이 이미 존재하면 첫 disconnect 전에 거부한다. 신규 Bus 생성과 Bus 속성 복사는 수행하지 않는다.

```java
Map<String, Object> input = new HashMap<>();
input.put("sourceId", sourceId);
input.put("targetId", targetId);
input.put("relationshipType", "sdxECBSheetItem");
input.put("targetObjectIds", new ArrayList<>(selectedItemIds));
Integer movedCount = (Integer) JPO.invoke(context, "sdxEcCreateFromSource", null,
        "moveRelationships", JPO.packArgs(input), Integer.class);
```

## 기존 분리 생성 흐름

위젯은 `sdxEcCreateFromSource.createFromSource`를 한 번 호출한다. 이 메소드가 입력과 원본, 선택한 연결을 검증하고 `changeKind`를 정책명으로 변환한다. 예를 들어 `ECO`는 `sdxECO`가 된다.

1. `createBusFromSource`가 신규 Bus를 생성하고 속성을 복사한다.
2. `moveRelationships`가 생성 전에 검증한 연결 정보를 다시 대조한 뒤 원본에서 disconnect하고 신규 Bus에 같은 방향으로 connect한다. 관계 속성을 복사하고 이동 결과를 검증한다.
3. ECN에서 ECN으로 분리할 때만 첨부 문서 연결과 성숙도를 처리한다.
4. 분리 생성 JPO가 한 번만 커밋한다. 속성 복사에 실패하면 이동을 시작하지 않는다. 이후 실패하면 신규 Bus와 앞서 옮긴 연결까지 함께 롤백한다.

### ECN → ECN 분리

`createFromSource`에서 원본 정책이 `sdxECN`이고 요청한 `changeKind`가 `ECN`일 때 적용한다. 위젯 입력은 그대로 유지한다. 독립 호출용 `createBusFromSource`와 `moveRelationships`에는 별도 인자를 추가할 필요가 없다.

- 생성 전에 원본의 `current`, `sdxECProcessStep`과 첨부 문서 ID를 읽는다. 신규 객체의 속성을 일괄 저장할 때 원본 단계값을 사용한다.
- 선택된 BSheet만 이동한다. 첨부는 원본의 `Related Item` From 방향에 있는 `Document`를 신규 ECN에도 연결한다. 원본 연결은 유지하고 같은 문서 ID가 이미 연결됐으면 건너뛴다. 파일 데이터, 연결 속성, 이력은 복제하지 않는다. `movedCount`에는 BSheet만 포함된다.
- 연결 작업이 끝나면 신규 객체의 성숙도가 원본과 다를 때만 `setState`를 호출한다. 전환 권한과 트리거가 적용될 수 있다. 커밋 전 성숙도와 단계가 다르면 `COPY_MATURITY`, 원본 또는 신규 객체에 문서 연결이 누락되면 `COPY_ATTACHMENTS` 단계에서 전체 작업을 취소한다.

R2026x와 R2026x GD의 `3dspace/webapps/ENOChgGovernanceUX/ENOChgGovernanceUX.js`에서 `ChgAttachmentView`가 Change Action에 지정하는 관계명과 `3dspace/webapps/ENOXAttachmentsUX/ENOXAttachmentsUX.js`의 부모 방향을 기준으로 했다. 사내 설정은 별도 확인이 필요하다.

첨부가 있는 원본 ECN에서 아래 명령으로 첨부 탭의 문서 ID와 실제 연결 방향, 타입을 비교한다. 조회 권한에 따라 일부 문서가 보이지 않을 수 있으므로 분리 실행 계정으로 확인한다.

```mql
expand bus <ECN_ID> from relationship "Related Item" select bus id dump |;
```

개발 서버에서 상태 전환 중 결재, 알림 또는 단계 변경 트리거가 실행되는지 확인한다. 분리 후 원본과 신규 객체의 첨부 탭에서 같은 문서가 열리는지, 원본에 미선택 BSheet가 유지되는지도 확인한다.

## 이동할 관계 선택

연결을 이동할 때는 `relationshipType`에 `sdxECBSheetItem` 또는 `sdxECBSheetBOM` 중 하나를 정확히 지정한다. `changeKind`와 독립적으로 선택한다. JPO에서 허용하는 두 이름은 고정이며 기존 JVM 설정 `sdx.ec.movableRelationships`는 사용하지 않는다.

원본에서 지정한 관계를 양방향으로 한 단계 조회해 상대 Bus ID와 id[connection]을 매핑한다. 선택한 대상 중 하나라도 해당 관계로 연결되지 않았거나 두 건 이상 연결되어 있으면 신규 Bus 생성 전에 `CONNECTION_SELECTION` 단계에서 실패한다. 두 타입을 한 요청에 섞을 수 없다. 최소 한 건을 선택해야 하며 `relationshipType`은 필수다.

## UM5Tools 호출

[createFromSource.js](examples/createFromSource.js)의 함수를 기존 위젯 서비스에서 호출한다. 선택한 대상 Bus ID 전체를 한 번만 전송한다. 호출마다 새 Bus가 생성되므로 화면에서 분할 호출하거나 응답 지연 시 자동 재시도하지 않는다.

```javascript
createFromSource(UM5Tools, options.itemId, "ECO", selectedTargetObjectIds, onOk, onError, "sdxECBSheetItem");
```

- 사내 getJustData 예시 기준이다. Network에서 실제 POST 본문에 findParams가 담기는지 확인한다. 서버가 각 값을 한 번 디코딩하여 JPO.packArgs로 넘겨야 한다. 응답에서 JPO의 status와 movedCount를 확인한다.
- targetObjectIds는 쉼표 구분 문자열 또는 List다. 선택 건수 targetObjectCount는 선택 사항이다. 예시는 ID 목록 앞에 건수를 보내고, JPO는 받은 건수가 다르면 생성 전에 거부한다. 이 검사는 요청 크기 제한을 늘리지 않는다.
- 선택이 없으면 예제 JS가 요청 전에 오류를 발생시킨다.

## 분리 생성 서버 호출 예시

활성 트랜잭션이 없는 Context에서 호출한다. 호출자가 원본의 실제 object ID와 선택 행의 상대 Bus object ID를 전달한다.

```java
Map<String, Object> input = new HashMap<>();
input.put("sourceId", sourceId);
input.put("changeKind", "ECN");
input.put("relationshipType", "sdxECBSheetBOM");
input.put("targetObjectIds", new ArrayList<>(Arrays.asList(targetId1, targetId2)));

Map<?, ?> result = (Map<?, ?>) JPO.invoke(context, "sdxEcCreateFromSource", null,
        "createFromSource", JPO.packArgs(input), Map.class);
if (!"SUCCESS".equals(result.get("status"))) {
    throw new IllegalStateException("변경 객체 생성 및 관계 이동 실패 " + result.get("failedStage"));
}
String newId = (String) result.get("id");
```

- 원본 타입은 `sdxECChangeAction`, 정책은 `sdxECR`, `sdxECO`, `sdxECN` 중 하나다. 대상은 같은 타입에 ECR, ECO, ECN 중 하나를 지정한다.
- `targetObjectIds`는 필수다. 누락, 빈 목록, 빈 문자열, 공백만 있는 값은 `CONNECTION_SELECTION` 단계에서 거부한다. 서버는 수신 건수를 검사한 후 중복 ID를 최초 선택 순서로 정리한다. 예제 JS는 전송 전에 중복을 제거하여 건수를 계산한다.
- 성공 결과에는 status, id, name, movedCount가 문자열로 담긴다. 실패 시 status는 FAIL, id는 null이다. 실패 단계는 failedStage에 담긴다. 상세 원인은 서버의 sdx.createFromSource 로그에서 확인한다.
- 기존 `sdxEcrEcoCreateService.createEcrEco` 호출은 organization과 changeKind(ECR 또는 ECO)를 그대로 사용한다.

## 처리 기준

1. 원본의 sdxECOrganization으로 임시 이름을 만들어 생성한다. 대상 정책의 최초 성숙도에서 Create Action 채번 결과를 확인한다. ECN → ECN 분리만 작업 마지막에 원본 성숙도를 적용한다. 소유자는 복사하지 않는다.
2. EC Library 하위의 활성 EC_사업부 기본 분류를 적용하고 원본에 직접 연결된 General Class 중 Definition 분류를 함께 복사한다. 같은 클래스는 한 번만 적용하며 Standard 분류는 건너뛴다. 원본의 분류 연결은 유지한다. 신규 Bus에 분류가 적용됐는지 확인한 뒤 속성을 복사한다.
3. 분류 적용 후 원본과 신규 객체의 공통 String 및 StringList 속성을 복사한다. null은 건너뛴다. 단일 선택도 목록으로 유지하고 빈 목록은 신규 객체에 기본값이 있으면 비운다. sdxECType은 요청한 changeKind로, sdxECOrganization은 정규화한 원본 사업부로 지정하여 setAttributeValues로 함께 저장한다. 관계 이동 전에 목록을 재조회해 값과 순서가 일치하는지 확인한다. 빈 문자열과 빈 목록은 동일하게 취급한다. 지원하지 않는 타입이나 저장 오류, 목록 불일치가 발생하면 작업을 취소한다.
4. 연결 ID로 수행하는 생성 전 검증과 최종 검증은 각각 최대 500건씩 처리한다. 결과를 ID로 대조하고 누락 및 중복을 거부한다. 각 이동 직전에 양 끝과 타입을 확인하고 숨김 속성을 포함한 관계 속성을 읽는다. disconnect 후 connect로 재연결하고 새 연결의 값과 다른 속성만 복사한다. Connect 트리거 실행 시점에는 복사가 끝나지 않았다. 커밋 전에 원본에서 선택한 연결이 사라졌는지 확인하고 새 ID로 관계 타입, 방향, 상대 객체, 새 Bus와 복사한 속성을 검증한다. 불일치하면 생성과 이전 이동을 한 트랜잭션에서 취소한다. 별도 권한 상승은 없다.

| 항목 | 처리 방식 |
|---|---|
| Synopsis, Description | 제목과 설명을 복사한다. Description은 별도로 저장한다. |
| 일반 속성 | 신규 Bus에도 있는 업무 속성 전체가 대상이다. 결재 관련 속성도 포함한다. |
| 대표모델 | sdxECModel, sdxECModelStep, sdxECModelCategory, sdxECModelProduct, sdxECModelProjectName, sdxECModelProjectCode |
| 분류 속성 | 접미사와 관계없이 공통 분류 속성 전체 |
| 리치 텍스트 | sdxECPlan, sdxECReason, sdxECCondition의 HTML을 유지하고 대상에 대응하는 Text 속성이 있으면 HTML에서 다시 추출한다. |
| 제외 | 신규 Bus에 없는 속성, 파일 데이터, 이력, 미선택 BSheet 연결 |

## 서버 적용 시 확인할 항목

- `createBusFromSource`로 관계가 없는 ECR을 ECO로 복사하고 원본과 새 번호, 공통 속성을 비교한다. 호출자가 롤백하면 새 객체도 사라지는지 확인한다.
- 기존 ECO 사이에서 관계만 이동해 Bus 수와 속성이 유지되는지 확인한다.
- 서버 SDK로 JPO를 컴파일하고 sdxECN 정책 및 sdxEcrNumbering의 즉시 실행 Create Action 등록을 확인한다.
- 연결이 없는 대상 Bus ID를 전달해 생성 전 거부되는지 확인한다. 서버 JDK의 java.desktop 모듈과 CKEditor 표, 목록, 줄바꿈의 PlainText 결과도 확인한다.
- 테스트용 원본에서 연결 ID, From, To, 관계 속성을 기록한다. 일부만 선택해 이동 후 기존 ID가 없어지고 새 ID가 발급되었는지 확인한다. 관계 속성, 반대편 객체, 미선택 연결, 원본 분류가 유지되는지 비교한다.
- 이동 불가한 두 번째 연결로 실패시켜 신규 Bus와 첫 번째 이동이 모두 취소되는지 확인한다. 실제 관계의 방향 제약과 트리거, 동시 요청은 서버에서 검증한다.
- 원본별로 제목, 대표모델, 리치 텍스트와 분류 속성, 새 번호를 비교한다. ECN → ECN 분리 외에는 초기 성숙도와 STEP1이 유지되는지 확인한다.

## 모의 테스트

JDK 17 이상에서 이 폴더의 `sh tests/run.sh`를 실행한다. tests/stubs는 로컬 테스트 전용이다. 서버에는 jpo 폴더의 소스만 사용한다.
