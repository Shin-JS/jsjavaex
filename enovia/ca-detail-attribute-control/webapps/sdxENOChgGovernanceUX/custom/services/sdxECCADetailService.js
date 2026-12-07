/**
 * CA 우측 속성창 전용 facet. 공통 OOTB prototype/전역 설정은 변경하지 않습니다.
 * OOTB의 facets 옵션으로 이 모듈을 지정한 창만 사용합니다.
 * 서버 조회는 기존 DataService S4, 편집/검증/저장은 EditPropController를 사용합니다.
 */
define("DS/sdxENOChgGovernanceUX/custom/services/sdxECCADetailService", [
    "require",
    "UWA/Core",
    "DS/EditPropWidget/facets/Properties/EditPropController",
    "DS/EditPropWidget/models/EditPropAttributeModel"
], function (require, UWA, EditPropController, EditPropAttributeModel) {
    "use strict";

    var MODEL_TYPE = "sdxMTopAssy";
    var RICH_TEXT_ATTRIBUTES = ["sdxECPlan", "sdxECReason", "sdxECCondition"];
    var derivedRichTextFields = new WeakSet();
    // 등록창에서 사용하는 모델 확장 속성 → CA 속성 매핑입니다.
    var REPRESENTATIVE_FIELDS = {
        "sdxMbomReferenceExt.sdxMPartPlantOrigin": "sdxECModelStep",
        "sdxMbomReferenceExt.sdxMPartSpec": "sdxECModelCategory",
        "sdxMbomReferenceExt.sdxMTempPartNo": "sdxECModelProduct",
        "sdxMbomReferenceExt.sdxMRealPartNo": "sdxECModelProjectName",
        "sdxMbomReferenceExt.sdxMPartReleaseAdmin": "sdxECModelProjectCode"
    };

    function editable(ui) {
        var editMode = typeof ui.editMode === "boolean" ? ui.editMode :
            ui._sharedOptions && ui._sharedOptions.editMode;
        return editMode === true && !ui.isReadonly();
    }

    function modelSearchLine(ui, model) {
        var section = ui.getFormSection(), organizers = section && section.getOrganizers();
        var forms = Object.keys(organizers || {}).reduce(function (all, key) {
            return all.concat(organizers[key]._forms || []);
        }, []);
        for (var i = 0; i < forms.length; i++) {
            var line = (forms[i].fields || []).find(function (candidate) {
                var field = candidate._model === model && model.get(candidate._idAttr);
                var name = field && field.get("name");
                return (name === "sdxECModel" || name === "sdxECModelCCMAttr") &&
                    field.get("visible") !== false && !field.get("readOnly");
            });
            if (line) return line;
        }
    }

    function removeModelSearch(controller) {
        var search = controller._sdxModelSearch;
        if (!search) return;
        controller._sdxModelSearch = null;
        search.dispose();
    }

    function refreshModelSearch(controller) {
        try {
            controller._refreshModelSearch();
        } catch (error) {
            removeModelSearch(controller);
            console.error("[sdxECCA] 상세 대표모델 검색을 연결하지 못했습니다.", error);
        }
    }

    function loadModelService() {
        return new Promise(function (resolve, reject) {
            require(["DS/sdxENOChgGovernanceUX/custom/services/sdxECCADataService"], function () {
                require(["DS/sdxECCAAutoClass/sdxECCAModelSearchService"], resolve, reject);
            }, reject);
        });
    }

    function loadModelChooser() {
        return new Promise(function (resolve, reject) {
            require(["DS/ENOXSearchUIController/ENOXSearchUIController"], function () {
                require(["DS/ENOXSearchUIController/ObjectOpenSearchUtil"], resolve, reject);
            }, reject);
        });
    }

    function value(item) {
        if (item && typeof item === "object" && !Array.isArray(item)) {
            item = item.valueDB !== undefined ? item.valueDB : item.value;
        }
        if (Array.isArray(item)) item = item.length === 1 ? item[0] : null;
        return typeof item === "string" ? item : "";
    }

    function attributes(row) {
        return ["data", "basicData", "groupData"].reduce(function (all, key) {
            return all.concat(Array.isArray(row[key]) ? row[key] : []);
        }, []);
    }

    function propertyField(row, name) {
        return attributes(row).find(function (item) { return item && item.name === name; });
    }

    function databaseProperty(row, name) {
        var direct = row[name];
        var field = propertyField(row, name);
        var raw = direct && typeof direct === "object" && !Array.isArray(direct) ? direct.valueDB : direct;
        return value(raw) || value(field && field.valueDB);
    }

    function loadChangeActionInfo(id) {
        return new Promise(function (resolve, reject) {
            require(["DS/ENOChgServices/scripts/services/ChgDataService"], resolve, reject);
        }).then(function (service) {
            return service.getChangeActionInfo(id);
        }).then(function (response) {
            var info = response && Array.isArray(response.data) && response.data[0];
            if (!info) throw new Error("CA의 타입·상태·정책 조회 응답을 확인해 주세요.");
            return info;
        });
    }

    // OOTB fillFromServer의 읽기 전용 해석을 유지합니다. 생략된 권한도 임의로 풀지 않습니다.
    function readonly(field) {
        return !(field.readOnly === false || field.readOnly === "No" ||
            (!field.readOnly && field.selectable === "owner"));
    }

    function ruleFor(rules, name) {
        return rules.get(typeof name === "string" ? name.replace(/CCMAttr$/, "") : name);
    }

    // 모델 검색은 분류 필드에도 연결되며, 단계는 기본 필드를 우선 사용합니다.
    var modelFieldPriority = {
        sdxECModelCCMAttr: 0, sdxECModel: 1,
        sdxECModelStep: 0, sdxECModelStepCCMAttr: 1
    };

    function readRules(request) {
        return new Promise(function (resolve, reject) {
            // 통합 파일부터 로딩해야 내부 named AMD 모듈의 별도 URL 요청이 생기지 않습니다.
            require(["DS/sdxENOChgGovernanceUX/custom/services/sdxECCADataService"], function () {
                require(["DS/sdxECCAAutoClass/sdxECCAAttributeControlService"], resolve, reject);
            }, reject);
        }).then(function (service) {
            return service.read(request).then(function (rules) {
                if (!rules || request.isCancelled()) return null;
                if (rules.size || request.state !== "ECR_CREATE") {
                    return {rules: rules, state: request.state};
                }
                // 정상 0건일 때만 대체합니다. 통신/권한/설정 오류는 catch로 대체하지 않습니다.
                var fallback = Object.assign({}, request, {state: "CREATE"});
                return service.read(fallback).then(function (legacy) {
                    return legacy && !request.isCancelled() ? {rules: legacy, state: "CREATE"} : null;
                });
            });
        });
    }

    function selectionValue(row, name, id) {
        var field = propertyField(row, name);
        function forObject(raw) {
            if (raw && typeof raw === "object" && !Array.isArray(raw)) {
                raw = raw.valueDB !== undefined ? raw.valueDB : raw;
                if (raw && typeof raw === "object" && !Array.isArray(raw)) raw = raw[id];
            }
            return value(raw);
        }
        return forObject(field && field.valueDB) || forObject(row[name]);
    }

    function readUnmergedAttributes(ids, model, request) {
        if (!ids.length || request.isCancelled()) return Promise.resolve(new Map());
        var objects = model.getMergingModels();
        var selected = ids.map(function (id) { return objects[id]; });
        if (selected.some(function (object) { return !object || object.isMergedModel(); })) {
            return Promise.reject(new Error("다중 선택에 포함된 CA 객체를 확인하지 못했습니다."));
        }
        return new Promise(function (resolve, reject) {
            require(["DS/EditPropWidget/ajaxRequests/EditPropAjaxRequests"], resolve, reject);
        }).then(function (service) {
            if (request.isCancelled()) return new Map();
            return new Promise(function (resolve, reject) {
                // Normal OOTB read: passing only individual models omits the merge format.
                service.getListOfAttributes({
                    handleRequest: {},
                    modelList: selected,
                    tenant: request.tenant,
                    securityContext: request.securityContext,
                    attributes: true,
                    navigateToMain: true,
                    readonly: request.readonly,
                    onComplete: function (response) {
                        if (request.isCancelled()) { resolve(new Map()); return; }
                        if (!response || response.success === false || !Array.isArray(response.results)) {
                            reject(new Error("선택한 CA의 개별 속성 조회에 실패했습니다."));
                            return;
                        }
                        var rows = new Map();
                        response.results.forEach(function (row) {
                            if (row && row.success !== false && !row.error && !row.ids && row.physicalID) {
                                rows.set(row.physicalID, row);
                            }
                        });
                        resolve(rows);
                    }
                });
            });
        });
    }

    function selectionContext(row, id) {
        return {
            id: id,
            type: selectionValue(row, "type", id),
            current: selectionValue(row, "current", id),
            policy: selectionValue(row, "policy", id),
            organization: selectionValue(row, "sdxECOrganization", id)
        };
    }

    function completeSelectionContext(info, row) {
        if (!row) throw new Error("선택한 CA의 개별 속성 응답을 확인하지 못했습니다.");
        var individual = selectionContext(row, info.id);
        var field = propertyField(row, "sdxECOrganization");
        var hasOrganization = field && (field.valueDB !== undefined || field.value !== undefined) ||
            Object.prototype.hasOwnProperty.call(row, "sdxECOrganization");
        var organization = hasOrganization ?
            individual.organization || value(field && field.value) || "MX" : info.organization;
        return {
            type: individual.type || info.type,
            current: individual.current || info.current,
            policy: individual.policy || info.policy,
            organization: organization
        };
    }

    function readSelectionRules(row, types, model, request) {
        var requests = new Map();
        var contexts = row.ids.map(function (id) { return selectionContext(row, id); });
        var missing = new Set(contexts.filter(function (info) {
            return !info.type || !info.current || !info.policy ||
                (info.organization !== "MX" && info.organization !== "NW");
        }).map(function (info) { return info.id; }));
        return readUnmergedAttributes(Array.from(missing), model, request).then(function (rows) {
            return Promise.all(contexts.map(function (info) {
                if (request.isCancelled()) return null;
                var id = info.id;
                var context = missing.has(id) ? completeSelectionContext(info, rows.get(id)) : info;
                if (context.type && types.indexOf(context.type) < 0) return null;
                return Promise.resolve().then(function () {
                    if (request.isCancelled() || (context.type && context.current && context.policy)) return null;
                    return loadChangeActionInfo(id);
                }).then(function (details) {
                    if (request.isCancelled()) return null;
                    if (details) {
                        context.type = context.type || value(details.type);
                        context.current = context.current || value(details.current);
                        context.policy = context.policy || value(details.policy);
                        context.organization = context.organization || value(details.sdxECOrganization);
                    }
                    return readSelectedRules(id, context);
                });
            }));
        }).then(function (entries) {
            var selected = entries.filter(Boolean);
            if (request.isCancelled()) return null;
            if (!selected.length) return {};
            var combined = new Map();
            selected[0].rules.forEach(function (_, name) {
                var rules = selected.map(function (entry) { return entry.rules.get(name); });
                if (!rules.every(function (rule) { return rule && rule.read; })) return;
                combined.set(name, {
                    read: true,
                    edit: rules.every(function (rule) { return rule.edit; }),
                    order: Math.min.apply(null, rules.map(function (rule) { return rule.order; })),
                    mandatory: rules.some(function (rule) { return rule.mandatory; }),
                    mandatoryObjects: selected.filter(function (_, index) {
                        return rules[index].mandatoryCheck;
                    }).map(function (entry) { return entry.id; })
                });
            });
            return {rules: combined};
        });

        function readSelectedRules(id, info) {
            if (request.isCancelled()) return null;
            if (!info.type) throw new Error("선택한 객체의 실제 타입을 확인하지 못했습니다.");
            if (types.indexOf(info.type) < 0) return null;
            var state = info.current, policy = info.policy, organization = info.organization;
            if (!state || state !== state.trim() || !policy ||
                    (organization !== "MX" && organization !== "NW")) {
                throw new Error("선택한 CA의 정책·상태·사업부 설정을 확인해 주세요.");
            }
            var key = JSON.stringify([state, policy, organization]);
            if (!requests.has(key)) {
                requests.set(key, readRules(Object.assign({}, request, {
                    state: state, policy: policy, organizationCode: organization
                })));
            }
            return requests.get(key).then(function (result) {
                if (request.isCancelled()) return null;
                if (!result) throw new Error("선택한 CA의 속성 제어 설정을 조회하지 못했습니다.");
                return {id: id, rules: result.rules};
            });
        }
    }

    function blank(value) {
        if (Array.isArray(value)) return value.length === 0 || value.every(blank);
        return value == null || (typeof value === "string" && value.trim() === "");
    }

    // 등록창과 같은 문단, 줄바꿈, 표 셀 구분 규칙을 사용합니다.
    function extractRichText(value) {
        if (Array.isArray(value)) return value.map(extractRichText);
        if (value == null) return "";
        var template = document.createElement("template");
        template.innerHTML = String(value);
        var text = "";
        function newline() {
            if (text && text.slice(-1) !== "\n") text += "\n";
        }
        function read(node) {
            if (node.nodeType === 3) { text += node.nodeValue; return; }
            if (node.nodeType !== 1) return;
            var tag = node.tagName.toLowerCase();
            if (/^(script|style|template|noscript)$/.test(tag)) return;
            if (tag === "br") { text += "\n"; return; }
            var block = /^(p|div|li|ul|ol|blockquote|pre|h[1-6]|table|thead|tbody|tfoot|tr|hr)$/.test(tag);
            if (block) newline();
            if (/^(td|th)$/.test(tag) && node.previousElementSibling) text += "\t";
            Array.prototype.forEach.call(node.childNodes, read);
            if (block) newline();
        }
        Array.prototype.forEach.call(template.content.childNodes, read);
        return text.replace(/\u00a0/g, " ").replace(/^\n+|\n+$/g, "");
    }

    function syncRichTextFields(model) {
        var changed = model.getChangedValues();
        var objects = model.isMergedModel() ? model.getMergingModels() : {a: model};
        var fields = Object.values(model.getAllAttributes());
        var updates = [];
        RICH_TEXT_ATTRIBUTES.forEach(function (name) {
            var source = fields.find(function (field) {
                return field instanceof EditPropAttributeModel && field.get("name") === name &&
                    !field.get("isTransient");
            });
            if (!source) return;
            var targetName = name + "Text";
            var target = fields.find(function (field) {
                return field instanceof EditPropAttributeModel && field.get("name") === targetName &&
                    field.get("facet") === source.get("facet") && !field.get("isTransient");
            });
            var sourceChanges = changed[source.getIdentifier()] && source.getChangedIds();
            var targetId = target && target.getIdentifier();
            Object.keys(objects).forEach(function (id) {
                var object = objects[id], update = sourceChanges && sourceChanges[id];
                var field = targetId && object.get(targetId);
                var restore = !update && field && derivedRichTextFields.has(field) && field.hasChanged();
                if (!update && !restore) return;
                if (!field) throw new Error(targetName + " 저장 속성을 상세 모델에서 찾을 수 없습니다.");
                var text = update && extractRichText(update.valueDB == null ? update.value : update.valueDB);
                var value = restore ? field.initialsValues.value : text;
                var valueDB = restore ? field.initialsValues.valueDB : text;
                if (field.get("value") === value && field.get("valueDB") === valueDB) return;
                var next = new EditPropAttributeModel(UWA.clone(field));
                next.set("value", value);
                next.set("valueDB", valueDB);
                if (!restore) derivedRichTextFields.add(next);
                updates.push({model: object, id: targetId, field: next});
            });
        });
        updates.forEach(function (update) {
            update.model.set(update.id, update.field);
        });
    }

    function controlledResponse(response, rules) {
        var copy = Object.assign({}, response);
        copy.results = response.results.map(function (row) {
            var result = Object.assign({}, row);
            var classificationNames = new Set(attributes(row).filter(function (field) {
                return typeof field.name === "string" && /CCMAttr$/.test(field.name);
            }).map(function (field) { return field.name.replace(/CCMAttr$/, ""); }));
            ["data", "basicData", "groupData"].forEach(function (key) {
                if (!Array.isArray(row[key])) return;
                result[key] = row[key].map(function (field) {
                    var next = Object.assign({}, field), rule = ruleFor(rules, field.name);
                    var show = !!rule && rule.read && field.visible !== false &&
                        field.name !== "sdxECType" && !/Text$/.test(field.name) &&
                        (modelFieldPriority[field.name] !== undefined || !classificationNames.has(field.name));
                    next.visible = show;
                    next.readOnly = !show || readonly(field) || !rule.edit;
                    // 조회 모드의 초기 빈값 오류를 만들지 않습니다. 편집 시 모델에 설정합니다.
                    next.mandatory = false;
                    return next;
                });
            });
            return result;
        });
        return copy;
    }

    return EditPropController.extend({
        init: function () {
            this._sdxRevision = 0;
            this._sdxDisposed = false;
            this._sdxRules = null;
            this._sdxPending = false;
            this._parent.apply(this, arguments);
            this._installDetailUI();
        },

        loadModels: function () {
            removeModelSearch(this);
            this._sdxRevision++;
            this._sdxRules = null;
            this._sdxPending = true;
            return this._parent.apply(this, arguments);
        },

        _securityContext: function () {
            var context = this.options.context;
            var result = context && typeof context.getSecurityContext === "function" && context.getSecurityContext();
            return result && result.SecurityContext || "";
        },

        _onCompleteLoadModel: function (response, options) {
            var self = this, parent = EditPropController.prototype._onCompleteLoadModel;
            var rows = response && response.results;
            var row = Array.isArray(rows) && rows.length === 1 ? rows[0] : null;
            var types = this.options.sdxEccaDetailTypes || ["sdxECChangeAction"];
            var model = this.getModel();
            if (row && model && !model.isMergedModel() && this._getID(row) &&
                    this._getID(row) !== model.get("objectId")) return;
            var type = row && databaseProperty(row, "type");
            var resolveType = row && !type && !!(row.type || propertyField(row, "type"));
            // 상위 ChangeAction/isKindOfType이 아니라 실제 DB 타입이 대상일 때만 적용합니다.
            var enabled = this.options.sdxEccaDetail;
            if ((enabled === undefined || enabled === true) && row && response.success !== false && Array.isArray(types) &&
                    model && model.isMergedModel() && Array.isArray(row.ids) && row.ids.length > 1 &&
                    response.transactionid) {
                if (response.transactionid !== model.get("objectId")) return;
                var readonly = this.isUIReadonly();
                return this._loadControlledDetail(response, options, model, function (request) {
                    return readSelectionRules(row, types, model, Object.assign({}, request, {readonly: readonly}));
                });
            }
            if ((enabled !== undefined && enabled !== true) || !row || response.success === false ||
                    response.transactionid || row.ids || !Array.isArray(types) ||
                    (types.indexOf(type) < 0 && !resolveType) || (model && model.isMergedModel())) {
                this._sdxRules = null;
                this._sdxPending = false;
                removeModelSearch(this);
                return parent.apply(this, arguments);
            }
            var id = this._getID(row);
            if (!model) {
                // Some first-load responses arrive before OOTB has built the properties model.
                // Supply identity only until the object's field rules are available.
                this._sdxPending = true;
                this._sdxRules = null;
                var initial = controlledResponse(response, new Map());
                initial.results[0].modifyAccess = false;
                var nativeResult = parent.call(this, initial, options);
                model = this.getModel();
                if (!model || model.isMergedModel() || model.get("objectId") !== id) {
                    this._sdxPending = false;
                    return nativeResult;
                }
            }
            if (id !== model.get("objectId")) return; // 이전 선택 객체의 늦은 응답
            // ECR_CREATE도 실제 Policy 상태입니다. 상태가 없다고 초기 단계로 가정하지 않습니다.
            var state = databaseProperty(row, "current");
            var policy = databaseProperty(row, "policy");
            var organization = value(row.sdxECOrganization) || value(propertyField(row, "sdxECOrganization"));
            var resolveInfo = resolveType || !state || !policy;
            return this._loadControlledDetail(response, options, model, function (request) {
                if (!resolveInfo) return null;
                return loadChangeActionInfo(id).catch(function (error) {
                    // A known type and state still suffice for the legacy query.
                    if (!resolveType && state) return null;
                    throw error;
                });
            }, function (info, request) {
                if (resolveType) type = value(info && info.type);
                if (!type) throw new Error("CA의 실제 타입을 확인하지 못했습니다.");
                if (types.indexOf(type) < 0) return {};
                state = state || value(info && info.current);
                policy = policy || value(info && info.policy);
                organization = organization || value(info && info.sdxECOrganization);
                if (!state || state !== state.trim()) throw new Error("CA의 현재 Policy 상태를 확인하지 못했습니다.");
                return readRules(Object.assign({}, request, {
                    state: state,
                    policy: policy || undefined,
                    organizationCode: organization === "MX" || organization === "NW" ? organization : undefined
                }));
            });
        },

        _loadControlledDetail: function (response, options, model, load, resolveRules) {
            var self = this, parent = EditPropController.prototype._onCompleteLoadModel;
            var id = model.get("objectId"), revision = this._sdxRevision;
            var context = this._securityContext(), tenant = model.getTenant();
            function cancelled() {
                return self._sdxDisposed || revision !== self._sdxRevision ||
                    self.getModel() !== model || model.get("objectId") !== id ||
                    model.getTenant() !== tenant || self._securityContext() !== context;
            }
            var request = {securityContext: context, tenant: tenant,
                url: this.options.sdxEccaDetailControlUrl, isCancelled: cancelled};
            this._sdxPending = true;
            this._sdxRules = null;
            removeModelSearch(this);
            this.editPropertiesUI.initData([]);
            this.editPropertiesUI.switchComponentMode(true);
            this.updateReadWriteAccess(false);
            this.switchSaveButton(false);
            this.showLoader();
            return Promise.resolve().then(function () {
                if (!cancelled()) return load(request);
            }).then(function (result) {
                if (!cancelled()) return resolveRules ? resolveRules(result, request) : result;
            }).then(function (result) {
                if (cancelled()) {
                    if (!self._sdxDisposed && revision === self._sdxRevision && self.getModel() === model) self.hideLoader();
                    return;
                }
                if (!result) throw new Error("상세 속성 설정을 조회하지 못했습니다.");
                self._sdxRules = result.rules || null;
                self._sdxRuleState = result.state;
                self._sdxPending = false;
                // 기존 모델 구성·권한 계산·화면 구성으로 돌아갑니다.
                parent.call(self, result.rules ? controlledResponse(response, result.rules) : response, options);
                refreshModelSearch(self);
            }).catch(function (error) {
                if (cancelled()) return;
                self._sdxRules = null;
                self._sdxPending = true;
                self.hideLoader();
                self.editPropertiesUI.initData([]);
                self.editPropertiesUI.switchComponentMode(true);
                self.updateReadWriteAccess(false);
                self.switchSaveButton(false);
                self._setError(error.message || "상세 속성 설정을 조회하지 못했습니다.", "error");
            });
        },

        _buildFromResponse: function () {
            var result = this._parent.apply(this, arguments);
            var rules = this._sdxRules, model = this.getModel();
            if (!rules || !model) return result;

            // OOTB prepends a deployment/mask rank to UIPosition. Use one rank for
            // controlled fields after conversion so Order controls sorting within each form.
            var fields = Object.values(model.getAllAttributes()).filter(function (field) {
                return field && typeof field.get === "function" && field.get("visible") === true;
            });
            var preferredFields = new Map();
            fields.forEach(function (field) {
                var name = field.get("name"), priority = modelFieldPriority[name];
                if (priority === undefined) return;
                var key = name.replace(/CCMAttr$/, ""), preferred = preferredFields.get(key);
                var preferredPriority = preferred && modelFieldPriority[preferred.get("name")];
                if (!preferred || priority < preferredPriority ||
                    (priority === preferredPriority && preferred.get("group") !== "Default" && field.get("group") === "Default")) {
                    preferredFields.set(key, field);
                }
            });
            fields.forEach(function (field, index) {
                var name = field.get("name"), preferred = typeof name === "string" && preferredFields.get(name.replace(/CCMAttr$/, ""));
                if (preferred && preferred !== field) {
                    field.set("visible", false);
                    field.set("readOnly", true);
                    return;
                }
                var rule = ruleFor(rules, name);
                if (rule) field.set("positionUI", "1-1-" + rule.order + "-" + index);
            });
            return result;
        },

        _installDetailUI: function () {
            var self = this, ui = this.editPropertiesUI;
            // 이 인스턴스만 연결합니다. OOTB prototype은 변경하지 않습니다.
            var update = ui.updateTable, mode = ui._switchEditionMode, validate = ui.validateModel;
            var updateSection = ui.updateFormSection;
            ui.updateTable = function () {
                self._applyMandatory();
                var result = update.apply(this, arguments);
                self._drawMandatory();
                refreshModelSearch(self);
                return result;
            };
            ui._switchEditionMode = function () {
                var result = mode.apply(this, arguments);
                self._applyMandatory();
                self._drawMandatory();
                refreshModelSearch(self);
                return result;
            };
            ui.validateModel = function () {
                return validate.apply(this, arguments) && self._validateSelectionMandatory();
            };
            if (typeof updateSection === "function") {
                // OOTB can replace one field DOM node without rebuilding the table.
                ui.updateFormSection = function () {
                    var result = updateSection.apply(this, arguments);
                    refreshModelSearch(self);
                    return result;
                };
            }
            this._sdxRestoreUI = function () {
                ui.updateTable = update;
                ui._switchEditionMode = mode;
                ui.validateModel = validate;
                if (typeof updateSection === "function") ui.updateFormSection = updateSection;
            };
        },

        _refreshModelSearch: function () {
            var controller = this, ui = this.editPropertiesUI, model = this.getModel();
            var line = this._sdxRules && !this._sdxPending && !this._sdxDisposed &&
                model && editable(ui) && modelSearchLine(ui, model);
            var target = line && line.getContent().querySelector(".formValue");
            var manager = line && line._form && line._form.tweakerManager;
            var state = this._sdxModelSearch, context = this._securityContext();
            if (state && state.target === target && state.model === model && state.context === context) return;
            removeModelSearch(this);
            if (!target || !manager || typeof manager._modelChangeValue !== "function" ||
                    (model.isMergedModel() && typeof manager._updateValue !== "function")) return;

            var id = model.get("objectId"), tenant = model.getTenant();
            var button = target.ownerDocument.createElement("button");
            var icon = target.ownerDocument.createElement("span");
            var inputs = new Map(), originalDisplay = target.style.display;
            var chooser, observer, auto, host, native, nativeDisplay, request = 0, queryRevision = 0;
            var candidates = new Map(), synchronizing = false;
            button.type = "button";
            button.className = "sdxEccaDetailModelSearch";
            button.title = "대표모델 검색";
            button.setAttribute("aria-label", button.title);
            icon.className = "fonticon fonticon-search";
            icon.setAttribute("aria-hidden", "true");
            button.appendChild(icon);
            target.style.display = "flex";
            target.appendChild(button);

            function lockInputs() {
                Array.prototype.forEach.call(target.querySelectorAll("input, textarea"), function (input) {
                    if (host && host.contains(input)) return;
                    if (!inputs.has(input)) inputs.set(input, input.readOnly);
                    input.readOnly = true;
                });
            }
            function current() {
                var field = model.get(line._idAttr);
                return controller._sdxModelSearch === state && !controller._sdxDisposed && !controller._sdxPending &&
                    controller.getModel() === model && model.get("objectId") === id &&
                    controller._securityContext() === context && model.getTenant() === tenant &&
                    editable(ui) && field && field.get("visible") !== false && !field.get("readOnly");
            }
            function stale(number) { return number !== request || !current(); }
            function fail(error, number) {
                if (!stale(number)) controller._setError(error && error.message || "대표모델 검색에 실패했습니다.", "error");
            }
            function updateModelField(field, nextValue) {
                if (model.isMergedModel()) {
                    var values = Object.fromEntries(model.getMergedModelIds().map(function (id) {
                        return [id, nextValue];
                    }));
                    manager._updateValue(model, field, values, values);
                } else if (field.get("valueDB") !== nextValue || field.get("value") !== nextValue) {
                    manager._modelChangeValue(model, field, nextValue, nextValue);
                }
            }
            function fillRepresentativeFields(attributes) {
                if (!attributes) return;
                var fields = Object.values(model.getAllAttributes());
                Object.keys(REPRESENTATIVE_FIELDS).forEach(function (source) {
                    var nextValue = attributes[source];
                    if (Array.isArray(nextValue) && nextValue.length === 1) nextValue = nextValue[0];
                    if (typeof nextValue !== "string") return;
                    var name = REPRESENTATIVE_FIELDS[source];
                    var field = fields.find(function (field) {
                        return field && typeof field.get === "function" && field.get("visible") === true &&
                            (field.get("name") === name || field.get("name") === name + "CCMAttr");
                    });
                    // readOnly keeps manual editing off. The chooser supplies the derived value.
                    if (field && !field.get("disable")) updateModelField(field, nextValue);
                });
            }
            function accept(selected, service, onSelected) {
                if (!selected || selected.type !== MODEL_TYPE) return;
                var number = ++request;
                function expired() { return stale(number); }
                service.readAttributes({id: selected.id, tenant: tenant,
                    securityContext: context, isCancelled: expired}).then(function (details) {
                    if (expired() || !details) return;
                    var partNumber = details.partNumber;
                    if (!partNumber) throw new Error("선택한 모델의 EnterpriseExtension.V_PartNumber 값이 없습니다.");
                    fillRepresentativeFields(details.attributes);
                    updateModelField(model.get(line._idAttr), partNumber);
                    ui._ManageValidButton();
                    if (onSelected && !expired()) onSelected(selected, partNumber);
                }).catch(function (error) { fail(error, number); });
            }
            var servicePromise;
            function modelService() {
                if (!servicePromise) servicePromise = loadModelService().catch(function (error) {
                    servicePromise = null;
                    throw error;
                });
                return servicePromise;
            }
            var showSelection;
            function open() {
                if (!current()) return;
                var number = ++request;
                Promise.all([loadModelChooser(), modelService()]).then(function (modules) {
                    if (stale(number)) return;
                    if (!chooser) {
                        chooser = Object.create(modules[0]);
                        chooser.initialize();
                    }
                    var service = modules[1];
                    chooser.launchSearch({title: button.title, allowedTypes: MODEL_TYPE,
                        criteria: "", multiSel: false, defaultMode: false, default_with_precond: true,
                        in_apps_callback: function (objects) {
                            if (!stale(number) && objects && objects.length === 1) {
                                accept(service.normalize(objects[0]), service, showSelection);
                            }
                        }});
                }).catch(function (error) { fail(error, number); });
            }
            function onInput(event) {
                if (!current() || synchronizing || typeof event.target.value !== "string") return;
                var text = event.target.value;
                request++;
                queryRevision++;
                candidates.clear();
                synchronizing = true;
                try { auto.selectedItems = undefined; }
                finally { synchronizing = false; }
                event.target.value = text;
            }
            function stopEnter(event) {
                if (event.key === "Enter" || event.keyCode === 13) event.stopPropagation();
            }
            function installAutocomplete() {
                require(["DS/WUXAutoComplete/AutoComplete", "DS/TreeModel/TreeDocument", "DS/TreeModel/TreeNodeModel"],
                    function (AutoComplete, Tree, Node) {
                        if (!current()) return;
                        function nodeFor(record, label) {
                            return new Node({label: label, value: record.id, name: record.name,
                                searchText: label + " " + record.name, grid: {name: record.name}});
                        }
                        function query(text) {
                            var tree = new Tree(), revision = ++queryRevision;
                            candidates.clear();
                            function expired() { return revision !== queryRevision || !current(); }
                            if (expired() || typeof text !== "string" || text.trim().length < 3) return Promise.resolve(tree);
                            return modelService().then(function (service) {
                                if (expired()) return null;
                                return service.search({query: text, tenant: tenant, securityContext: context, isCancelled: expired});
                            }).then(function (records) {
                                if (expired() || !records) return tree;
                                records.forEach(function (record) {
                                    if (record.type !== MODEL_TYPE) return;
                                    var node = nodeFor(record, record.title || record.name);
                                    candidates.set(node, record);
                                    tree.addRoot(node);
                                });
                                return tree;
                            }).catch(function (error) {
                                if (!expired()) controller._setError(error.message || "대표모델 검색에 실패했습니다.", "error");
                                return tree;
                            });
                        }

                        host = target.ownerDocument.createElement("div");
                        host.style.flex = "1";
                        host.style.minWidth = "0";
                        target.insertBefore(host, button);
                        auto = new AutoComplete({multiSearchMode: false, allowFreeInputFlag: false,
                            allowResetToUndefinedByUIFlag: true, keepSearchResultsFlag: false,
                            minLengthBeforeSearch: 3, typeDelayBeforeSearch: 300,
                            placeholder: value(model.get(line._idAttr).get("value")) || "대표모델 검색",
                            elementsTree: query, defaultFilterOptions: {property: "searchText", type: "contains"}});
                        auto.inject(host);
                        native = target.querySelector(".formTweakerContainer");
                        if (native) { nativeDisplay = native.style.display; native.style.display = "none"; }
                        showSelection = function (record, name) {
                            synchronizing = true;
                            try { auto.selectedItems = nodeFor(record, name); }
                            finally { synchronizing = false; }
                        };
                        auto.addEventListener("change", function () {
                            if (!current() || synchronizing) return;
                            var node = auto.selectedItems;
                            if (Array.isArray(node)) node = node.length === 1 ? node[0] : null;
                            var record = candidates.get(node);
                            if (!record) return;
                            var number = ++request;
                            modelService().then(function (service) {
                                if (!stale(number)) accept(record, service, showSelection);
                            }).catch(function (error) { fail(error, number); });
                        });
                        var content = auto.getContent();
                        content.addEventListener("input", onInput, true);
                        content.addEventListener("keydown", stopEnter, true);
                        content.addEventListener("keyup", stopEnter, true);
                    }, function () {
                        if (current()) controller._setError("대표모델 자동완성을 불러오지 못했습니다.", "error");
                    });
            }
            state = this._sdxModelSearch = {target: target, model: model, context: context, dispose: function () {
                if (observer) observer.disconnect();
                if (auto) auto.destroy();
                if (host && host.parentNode === target) target.removeChild(host);
                if (native) native.style.display = nativeDisplay;
                button.removeEventListener("click", open);
                if (button.parentNode === target) target.removeChild(button);
                inputs.forEach(function (previous, input) { input.readOnly = previous; });
                target.style.display = originalDisplay;
                if (chooser && chooser.socket) chooser.destroy();
            }};
            lockInputs();
            if (typeof MutationObserver !== "undefined") {
                observer = new MutationObserver(lockInputs);
                observer.observe(target, {childList: true, subtree: true});
            }
            button.addEventListener("click", open);
            installAutocomplete();
        },

        _validateSelectionMandatory: function () {
            var model = this.getModel(), rules = this._sdxRules;
            if (!rules || !model || !model.isMergedModel()) return true;
            var objects = model.getMergingModels();
            var missing = new Set();
            Object.values(model.getAllAttributes()).forEach(function (field) {
                if (!field || typeof field.get !== "function" ||
                        field.get("visible") === false || field.get("readOnly")) return;
                var rule = ruleFor(rules, field.get("name")), identifier = field.getIdentifier();
                if (!rule || !rule.mandatoryObjects || !rule.mandatoryObjects.some(function (id) {
                    var object = objects[id], item = object && object.get(identifier);
                    return !item || blank(item.get("valueDB"));
                })) return;
                missing.add(field.get("label") || field.get("name"));
            });
            if (!missing.size) return true;
            this._setError("필수 값을 입력해 주세요 (" + Array.from(missing).join(", ") + ").", "error");
            return false;
        },

        _applyMandatory: function () {
            var rules = this._sdxRules, model = this.getModel();
            if (!rules || !model) return;
            var edit = this.editPropertiesUI.editMode === true && !this.editPropertiesUI.isReadonly();
            var all = model.getAllAttributes();
            Object.keys(all).forEach(function (id) {
                var field = all[id];
                if (!field || typeof field.get !== "function") return;
                var rule = ruleFor(rules, field.get("name"));
                field.set("mandatory", !!(edit && rule && rule.mandatoryCheck &&
                    field.get("visible") !== false && !field.get("readOnly")));
            });
        },

        _drawMandatory: function () {
            var rules = this._sdxRules, ui = this.editPropertiesUI;
            if (!rules) return;
            var section = ui.getFormSection(), organizers = section && section.getOrganizers();
            var edit = ui.editMode === true && !ui.isReadonly();
            Object.keys(organizers || {}).forEach(function (key) {
                (organizers[key]._forms || []).forEach(function (form) {
                    (form.fields || []).forEach(function (line) {
                        var field = line._model.get(line._idAttr);
                        var rule = ruleFor(rules, field.get("name"));
                        var root = line.getContent(), label = root.querySelector(".attrLabel");
                        if (!label) return;
                        // MandatoryCheck만 Y일 때도 생기는 OOTB 아이콘을 숨겨 표시 규칙과 분리합니다.
                        Array.prototype.forEach.call(label.querySelectorAll(".mandIcon"), function (icon) {
                            icon.style.display = "none";
                        });
                        var icon = label.querySelector(".sdxEccaDetailMandatory");
                        if (!icon) {
                            icon = label.ownerDocument.createElement("span");
                            icon.className = "sdxEccaDetailMandatory mandIcon wux-ui-3ds wux-ui-3ds-new-create";
                            icon.style.color = "rgb(234,79,55)";
                            label.appendChild(icon);
                        }
                        icon.style.display = edit && rule && rule.mandatory &&
                            field.get("visible") !== false && !field.get("readOnly") ? "" : "none";
                    });
                });
            });
        },

        onSave: function () {
            if (!this._sdxPending) return this._parent.apply(this, arguments);
        },

        _commitModels: function (models) {
            if (this.options.sdxEccaDetail !== false) {
                try {
                    // OOTB BL과 검증이 끝난 모델에서 같은 업데이트 요청에 포함시킵니다.
                    models.forEach(syncRichTextFields);
                } catch (error) {
                    this._setError(error.message, "error");
                    return;
                }
            }
            return this._parent.apply(this, arguments);
        },

        _onCompleteCommit: function (response) {
            var model = this.getModel();
            var result = this._parent.apply(this, arguments);

            if (!model || this.getModel() !== model ||
                    !response || response.success === false || response.error || response.UXMessage ||
                    response.transactionid || (response.errors && response.errors.length) ||
                    !Array.isArray(response.results)) {
                return result;
            }

            var id = model.get("objectId");
            var saved = id && response.results.length > 0 &&
                response.results.every(function (item) {
                    return item.status >= 200 && item.status < 300 && item.body &&
                        !item.body.error && !(item.body.errors && item.body.errors.length);
                }) &&
                response.results.some(function (item) {
                    var physicalId = item.body.physicalid;
                    return physicalId === id || (physicalId && physicalId.value === id);
                });

            if (saved) {
                // 저장 응답에 누락된 속성도 기존 상세 조회 경로에서 최신 값을 읽습니다.
                this.onRefresh();
            }
            return result;
        },

        onAction: function () {
            if (!this._sdxPending) return this._parent.apply(this, arguments);
        },

        destroyComponent: function () {
            this._sdxDisposed = true;
            removeModelSearch(this);
            this._sdxRevision++;
            if (this._sdxRestoreUI) this._sdxRestoreUI();
            this._sdxRules = null;
            return this._parent.apply(this, arguments);
        }
    });
});

