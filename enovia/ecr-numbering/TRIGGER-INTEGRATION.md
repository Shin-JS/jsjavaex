# ECR/ECO 채번 트리거 연결

## 기존 Create Action 유지

기존 OOTB 생성 어댑터와 REST 서비스는 원본을 사용합니다.
커스텀 위젯의 `sdxECCAAutoClassService.js`가 첫 생성 요청에 `sdxECOrganization`과
`SDXEC-TMP-<사업부>-<임시 식별자>` 형식의 기본 속성 `name`을 함께 넣습니다.
R2026x GD의 `ENONewAttributesImpl.setModifiedAttributesOnCreateParameters()`는
`internalAttributes`의 `basicAttribute: true`인 `name`을 `CreateParameters.setName()`으로 넘깁니다.

즉시 실행 Create Action은 객체 ID로 임시 이름을 읽고 `ECR-N…` 또는 `ECO-N…` 같은 최종 번호로 이름을 바꿉니다.
호출자의 쓰기 트랜잭션이 있으면 이름 변경도 그 안에서 수행합니다.
사업부 입력은 동일한 생성 요청의 `sdxECOrganization`에도 기존과 같이 저장됩니다.

- 프로그램 `sdxEcrNumbering`, 메서드 `createECRTriggerTest`, Argument 1 `${OBJECTID}`로 등록합니다. 기존 Method Name이 `createAction`이면 JPO 배포와 함께 변경합니다. Execute Deferred는 끕니다.
- 커스텀 위젯보다 먼저 JPO를 갱신합니다. 임시 이름 없이 들어오는 기존 호출은 저장된 `sdxECOrganization`을 사용합니다.
- 이전 RPE 버전을 로컬에서 적용했다면 생성 어댑터의 RPE 추가분을 되돌립니다.
  Modify Attribute Action을 별도로 시험했다면 채번 연결을 기존 Create Action으로 복원합니다.
- 로컬 JPO가 `void`라면 시그니처 및 기존 `return;`을 유지하고 사업부 조회 블록을 갱신합니다.

로컬 확인에서 먼저 NW 생성 요청의 두 값(`sdxECOrganization=NW`, `name=SDXEC-TMP-NW-…`)이 전달되는지 봅니다.
그다음 JPO의 `originalName`이 동일한 임시 이름인지 확인합니다. 생성 완료 후에는 화면 제목, DB의 최종 `name`,
생성 API 응답이 기존 표시 규칙을 따르는지 확인합니다. 특히 임시 이름이 응답이나 최종 DB name에 남지 않아야 합니다.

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
3. Create Action은 형식이 유효한 임시 이름에서 사업부를 확인합니다. 기존 형식의 호출과 Modify Attribute Action은
   객체의 `sdxECOrganization`을 조회합니다. 유효한 사업부를 확인한 뒤 한국 날짜를 한 번 확정합니다.
4. temp query bus로 해당 접두어·사업부·날짜의 기존 name들을 조회하고 최대 순번 + 1을 계산합니다.
5. `DomainObject.newInstance(context, objectId)`로 객체를 얻고 `setName(context, candidate)`로 이름을 변경합니다.
   번호 최대값 조회와 충돌 확인에만 `ContextUtil.pushContext`를 사용합니다.
   조회가 끝나면 실행 컨텍스트를 복원하므로 이름 변경에는 기존 changename 권한이 적용됩니다.
6. 변경 실패 시 트랜잭션이 update 상태인지, 자기 이름이 원래대로인지,
   동일 type/name/revision을 가진 다른 객체가 실제 조회되는지 확인합니다.
   세 조건을 모두 만족할 때만 최대번호를 다시 조회하고 다음 후보로 재시도합니다(최대 100회).
7. 성공 후 실제 name을 재조회합니다. changename 트리거가 이름을 바꿨으면 실패합니다.
8. 기존 쓰기 트랜잭션의 commit/abort는 원래 호출자가 수행합니다.
   객체 ID 한 개로 들어오는 Create Action에서 활성 트랜잭션이 없으면, JPO가 채번용 쓰기 트랜잭션을 열어 성공 시 commit하고 실패 시 abort합니다.
   이 경우 생성과 이름 변경의 롤백 범위는 별개입니다. 읽기 전용 또는 롤백 중인 트랜잭션에서는 채번하지 않습니다.

조회 실패·권한 오류를 0001로 취급하지 않으며, 확인 불가능한 충돌이나 중단된 트랜잭션은 원래 예외를 전달합니다.
서로 다른 생성 객체를 lockForUpdate하거나 JVM synchronized를 쓰는 것으로 서버 간 채번을 직렬화했다고 주장하지 않습니다.

## Modify Attribute Action 연결

1. 현재 타입과 부모 타입의 `create action`, `modifyattribute action` 프로그램과 전체 Input을 확인하고 보관합니다.
2. `jpo/sdxEcrNumbering_mxJPO.java`를 기존 프로그램 이름 `sdxEcrNumbering`으로 등록하고 컴파일합니다.
3. 기존 Create Action 체인에서 **기존 커스텀 채번 항목만** 빼고 나머지 OOTB 및 커스텀 항목을 보존합니다.
4. Modify Attribute Action 체인에 `sdxEcrNumbering.createECRTriggerTest` 호출을 추가합니다.
   Trigger Program Parameters의 Argument 1은 `${OBJECTID}`, Argument 2는 `${ATTRNAME}`입니다.
   Execute Deferred는 끕니다. `prepare_trigger_registration.py`로 MQL 초안을 생성할 수 있습니다.
   기존 유효 체인이 `emxTriggerManager`이면 전체 Input을 보존합니다. 직접 연결된 다른 프로그램이면 기존 호출도 보존하도록 연결합니다.

타입 이벤트는 모든 속성 수정에서 실행되고, JPO는 `sdxECOrganization`만 처리합니다.
이미 유효한 번호가 있는 ECR/ECO의 속성을 수정해도 번호는 유지됩니다.
이 트리거를 쓰면 기존 미채번 ECR/ECO에도 해당 속성을 저장할 때 최초 채번이 발생할 수 있습니다.
새 객체의 생성에만 적용하려면 위 Create Action 연결을 사용합니다.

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
- 여러 협업공간의 번호를 읽으려면 설치 서버에서 상승된 조회 컨텍스트가 채번 대상에 접근할 수 있어야 합니다.
- 마지막 번호 객체가 삭제되면 그 번호가 재사용될 수 있습니다. 별도 영속 이력 없이 삭제된 최대번호까지 복원하지 못합니다.
- 클라이언트가 이미 올바른 형식의 ECR 이름을 보내면 그대로 보존합니다.
  이 검사는 발급 증명이 아니므로 임의 이름 지정 경로도 통제해야 합니다.

따라서 실제 서버 검증 전에는 “모든 동시 요청이 자동 재시도되어 성공한다”거나
“서로 다른 식별 범위에서도 전역 name 중복이 불가능하다”고 보장하지 않습니다.

## 검증

`python3 run_jpo_only_tests.py`는 배포 JPO 원본을 SDK 대역과 컴파일하고,
MX/NW 사업부 변환, 저장 속성이 비어 있을 때 임시 이름을 통한 ECR/ECO 발급,
지원하지 않는 값과 임시 이름 오류, 기존 번호 보존,
다른 속성 건너뛰기, 순번 경계와 충돌 재시도를 검사합니다.

실제 R2026x 환경에서는 ECR 발의(MX/NW)와 CO를 각각 생성해 트리거 실행 시점의 임시 이름,
화면·REST 응답·DB의 최종 name, 생성 실패 시 rollback을 확인합니다.
다른 협업공간에 동일 일자·사업부의 마지막 번호를 만든 뒤, 그 객체를 조회할 수 없는 사용자로 새 객체를
생성해 다음 번호가 나오는지 확인합니다. NW 발의의 시작 화면 구성이 다르면
`ENOChgGovernanceUX.js`의 버튼 이벤트와 G0 연결에서 명령 ID가 서비스까지 전달되는지도 확인합니다.

[DS Multi-trigger Events](https://cjlr.srm.covisint.com/enovia/docv6/English/DteCustomizingMap/dte-c-trigger-design-multitrigger.htm) · [DS Business Object Event Macros](https://cjlr.srm.covisint.com/enovia/docv6/English/DteCustomizingMap/dte-r-macro-trigev-busobj.htm)
