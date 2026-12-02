# CA 상세창 수작업 기록

이 문서는 2026 상세 속성 패널을 로컬에서 직접 연결하며 확인한 코드 조각과 동작을 기록합니다. 로컬 파일 원문은 확보되지 않았습니다. 배포 가능한 저장소 구현은 [상세 서비스](webapps/sdxENOChgGovernanceUX/custom/services/sdxECCADetailService.js)를 참고하세요.

## 패널 연결과 속성 제어

- `ENOChgGovernanceUX.js`의 `ChgGovPropertiesPanel`에서 `getpropOptions(i)` 직후, **`new t(e)` 이전**에 상세 서비스 facet을 지정합니다. 생성자 뒤에 조건문이 있으면 패널이 기본 컨트롤러로 초기화됩니다.
- 위젯 초기화에서만 `widget.setValue("sdxECCAEnableDetailAttributeControl", true)`를 설정합니다.
- 로컬 구현은 `_onCompleteLoadModel`에서 부모 호출 후 모델을 얻고 `ChgDataService.getChangeActionInfo(objectId)`로 실제 `type`, `current`, `policy`를 확인했습니다. 확인값은 `sdxECChangeAction`, `ECR_CREATE`, `sdxECR`입니다. 정상 응답의 ECR_CREATE 규칙이 0건이면 CREATE로 재조회하는 흐름입니다.
- bus 응답을 적용하기 전에 `controller.getModel() !== model`이면 중단합니다. 표시·편집·순서를 필드 모델에 적용한 뒤 `controller.editPropertiesUI.initData([model])`로 다시 그립니다.

```javascript
if (widget.getValue("sdxECCAEnableDetailAttributeControl") === true) {
    e.facets = [{
        id: i.FACET_PROPERTIES,
        require: "DS/sdxENOChgGovernanceUX/custom/services/sdxECCADetailService"
    }];
}
```

필수 검증은 필드의 `mandatory`에 bus의 `mandatoryCheck`를 설정하여 OOTB 저장 검증을 사용합니다. 별표는 bus의 `mandatory`로 별도 제어합니다. 별표를 순회할 때 `getOrganizers()`에 배열의 `forEach`를 직접 호출하면 오류가 났으므로 `Object.keys(organizers || {})`로 순회합니다. 필수 검증을 확인할 때는 실제 CA 필드값을 하나 변경해야 합니다. OOTB는 변경사항이 없으면 저장을 비활성화합니다.

## 대표모델 검색 비교

| 항목 | 로컬 수작업에서 사용한 연결 |
|---|---|
| 대상 | `sdxECModel`의 `.formValue`, 돋보기 클래스 `sdxEccaModelSearchButton` |
| 표시 | `updateSearchButton()`에서 현재 모델, 편집 모드, 패널/필드 읽기 전용 여부와 표시 여부를 확인. `editionSwitched`에서도 재평가 |
| 팝업 | `ObjectOpenSearchUtil.launchSearch`, `allowedTypes: "sdxMTopAssy"`, 단일 선택 |
| 자동완성 | `DS/WUXAutoComplete/AutoComplete`와 TreeDocument/TreeNodeModel 사용. 3자부터 S5 `sdxECCAModelSearchService.search` 호출 |
| 요청 오류 수정 | S5 검색 요청에 `label` 필요. 누락 시 HTTP 400 `missing label parameter` |
| 너비 | `.formTweakerContainer`에 `flex: 1 1 0`, `min-width: 0`; 돋보기는 28px 고정 |

대화에서는 팝업 열기·선택 콜백, 자동완성 요청 오류 해소, 필수 빈값 저장 차단을 확인했습니다. 당시 `sdxMTopAssy` 대상이 준비되지 않아 모델 선택 후 최종 저장까지는 확인하지 못했습니다. 저장소 구현은 검색 UI 재연결을 `_refreshModelSearch()`에서 처리하며 돋보기 클래스는 `sdxEccaDetailModelSearch`입니다. 로컬 비교 시 실제 배포 JS에 해당 버전의 연결 코드가 포함됐는지 확인하세요.
