# ECR·ECO 원본에서 신규 변경 객체 생성

`sdxEcrEcoCreateService.createFromSource`는 원본 Bus를 유지하고 선택한 연결의 원본 쪽 끝을 새 Bus로 바꾼다. 연결 ID는 관계 인스턴스의 ID다. 상대 Bus ID나 Relationship 스키마명은 입력하지 않는다.

## 서버 호출 예시

활성 트랜잭션이 없는 Context에서 호출한다. 호출자가 원본의 실제 object ID와 선택 행의 connection ID를 전달한다.

```java
Map<String, Object> input = new HashMap<>();
input.put("sourceId", sourceId);
input.put("changeKind", "ECN");
input.put("connectionIds", new ArrayList<>(Arrays.asList(connectionId1, connectionId2)));

Map<?, ?> result = (Map<?, ?>) JPO.invoke(context, "sdxEcrEcoCreateService", null,
        "createFromSource", JPO.packArgs(input), Map.class);
if (!"SUCCESS".equals(result.get("status"))) {
    throw new IllegalStateException("변경 객체 생성 및 관계 이동 실패");
}
String newId = (String) result.get("id");
```

- 원본 타입은 `sdxECChangeAction`, 정책은 `sdxECR` 또는 `sdxECO`다. 대상은 같은 타입에 ECR, ECO, ECN 중 하나를 지정한다.
- `connectionIds`는 필수다. 이동 없이 생성하려면 빈 `ArrayList<String>`을 전달한다. ID 누락, 중복, 다른 객체 간 연결, 양쪽이 모두 원본인 연결, Classified Item과 Subclass는 거부한다.
- 성공 결과에는 status, id, name, movedCount가 문자열로 담긴다. 실패 시 status는 FAIL, id는 null이다. 상세 원인은 서버의 sdx.createEcrEco 로그에서 확인한다.
- 기존 `createEcrEco` 호출은 organization과 changeKind(ECR 또는 ECO)를 그대로 사용한다.

## 처리 기준

1. 원본의 sdxECOrganization으로 임시 이름을 만들어 생성한다. 대상 정책의 최초 성숙도를 사용하고 Create Action 채번 결과를 확인한다. 원본의 성숙도와 소유자를 복사하지 않는다.
2. 기존 생성 서비스와 동일하게 EC Library 하위의 활성 EC_사업부 분류 한 개를 적용한다. 기존 JPO의 ClassUsage 조건은 Definition이다.
3. 분류 적용 후 양쪽 getAttributeMap에 있는 sdx 접두어, CCMAttr 접미어, Synopsis 속성과 Description을 복사한다. sdxECType과 sdxECOrganization은 생성 시 설정한 값을 유지한다. 파일, 이력, 기타 관계는 복사하지 않는다. 쓰기 제한 속성이 포함되어 저장에 실패하면 전체 작업을 취소한다.
4. 지정 ID마다 원본 쪽만 setFromObject 또는 setToObject로 변경한다. 동일 ID와 상대 객체를 다시 확인한다. 이동 도중 실패하면 생성과 이전 이동을 한 트랜잭션에서 취소한다. 별도 권한 상승은 없다.

## 12월 14일 로컬 검증

- 서버 SDK로 JPO를 컴파일하고 sdxECN 정책 및 sdxEcrNumbering의 즉시 실행 Create Action 등록을 확인한다.
- 실제 관계명이 확정되면 허용할 업무 관계 타입을 검토한다. 현재는 위 두 분류 관계를 제외하고 호출자가 권한을 가진 원본 연결 ID를 받는다. 외부 요청에 노출하기 전에 업무 범위를 확정한다.
- 테스트용 원본에서 연결 ID, From, To, 관계 속성을 기록한다. 일부만 선택해 이동 후 같은 ID와 관계 속성, 반대편 객체, 미선택 연결, 원본 분류가 유지되는지 비교한다.
- 이동 불가한 두 번째 연결로 실패시켜 신규 Bus와 첫 번째 이동이 모두 취소되는지 확인한다. 실제 관계의 방향 제약과 트리거, 동시 요청은 서버에서 검증한다.
- 원본별로 제목, 대표모델, 리치 텍스트와 분류 속성을 비교하고 대상에 복사하면 안 되는 업무 속성이 있으면 copyAttributes에서 제외한다.

## 모의 테스트

JDK 17 이상에서 이 폴더의 `sh tests/run.sh`를 실행한다. tests/stubs는 로컬 테스트 전용이다. 서버에는 jpo 폴더의 소스만 사용한다.
