# CA 상세보기 우측 속성 제어 — 2026

저장소 작업 경로: `enovia/ca-detail-attribute-control/`.
생성창 작업 폴더와 별도로 배포 소스·연결 메모·검사를 관리합니다.

제어 bus 조회는 기존 생성창 폴더의 [sdxECCADataService.js](../ca-user-class-auto-fields/webapps/sdxENOChgGovernanceUX/custom/services/sdxECCADataService.js)를 공용 런타임 서비스로 재사용합니다.
이 폴더에 복제하거나 생성창 소스를 변경하지 않습니다. 서버에는 해당 공용 파일과 기존 제어 조회 Java 서비스가 배포되어 있어야 합니다.

우리 위젯의 우측 속성 패널에만 제어 bus 규칙을 적용합니다. 공통 속성 위젯을 수정하지 않고
OOTB의 `facets` 옵션에서 속성 탭 컨트롤러를 지정합니다. 실제 필드 구성·권한 계산·편집 전환·검증·저장은
기존 `EditPropController`를 상속해 사용합니다.

## 배포 및 연결

1. `webapps/sdxENOChgGovernanceUX/custom/services/sdxECCADetailService.js`를 같은 경로에 배포합니다.
2. 기존 `sdxECCADataService.js`도 필요합니다. 생성창과 동일한 S4 제어 bus 조회 서비스를 사용합니다.
3. `webapps/ENOChgGovernanceUX/ENOChgGovernanceUX.js` 수정 메모의 **D0**를 적용합니다.
   실제 2026 `ChgGovPropertiesPanel` 생성자에서 `getpropOptions(i)`와 `new t(e)` 사이에 옵션 블록만 추가합니다.
   이 파일은 상세창 D0 연결만 설명합니다. 생성창 연결 변경은 없습니다. 이 메모 파일 전체로 서버 파일을 교체하지 않습니다.
4. **우리 위젯 초기화에서만** 아래 값을 지정합니다. 공용 위젯 HTML에는 지정하지 않습니다.

```javascript
widget.setValue("sdxECCAEnableDetailAttributeControl", true);
```

새 옵션은 패널 생성 시 적용됩니다. 배포 후 이미 열린 상세창은 닫고 위젯을 다시 로드합니다.
위 설정은 생성 위젯의 `ENOChgGovernance.html` H1 설정 메모에도 포함돼 있습니다.
상세 최초 응답에서 속성 모델이 아직 없으면 OOTB에서 모델을 먼저 만들고
현재 CA의 제어 규칙이 도착할 때까지 제어 대상 필드를 숨깁니다.
정보 아이콘 클릭 전에 상세 화면 진입 과정에서 패널이 만들어질 수 있습니다.
`EditPropWidget.js`, `ConstantsMapping`, `Form`과 공통 prototype 수정은 필요 없습니다.
OOTB 변경은 `ENOChgGovernanceUX.js` 안 D0의 한 생성자에 한정됩니다.

## 대상과 격리

- 위 전용 옵션이 없는 위젯은 OOTB 속성 탭 모듈을 그대로 사용하며 커스텀 파일도 로딩하지 않습니다.
- 옵션을 켠 위젯에서는 실제 DB 타입이 `sdxECChangeAction`인 객체를 단일·다중 선택에서 제어합니다.
- 제어 대상이 없는 일반 CA, CO, CR 선택은 원래 컨트롤러가 처리합니다.
- D0의 `sdxEccaDetailTypes` 배열에 실제 파생 타입명을 명시하면 해당 타입도 포함할 수 있습니다.
  `ChangeAction`이라는 상위 구분이나 `isKindOfType`만으로 대상이라고 판정하지 않습니다.
- 적용 상태·규칙은 상세창 인스턴스에만 보관합니다. 전역 캐시와 공통 prototype 변경이 없습니다.
- 대상 객체·tenant·권한 문맥 변경 또는 종료 뒤 도착한 이전 규칙 응답은 적용하지 않습니다.
  권한 문맥이 바뀐 경우 현재 문맥으로 상세 정보를 새로고침해야 합니다.

## 상태 및 CREATE 대체 규칙

`ECR_CREATE`는 `sdxECChangeAction` 타입 객체의 Policy에 정의된 실제 상태명입니다.
다른 단계도 같은 방식으로 객체의 실제 현재 상태명으로 조회합니다. 화면 구분용 상수로 고정하지 않습니다.
타입, 상태, 정책은 조회 응답의 직접 DB 값 또는 속성 목록의 `valueDB`를 사용합니다.
표시값만 있거나 필요한 값이 빠져 있으면 `ChgDataService.getChangeActionInfo`로 보완합니다.
추가 조회는 이미 확인한 DB 값을 덮어쓰지 않습니다.
상태가 없으면 오류를 표시하고 편집/저장을 차단합니다. 임의로 ECR_CREATE/CREATE로 가정하지 않습니다.

| 첫 조회 | 결과 | 처리 |
|---|---|---|
| ECR_CREATE | 정상 1건 이상 | ECR_CREATE 규칙 사용 |
| ECR_CREATE | 정상 0건 | CREATE로 한 번 더 조회 |
| CREATE 대체 조회 | 정상 0건 | 제어 대상 필드 숨김, 임의로 전체 표시하지 않음 |
| ECR_CREATE | 실패·권한 오류·잘못된 응답 | 오류 표시, 편집/저장 차단, CREATE로 대체하지 않음 |
| 다른 실제 상태 | 정상 0건 | 해당 상태의 빈 규칙 적용, CREATE로 대체하지 않음 |
| 실제 상태 확인 불가 | 상태 조회값 없음 | 오류 표시·편집/저장 차단, 제어 bus 조회 안 함 |

대체는 속성 하나씩 합치는 방식이 아닙니다. ECR_CREATE에 규칙이 하나라도 있으면 그 상태의 목록만 사용합니다.
기존 서버 API는 그대로 사용하며 Java/JPO/MQL 스키마 변경이 없습니다.
규칙 조회에는 확인된 객체 정책과 `sdxECOrganization`의 영문 대문자 사업부 코드를 전달합니다.
정책이 비어 있더라도 실제 타입과 상태가 확인되면 기존 상태 전용 조회를 사용할 수 있습니다.
사업부 값이 없으면 기존 서비스 기본값 MX를 사용합니다.

## 속성 처리

`data`, `basicData`, `groupData`에 이미 내려온 속성의 표시 메타데이터를 복제해 적용합니다.
값·실제 속성명·path·select·분류/확장 식별자와 OOTB 섹션 구분은 유지합니다.
속성 탭에 없는 속성을 제어 bus 이름만 보고 새로 만들지는 않습니다.
분류 탭을 이동하거나 분류를 새로 연결하는 작업은 포함하지 않습니다.
현재 속성 응답에 CCMAttr 속성이 포함된 경우에만 그 필드에 같은 규칙을 적용합니다.

| 제어 항목 | 조회 모드 | 편집 모드 |
|---|---|---|
| Read | Y만 표시, 목록 밖/false는 숨김 | 동일 |
| Edit | 값 표시 | 기존 OOTB 권한도 허용하고 Edit=Y일 때만 편집 |
| Mandatory | 아이콘 없음 | 표시 가능한 편집 필드에 필수 아이콘 |
| MandatoryCheck | 필수 빈값 검증 없음 | 기존 OOTB mandatory 모델 속성에 연결 |
| Order | 모델 변환 후 같은 OOTB 구획 안에서 `order` 오름차순 | 동일 |

기본/확장 속성이 같은 폼에 있으면 `order`를 공통 순서 기준으로 적용합니다.
섹션과 그룹의 구성은 OOTB 구분을 따릅니다.

기존 서버 `visible=false`/읽기 전용/객체 수정 권한을 풀지 않습니다.
UI 위치가 없어 OOTB가 표시 대상에서 제외하는 기본/그룹 속성도 임의로 되살리지 않습니다.
Mandatory와 MandatoryCheck의 네 조합을 독립 적용합니다. 읽기 전용/숨김 필드의 필수 검증은 제외합니다.
숨김은 값 삭제나 서버 권한 변경이 아닙니다. sdxECType과 Text 보조 필드는 생성창과 같이 숨깁니다.
속성 응답에 기본 속성과 같은 이름의 CCMAttr 분류 속성이 함께 있으면 분류 필드를 우선 표시합니다.
분류 규칙 조회 이름에서만 끝의 CCMAttr을 제외하며 실제 저장 이름은 바꾸지 않습니다.

규칙 조회 중에는 이전 폼을 비우고 편집/저장을 막습니다. 실패 시 전체 필드 표시로 돌아가지 않습니다.
실제 편집 모드에 들어갈 때만 mandatory를 켜며, OOTB 입력 검증과 onSave/commit 경로를 유지합니다.
초기 화면에서 별도의 validateModel 호출로 필수 오류를 만들지 않습니다.

### 다중 선택

OOTB 병합 응답의 객체 ID별로 실제 정책·상태·사업부를 확인합니다. 필요한 값이 빠진 CA는 기존 OOTB 속성 조회에 개별 모델로 전달하며, 정책·상태가 필요하면 기존 CA 상세 조회로 보완합니다. 개별 속성 응답에서 사업부가 빈 기존 CA에는 단일 선택과 동일하게 MX를 적용합니다. 정책·상태·사업부가 같은 CA는 제어 조회 결과를 공유하며, 조회가 실패하면 일괄 편집을 차단합니다.

- 모든 제어 대상 CA에서 Read=Y인 공통 필드만 표시합니다. OOTB 권한과 모든 대상 CA의 Edit=Y가 충족되면 일괄 편집할 수 있습니다.
- 같은 필드의 Order가 다르면 가장 작은 값을 사용합니다.
- 한 CA라도 Mandatory=Y이면 편집할 때 필수 표시를 붙입니다. MandatoryCheck=Y인 CA의 현재 값을 각각 검사하며, 빈 필수값이 있으면 일괄 저장을 차단합니다.
필수 표시만 Y인 필드는 아이콘만, MandatoryCheck만 Y인 필드는 아이콘 없이 검증합니다.

## 대표모델 검색

편집 모드에서 표시되고 편집 가능한 `sdxECModel`에 돋보기와 선택 해제(×) 버튼을 붙입니다. 기본 입력란은 읽기 전용입니다.
분류 속성 `sdxECModelCCMAttr`가 우선 표시되는 경우에는 해당 입력란에 연결합니다.
돋보기에서 `sdxMTopAssy` 한 건만 선택할 수 있으며, 기존 `sdxECCADataService.js`의
모델 조회 서비스로 Part Number를 확인합니다. 선택한 번호는 OOTB TweakerManager의 모델 변경 경로에 반영되어
다른 상세 속성과 같은 저장·취소 처리를 거칩니다.

× 버튼은 대표모델과 이번 편집에서 자동 변경된 뒤 사용자가 수정하지 않은 연계값을 지웁니다.
편집을 열거나 검색을 취소할 때는 기존 값을 보존합니다. 조회 모드 전환, 대상 객체 또는 권한 문맥 변경,
패널 종료 후에 도착한 검색 응답은 적용하지 않습니다. 이 연결에 추가할 OOTB 수정은 없습니다.

## 검증과 한계

확인한 2026 참조 원본:

- private-rag `references/enovia-r2026x/3dspace/webapps/ENOChgGovernanceUX/ENOChgGovernanceUX.js`
  blob `2e8f017f2471ff3fd657b862f2c4e201f9932906` — ChgGovPropertiesPanel 생성자.
- 같은 버전의 `EditPropWidget/EditPropWidget.js`
  blob `67f66cbe31bab6939f625d96b0c76b413e93c661` — `_getFacet` 옵션 병합,
  `_onCompleteLoadModel`/`_buildFromResponse`/`fillFromServer`, mandatory 검증과 `onSave`.

```sh
node tests/test-detail-control.cjs /2026-원본/EditPropWidget.js
```

검사는 실제 2026 OOTB 컨트롤러·속성 모델 변환·검증기를 실행합니다.
통신·객체 모델의 이벤트 계층·WUX 입력 컴포넌트/DOM·DB 저장은 대역입니다.
필수 표시/검증 네 조합, Read/Edit 및 기존 권한 보존, 기존 응답/값 보존,
정상 0건 대체와 오류 미대체, CO/CR/일반 CA·옵션 없는 창 격리, 다중 선택의 공통 표시·편집과 객체별 필수 검증,
객체/문맥 변경·종료 후 늦은 응답 차단과 OOTB onSave의 검증/commit 도달 여부를 검사합니다.

설치 서버에서는 기본 응답의 실제 타입/상태 값, WUX 필수 아이콘과 편집·취소·새로고침,
필수 빈값 저장 차단 및 정상 저장, ECR_CREATE/CREATE 각 조회 결과,
일반 CA·CO·CR과 다른 위젯·동시 창을 확인해야 합니다. 실제 서버 UI/DB 실행 검증은 완료하지 않았습니다.

