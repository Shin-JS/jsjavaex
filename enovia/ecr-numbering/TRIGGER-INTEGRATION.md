# ECR/ECO 채번 트리거 연결

`sdxEcrNumbering.createAction`은 `sdxECOrganization`으로 채번합니다.
기존 즉시 실행 Create Action 등록을 유지하려면 생성 어댑터에서 생성 요청의 사업부를 RPE로 전달합니다.
속성이 저장된 뒤 채번하는 구성에는 아래 Modify Attribute Action 연결을 사용합니다. 설치 시 한 경로를 선택합니다.

## 기존 Create Action 유지

R2026x GD의 `ENONewChangeActionApplicationAdapter.createBusinessObject(Context, CreateParameters)`에서
`BusinessObject businessObject = createParameters.create(context);`를 아래 코드로 교체합니다.
실제 변수명은 설치본 소스를 따릅니다. `PropertyUtil`은 기존 `IPMLCommandName` 처리에서 사용하는 클래스입니다.

```java
final String rpeKey = "SDX_EC_CREATE_ORGANIZATION";
final boolean useOrganizationRpe = "sdxECChangeAction".equals(createParameters.getType());
String previousOrganization = null;
String requestedOrganization = null;
if (useOrganizationRpe) {
    for (matrix.db.Attribute attribute : createParameters.getAttributeList()) {
        if ("sdxECOrganization".equals(attribute.getName())) {
            requestedOrganization = attribute.getValue();
            break;
        }
    }
    previousOrganization = PropertyUtil.getGlobalRPEValue(context, rpeKey);
}

BusinessObject businessObject;
try {
    if (useOrganizationRpe) {
        if (requestedOrganization == null || requestedOrganization.trim().isEmpty()) {
            PropertyUtil.unsetGlobalRPEValue(context, rpeKey);
        } else {
            PropertyUtil.setGlobalRPEValue(context, rpeKey, requestedOrganization.trim());
        }
    }
    businessObject = createParameters.create(context);
} finally {
    if (useOrganizationRpe) {
        if (previousOrganization == null || previousOrganization.isEmpty()) {
            PropertyUtil.unsetGlobalRPEValue(context, rpeKey);
        } else {
            PropertyUtil.setGlobalRPEValue(context, rpeKey, previousOrganization);
        }
    }
}
```

위 코드는 기존 어댑터 안에서 실행됩니다. 앞선 버전의 헬퍼 호출을 적용했다면 그 호출 한 줄을 위 코드로 교체합니다.
기존 예외 처리, 외부 생성 트랜잭션, `IPMLCommandName`의 설정 및 정리는 그대로 둡니다.
RPE 키 `SDX_EC_CREATE_ORGANIZATION`은 생성 호출 동안만 설정되며, 성공·실패 모두 호출 전 값으로 복원됩니다.

기존 JPO 프로그램명과 `createAction` 메서드명 및 Argument 1 `${OBJECTID}`를 유지하고 Execute Deferred를 끕니다.
로컬 JPO가 `void` 시그니처를 쓰면 그 시그니처와 기존 `return;`을 유지한 채 사업부 조회 변경만 적용할 수 있습니다.
로컬 검증 시 NW 발의에서 `CreateParameters`의 값과 JPO의 RPE 조회값이 모두 `NW`인지,
생성 응답과 DB의 최종 name이 모두 `ECR-N…`인지 확인합니다.
SDK 대역 검사는 RPE 값을 받은 JPO의 채번을 검증합니다. 실제 `emxTriggerManager` 경계의 RPE 전달은 로컬 서버에서 확인해야 합니다.

## 채번 규칙과 처리

정확한 타입 sdxECChangeAction에 적용하며 다른 타입은 건너뜁니다.
생성된 객체의 policy가 sdxECR이면 ECR-, sdxECO이면 ECO-를 사용합니다.
대상 타입의 나머지 policy는 오류로 처리합니다.
payload의 policy를 대신 변경하지 않습니다.

번호는 policy에 따른 ECR- 또는 ECO- + 사업부(W=MX, N=NW, V=VD, A=DA, H=HME) + 한국 날짜 yyMMdd + 4자리 순번입니다.
접두어·사업부·날짜별로 각각 0001부터 시작하며, 9999 다음 A001, A999 다음 B001, 마지막 Z999입니다.

1. 즉시 실행 Create Action에서 OBJECTID 한 개를 받습니다. Modify Attribute Action에서는 ATTRNAME도 받고 다른 속성의 수정은 건너뜁니다.
2. type과 policy를 검사한 뒤 name을 읽고 이미 해당 policy와 맞는 유효한 번호면 반환합니다.
   ECR/ECO 접두어가 policy와 다르거나 번호가 잘못되었으면 오류로 처리합니다.
3. Create Action은 RPE에 전달된 사업부를 우선 사용합니다. 전달된 값이 없거나 Modify Attribute Action이면
   객체의 `sdxECOrganization`을 조회합니다. 유효한 사업부를 확인한 뒤 한국 날짜를 한 번 확정합니다.
4. temp query bus로 해당 접두어·사업부·날짜의 기존 name들을 조회하고 최대 순번 + 1을 계산합니다.
5. `DomainObject.newInstance(context, objectId)`로 객체를 얻고 `setName(context, candidate)`로 이름을 변경합니다.
   실행 컨텍스트는 변경하지 않으며, 이 API도 changename 권한 검사를 받습니다.
6. 변경 실패 시 트랜잭션이 update 상태인지, 자기 이름이 원래대로인지,
   동일 type/name/revision을 가진 다른 객체가 실제 조회되는지 확인합니다.
   세 조건을 모두 만족할 때만 최대번호를 다시 조회하고 다음 후보로 재시도합니다(최대 100회).
7. 성공 후 실제 name을 재조회합니다. changename 트리거가 이름을 바꿨으면 실패합니다.
8. 전체 commit/abort는 원래 생성 서비스가 수행합니다. 이 JPO는 트랜잭션을 새로 열거나 commit/abort하지 않습니다.

조회 실패·권한 오류를 0001로 취급하지 않으며, 확인 불가능한 충돌이나 중단된 트랜잭션은 원래 예외를 전달합니다.
서로 다른 생성 객체를 lockForUpdate하거나 JVM synchronized를 쓰는 것으로 서버 간 채번을 직렬화했다고 주장하지 않습니다.

## Modify Attribute Action 연결

1. 현재 타입과 부모 타입의 `create action`, `modifyattribute action` 프로그램과 전체 Input을 확인하고 보관합니다.
2. `jpo/sdxEcrNumbering_mxJPO.java`를 기존 프로그램 이름 `sdxEcrNumbering`으로 등록하고 컴파일합니다.
3. 기존 Create Action 체인에서 **기존 커스텀 채번 항목만** 빼고 나머지 OOTB 및 커스텀 항목을 보존합니다.
4. Modify Attribute Action 체인에 `sdxEcrNumbering.createAction` 호출을 추가합니다.
   Trigger Program Parameters의 Argument 1은 `${OBJECTID}`, Argument 2는 `${ATTRNAME}`입니다.
   Execute Deferred는 끕니다. `prepare_trigger_registration.py`로 MQL 초안을 생성할 수 있습니다.
   기존 유효 체인이 `emxTriggerManager`이면 전체 Input을 보존합니다. 직접 연결된 다른 프로그램이면 기존 호출도 보존하도록 연결합니다.

타입 이벤트는 모든 속성 수정에서 실행되고, JPO는 `sdxECOrganization`만 처리합니다.
이미 유효한 번호가 있는 ECR/ECO의 속성을 수정해도 번호는 유지됩니다.
이 트리거를 쓰면 기존 미채번 ECR/ECO에도 해당 속성을 저장할 때 최초 채번이 발생할 수 있습니다.
새 객체의 생성에만 적용해야 한다면 생성 백엔드의 저장 직후 호출을 사용합니다.

## 동시성 보장 범위

이 구현은 **최대번호 조회 + rename 충돌 재시도 방식**입니다. 공유 카운터 잠금 방식이 아닙니다.

- DB의 동일 객체 식별 조합(type/name/revision 등)에 대한 유일성 검사가 최종 중복 방지 근거입니다.
  name 문자열 하나만 전역 유일하다고 가정하면 안 됩니다.
- 같은 사업부에 여러 revision/type/vault 식별 범위가 섞이면 두 요청이 같은 name으로 성공할 수 있습니다.
  모든 발급 대상이 같은 유일성 범위를 쓰는지 설치 DB에서 확인해야 합니다.
- 중복 오류가 rename 시점에 발생하고 실패 후에도 바깥 update 트랜잭션이 유효하며,
  승자 객체를 재조회할 수 있을 때만 JPO 내부에서 자동 재시도할 수 있습니다.
- DB가 전체 트랜잭션을 중단하거나 오류를 commit까지 미루거나 경쟁 객체가 조회되지 않으면
  이 JPO는 실패를 전달합니다. Create Action 안에서 새 트랜잭션을 만들어 우회하지 않습니다.
- 조회 권한으로 일부 번호가 숨겨질 수 있습니다. 전체 번호 조회 권한이 있어야 최대값을 정확히 구합니다.
- 마지막 번호 객체가 삭제되면 그 번호가 재사용될 수 있습니다. 별도 영속 이력 없이 삭제된 최대번호까지 복원하지 못합니다.
- 클라이언트가 이미 올바른 형식의 ECR 이름을 보내면 그대로 보존합니다.
  이 검사는 발급 증명이 아니므로 임의 이름 지정 경로도 통제해야 합니다.

따라서 실제 서버 검증 전에는 “모든 동시 요청이 자동 재시도되어 성공한다”거나
“서로 다른 식별 범위에서도 전역 name 중복이 불가능하다”고 보장하지 않습니다.

## 검증

`python3 run_jpo_only_tests.py`는 배포 JPO 원본을 SDK 대역과 컴파일하고,
MX/NW 등 사업부 변환, ECR/ECO 분리, 빈 속성 및 잘못된 값 오류, 기존 번호 보존,
다른 속성 건너뛰기, 순번 경계와 충돌 재시도를 검사합니다.

실제 R2026x 환경에서는 ECR 발의(MX/NW)와 CO를 각각 생성해,
트리거 실행 시점의 속성값과 트랜잭션 상태, 화면·REST 응답·DB의 name 일치,
생성 실패 시 rollback을 확인합니다. 생성 경로가 속성을 기본값으로만 두거나
속성 수정 이벤트를 생략하는 경우에는 저장을 담당하는 백엔드에서 채번을 호출합니다.

[DS Multi-trigger Events](https://cjlr.srm.covisint.com/enovia/docv6/English/DteCustomizingMap/dte-c-trigger-design-multitrigger.htm) · [DS Business Object Event Macros](https://cjlr.srm.covisint.com/enovia/docv6/English/DteCustomizingMap/dte-r-macro-trigev-busobj.htm)
