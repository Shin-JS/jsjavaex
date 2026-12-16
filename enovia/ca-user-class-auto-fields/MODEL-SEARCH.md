# sdxECModel — 검색 선택 전용 필드

`sdxECChangeAction` 생성창의 `sdxECModel`은 **선택 사항**입니다. 돋보기에서 `sdxMTopAssy` 한 건만 선택합니다.

## 동작

- 기존 입력란은 읽기 전용으로 유지합니다. 직접 입력, 붙여넣기, 자동완성은 지원하지 않습니다.
- × 버튼으로 선택을 해제합니다. ECR에서 자동 입력된 값은 사용자가 수정하지 않은 경우 함께 지웁니다.
- 검색 취소 시 기존 선택을 유지합니다. 선택 해제 후 도착한 이전 응답은 무시합니다.
- 최종 직렬화에서도 실제 선택한 값 또는 빈 값만 반영. BL/기본값/기본 tweaker에 남은 임의 값은
  저장하지 않음. `sdxECModelText`가 같은 그룹에 있으면 기존 Text 복사 규칙이 정제된 값을 복사.
- 검색 모듈/서비스 로딩 실패 시에도 선택 사항은 빈 값으로 저장 가능. 서비스 실패를 유효한 선택으로 처리하지 않음.

선택을 확정하면 `EnterpriseExtension.V_PartNumber`를 `sdxECModel`의 표시값과 저장값으로 사용합니다.
Part Number가 비어 있으면 해당 선택을 확정할 수 없습니다. 검색 대상 타입은 `sdxMTopAssy`입니다.
`sdxECCAEnableModelSearch=false`를 명시하면 기존처럼 검색 기능과 선택 전용 보완을 적용하지 않습니다.
이미 배포된 Searchable 서비스는 이 기능의 선행 조건이 아닙니다.

## 배포

기존 설치본의 다른 OOTB 블록을 다시 변경할 필요는 없습니다.

[README의 현재 세 파일](README.md)을 함께 배포합니다. 검색 UI와 선택 결과 처리는
`sdxECCAAutoClassService.js` C7, 모델 조회는 `sdxECCADataService.js` S5에 포함됩니다.
기존 named AMD 이름과 지연 실행을 유지합니다. 개별 ObjectSearch/ModelSearchService 파일은 배포하지 않습니다.
공통 ENORouteMgmt 서비스/Bootstrap 인스턴스를 재사용하거나 전역 자격증명을 변경하지 않습니다.

## 참조한 소스

사용자가 지정한 `Shin-JS/private-rag`의 저장된 두 버전을 읽었습니다. 원본 코드를 이 공개
프로젝트에 복사하지 않고, 컴포넌트/검색/모델 변경 계약을 참고해 커스텀 모듈을 작성했습니다.

| 버전·경로 (`references/` 이하) | blob SHA | 확인 내용 |
|---|---|---|
| `enovia-r2025x/3dspace/webapps/ENORouteMgmt/ENORouteMgmt.js` | `08c5781a75184358d1340b8fbd136b3bd806c08f` | ENORouteAutoComplete, InitiateRouteTemplateChooser, 3DSearch 조회 및 선택 |
| `enovia-r2024x/3dspace/webapps/ENORouteMgmt/ENORouteMgmt.js` | `6659771cf3a3d81d9d2a8f1fbaf72d78334d07a1` | 동일 자동완성/선택 계약 비교 |
| `enovia-r2025x/3dspace/webapps/WUXAutoComplete/WUXAutoComplete.js` | `3168036d24cb69ad1d30605727edadeb167f154c` | 자유 입력 금지, selectedItems, input/selection 이벤트, 지연 검색·종료 API |
| `enovia-r2025x/3dspace/webapps/EditPropWidget/EditPropWidget.js` | `04c1ca2a64a11fdef865b624e5c065035733667d` | 속성 모델 조회 및 새 모델 set을 통한 값 변경 |
| `enovia-r2025x/3dspace/webapps/ENOXSearchUIController/ENOXSearchUIController.js` | `18e4a1e11da160952f54fab683d4872f88996951` | 번들 내부 ObjectOpenSearchUtil 및 allowedTypes→type precond |

## 현장 확인

등록창에서 직접 입력과 붙여넣기가 차단되는지, 돋보기 선택과 취소, × 해제, 폼 갱신 후 표시값 및 저장값을 확인합니다.

## 선택 객체의 전체 속성 조회

돋보기에서 하나를 선택하면 해당 ID로 다음 Java 서비스를 호출합니다.

`GET /resources/v1/modeler/sdxECCA/models/{objectId}/attributes`

현재 인증 사용자와 생성창의 SecurityContext로 `sdxMTopAssy` 객체를 읽습니다.
관리자 권한으로 전환하지 않습니다. `DomainObject.getAttributeMap(context)`으로
이 객체의 상속/부착 interface 속성값을 조회합니다. 관계 속성 및 연결 객체 속성은 포함하지 않습니다.
기본 정보는 `id`, `physicalid`, `type`, `name`이며 실제 속성값은 `attributes` 객체에 담습니다.

```json
{
  "success": true,
  "id": "1.2.3.4",
  "physicalid": "선택한 physical ID",
  "type": "sdxMTopAssy",
  "name": "MODEL-001",
  "attributes": {"sdxModelCode": "CODE-001", "Title": "모델명"}
}
```

### 필드별 값 반영 위치

`sdxECCAAutoClassService.js` C7의 `accept(record)` 내부 `then(function (details) {...})`에서
`record.attributes`를 읽어 ECR 생성창의 다음 필드를 채웁니다.
서버는 지정된 interface의 값을 조회하고 응답에도 전체 속성명을 키로 사용합니다.

| 원본 sdxMTopAssy 속성 | ECR 속성 |
| --- | --- |
| `sdxMbomReferenceExt.sdxMPartPlantOrigin` | `sdxECModelStep` |
| `sdxMbomReferenceExt.sdxMPartSpec` | `sdxECModelCategory` |
| `sdxMbomReferenceExt.sdxMTempPartNo` | `sdxECModelProduct` |
| `sdxMbomReferenceExt.sdxMRealPartNo` | `sdxECModelProjectName` |
| `sdxMbomReferenceExt.sdxMPartReleaseAdmin` | `sdxECModelProjectCode` |

자동 입력은 생성창에서 표시되는 필드에 적용합니다. 읽기 전용 필드는 편집 제한을 유지한 채 값을 표시하고 생성 요청에 포함합니다. 한 필드에 여러 원본 값이 반환되면 임의로 합치지 않습니다.
모델 선택이 해제되면 해당 모델에서 자동으로 들어온 값은 비웁니다. 그 뒤 사용자가 직접 편집한 값은 보존합니다.
조회 중에는 저장을 막고, 조회 실패 시 선택을 비웁니다. 다른 선택/입력 변경/문맥 전환/
창 종료/재렌더링 후 도착한 이전 응답은 적용하지 않습니다.

### 추가 배포 파일

- `server/src/com/sdx/ecca/rest/SdxEccaModelService.java` (신규)
- `server/src/com/sdx/ecca/rest/SdxEccaModeler.java` (서비스 등록 추가)
- `webapps/sdxENOChgGovernanceUX/custom/services/sdxECCADataService.js` S5
- `webapps/sdxENOChgGovernanceUX/custom/services/sdxECCAAutoClassService.js` C7
- `webapps/sdxENOChgGovernanceUX/custom/services/sdxECCAAutoClassService.js` (조회 중 저장 방지)

Java 파일은 기존 커스텀 REST 서비스와 같은 방식으로 컴파일/배포해야 합니다.
이 개발 환경에는 Java 컴파일러와 ENOVIA 라이브러리가 없어 Java 실제 컴파일/호출 검증은
수행하지 못했습니다. 현장에서 객체 읽기 권한, physical ID와 bus ID 조회, 한글/빈 속성,
상속/interface 속성 포함 여부를 확인하십시오. JavaScript 대역 검사에서는 두 선택 경로,
전체 속성 전달, 역순 응답, 선택 해제, 조회 실패, 권한 문맥 변경을 확인했습니다.
