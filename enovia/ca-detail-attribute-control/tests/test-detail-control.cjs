'use strict';
// node tests/test-detail-control.cjs /path/to/2026/EditPropWidget.js
// 공급사 원본은 커밋하지 않습니다. 실제 2026 모델 변환/검증/컨트롤러를 실행합니다.
const fs = require('node:fs'), vm = require('node:vm'), assert = require('node:assert/strict');
const path = require('node:path');
process.on('uncaughtException', error=>{console.error(error.stack);process.exitCode=1;});
const definitions = new Map();
const services = {getWidgetValue(){}, setWidgetValue(){}, getTenantID:()=> 'OnPremise'};
function clone(value) {
 if (Array.isArray(value)) return value.map(clone);
 if (!value || typeof value !== 'object') return value;
 return Object.fromEntries(Object.entries(value).map(([key, item]) => [key, clone(item)]));
}
const globals = {window:{top:{performance:{mark(){}}}}, UWA:{
 is:(v,t)=>t===undefined ? v!==undefined && v!==null : typeof v===t,
 clone
}, define(id,deps,factory){definitions.set(id,{deps:Array.from(deps),factory});},
 require(){}, console:{...console,debug(){}}, setTimeout};
vm.runInNewContext(fs.readFileSync(process.argv[2],'utf8'),globals);
function definition(name){return definitions.get('DS/EditPropWidget/'+name);}
function factory(name, dependencies){const d=definition(name);return d.factory(...d.deps.map(x=>dependencies[x]||{}));}
function Root(){}
Root.extend=function(methods){const Parent=this; function Child(){} Child.prototype=Object.create(Parent.prototype);
 for(const [key,fn] of Object.entries(methods)){
  Child.prototype[key]=typeof fn==='function'?function(...args){const old=this._parent;
   this._parent=Parent.prototype[key]||function(){};try{return fn.apply(this,args);}finally{this._parent=old;}}:fn;
 } Child.extend=Root.extend;return Child;
};
const Field=factory('models/EditPropAttributeModel',{});
const constants={FORCE_DEFAULT:0,FORCE_READWRITE:1,FORCE_READONLY:2,MODEL_DS_ATTR:'_DS_ATTR_',FACET_PROPERTIES:'properties'};
const nls={get:k=>k,replace:s=>s};
const util=factory('utils/EditPropUtils',{
 'DS/EditPropWidget/models/EditPropAttributeModel':Field,
 'DS/EditPropWidget/constants/EditPropConstants':constants,
 'DS/WidgetServices/WidgetServices':services,
 'i18n!DS/EditPropWidget/assets/nls/langEditProp':nls
});
const validator=factory('utils/AttributesUtils',{
 'UWA/Array':{isArray:Array.isArray},'DS/EditPropWidget/utils/EditPropUtils':util,
 'DS/WidgetServices/WidgetServices':services,'i18n!DS/EditPropWidget/assets/nls/langEditProp':nls
});
const saveRequests=factory('ajaxRequests/ServicesAjaxRequests',{});
const Parent=factory('facets/Properties/EditPropController',{
 'DS/EditPropWidget/facets/Common/FacetsBase':Root,
 'DS/EditPropWidget/models/EditPropModel':function(options){return makeModel(options.objectId);},
 'DS/EditPropWidget/utils/EditPropUtils':util,
 'DS/EditPropWidget/constants/EditPropConstants':constants,
 'DS/EditPropWidget/models/EditPropAttributeModel':Field,
 'DS/WidgetServices/WidgetServices':services,
 'DS/ENOCollabToolsUI/tracker/ENOCollabTracker':{
  createValidationEventFromEvent(){},checkAndTrackPageEvent(){}
 },
 'i18n!DS/EditPropWidget/assets/nls/langEditProp':nls
});
const modelLookups=[], modelChoosers=[], autocompletes=[];
class SearchTree {
 constructor(){this.roots=[];}
 addRoot(node){this.roots.push(node);}
}
class SearchNode {
 constructor(options){this.options=options;}
}
class AutoComplete {
 constructor(options){this.options=options;this.content=element('input');this.events=new Map();autocompletes.push(this);}
 inject(host){host.appendChild(this.content);}
 getContent(){return this.content;}
 addEventListener(name,callback){this.events.set(name,callback);}
 get selectedItems(){return this.selected;}
 set selectedItems(node){this.selected=node;this.content.value=node?.options.label||'';this.events.get('change')?.();}
 destroy(){this.destroyed=true;}
}
const SearchUtil={
 initialize(){this.socket={};},
 launchSearch(options){modelChoosers.push(options);},
 destroy(){this.socket=null;}
};
const modelService={
 normalize:object=>object,
 search:scope=>Promise.resolve([{id:'AUTO-ID',type:'sdxMTopAssy',name:scope.query,title:'자동완성 후보'}]),
 readAttributes:scope=>new Promise(resolve=>modelLookups.push({scope,resolve}))
};
let changeActionInfo = () => Promise.resolve({data:[{type:'sdxECChangeAction',current:'ECR_CREATE',policy:'sdxECR'}]});
let readIndividualAttributes = () => { throw Error('unexpected individual attributes lookup'); };
let read, requests=[], requestScopes=[], saved=0, destroyed=0;
// 실제 OOTB onSave에서 검증 후 commit에 도달하는지 검사합니다.
let Custom;
const searchRenderErrors=[];
const richTextDocument = {
 createElement(tag) {
  assert.equal(tag, 'template');
  return {
   content:{childNodes:[]},
   set innerHTML(html) {
    const text = html.match(/^<p>([^<]*)<\/p>$/)?.[1];
    assert.notEqual(text, undefined, 'test fixture expects a single paragraph');
    this.content.childNodes = [{nodeType:1, tagName:'P', childNodes:[{nodeType:3, nodeValue:text}]}];
   }
  };
 }
};
vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../webapps/sdxENOChgGovernanceUX/custom/services/sdxECCADetailService.js'),'utf8'),{
 document:richTextDocument,
 define(id,deps,fn){Custom=fn((ids,done)=>{
  if(ids[0].endsWith('/ENOXSearchUIController'))done();
  else if(ids[0].endsWith('/ObjectOpenSearchUtil'))done(SearchUtil);
  else if(ids[0].endsWith('/sdxECCAModelSearchService'))done(modelService);
  else if(ids[0].endsWith('/AutoComplete'))done(AutoComplete,SearchTree,SearchNode);
  else if(ids[0].endsWith('/ChgDataService'))done({getChangeActionInfo:changeActionInfo});
  else if(ids[0].endsWith('/EditPropAjaxRequests'))done({getListOfAttributes:readIndividualAttributes});
  else if(ids[0].endsWith('/sdxECCADataService'))done({});
  else done({read:r=>{requests.push(r.state);requestScopes.push(r);return read(r);}});
 },{clone},Parent,Field);}, console:{...console,error:(...args)=>searchRenderErrors.push(args)}
});
function makeModel(id='A'){
 const attrs={objectId:id,tenant:'OnPremise'};let changed={};
 return {get:k=>attrs[k],set(k,v){
  if(typeof k==='object')Object.assign(attrs,k);
  else {
   attrs[k]=v;
   if(v instanceof Field && v.hasChanged()) changed[k]=v;
   else delete changed[k];
  }
 },
  getAllAttributes:()=>attrs,values:()=>Object.values(attrs),getTenant:()=>attrs.tenant,
  getChangedValues:()=>changed,setChangedValues:v=>{changed=v;},clearChangedValue:()=>{changed={};},
  isMergedModel:()=>false,addEvent(){},getOptions:()=>({objectId:id}),destroy(){},
  resetAllErrors(){},getAttributeFromField(){},saveInitialValues(){}};
}
function label(){const icons=[];const result={icons,ownerDocument:{createElement:()=>({style:{}})},
 querySelectorAll:selector=>icons.filter(i=>selector==='.mandIcon'&&i.className.includes('mandIcon')),
 querySelector:selector=>icons.find(i=>selector==='.sdxEccaDetailMandatory'&&i.className.includes('sdxEccaDetailMandatory')),
 appendChild:icon=>icons.push(icon)};return result;}
function element(tag){
 const listeners=new Map();
 return {tag,style:{},children:[],parentNode:null,readOnly:false,ownerDocument:{createElement:element},
  setAttribute(){},addEventListener(name,fn){listeners.set(name,fn);},removeEventListener(name){listeners.delete(name);},
  click(){listeners.get('click')?.();},fire(name,event){listeners.get(name)?.(event);},
  appendChild(child){this.children.push(child);child.parentNode=this;},
  insertBefore(child,anchor){this.children.splice(this.children.indexOf(anchor),0,child);child.parentNode=this;},
  removeChild(child){this.children.splice(this.children.indexOf(child),1);child.parentNode=null;},
  querySelector(){return null;},contains(child){return this.children.includes(child);},
  querySelectorAll(){return this.children.filter(child=>child.tag==='input');}
 };
}
let tweakerManager;
function controller({enabled=true,types=['sdxECChangeAction']}={}){
 const c=Object.create(Custom.prototype);c.model=makeModel();c.context='ctx';c._sdxRevision=1;
 c._sdxDisposed=false;c._sdxPending=false;c._sdxRules=null;c.notifs=[];c.builds=0;
 c.options={sdxEccaDetail:enabled,sdxEccaDetailTypes:types,context:{getSecurityContext:()=>({SecurityContext:c.context})}};
 c.getModel=id=>c.model&&(!id||id===c.model.get('objectId'))?c.model:null;c.setModel=m=>{c.model=m;};
 c.hideLoader=c.showLoader=c.updateReadWriteAccess=c.switchSaveButton=c.trackPropInitUXEvent=c.showUXnotifs=()=>{};
 c._setError=m=>c.notifs.push(m);c.getTabId=()=> 'properties';c.isReadOnly=()=>false;
 c.isUIReadonly=c.isReadOnly;
 c._cancelPreviewUrlHandle=()=>{};c.getOccurrence=()=>({getAllModels:()=>c.model?[c.model]:[],getModel:()=>c.model});
 let organizers={};
 c.editPropertiesUI={editMode:false,isReadOnly:false,elements:{},
  _ManageValidButton(){},setAccordionProperties(){},isReadonly(){return this.isReadOnly;},
  switchComponentMode(v){this.isReadOnly=v;},setOption(){},setError(msg){c.notifs.push(msg);},
  updateTable(){c.builds++;const fields=[];for(const f of c.model.values()){
   if(!(f instanceof Field)||f.isTransient)continue;const l=label();
   if(f.mandatory)l.appendChild({className:'mandIcon',style:{}});
   const target=element('div');target.appendChild(element('input'));
   fields.push({_model:c.model,_idAttr:f.getIdentifier(),_form:{tweakerManager},target,
    getContent:()=>({querySelector:selector=>selector==='.formValue'?target:l}),label:l});
  }organizers={default:{_forms:[{fields}]}};},
  initData(models){if(!models.length){organizers={};return;}this.updateTable();},
  getFormSection:()=>({getOrganizers:()=>organizers}),
  updateFormSection(_, model) {
   const fields = organizers.default._forms[0].fields;
   const index = fields.findIndex(line => model.get(line._idAttr).get('name') === 'sdxECModel');
   const previous = fields[index], target = element('div');
   target.appendChild(element('input'));
   fields.splice(index, 0, {...previous, target,
    getContent:()=>({querySelector:selector=>selector==='.formValue'?target:previous.label})});
   return target;
  },
  _switchEditionMode(){if(!this.isReadOnly)this.editMode=!this.editMode;return true;},
  validateModel:()=>!validator.validateModels([c.model]),
  saveIsNeeded:()=>true
 };
 c._installDetailUI();
 c._commitModels=()=>saved++;c.runBLForUI=()=>Promise.resolve(false);
 c._raiseEvent=()=>{};c._cancelCommitHandle=c._cancelListRequest=()=>{};
 c.clearAllDatas=()=>{destroyed++;};
 return c;
}
function row(type='sdxECChangeAction',state='ECR_CREATE',id='A'){
 const attr=(name,extra={})=>({name,nls:name,path:name,selectable:name,type:'string',value:'',valueDB:'',readOnly:false,UIPosition:1,...extra});
 return {success:true,results:[{physicalID:id,type,current:state,preview_url:'preview',modifyAccess:true,
  data:[attr('Both'),attr('Icon'),attr('Check'),attr('Optional'),attr('Denied',{readOnly:true}),
   attr('Hidden'),attr('Unknown'),attr('NativeHidden',{visible:false}),attr('PlanCCMAttr')],
  basicData:[attr('Basic')],groupData:[attr('Group',{group:'Ext'})]}]};
}
function rules(){return new Map([
 ['Both',{order:10,read:true,edit:true,mandatory:true,mandatoryCheck:true}],
 ['Icon',{order:20,read:true,edit:true,mandatory:true,mandatoryCheck:false}],
 ['Check',{order:30,read:true,edit:true,mandatory:false,mandatoryCheck:true}],
 ['Optional',{order:40,read:true,edit:true,mandatory:false,mandatoryCheck:false}],
 ['Denied',{order:50,read:true,edit:true,mandatory:true,mandatoryCheck:true}],
 ['Hidden',{order:60,read:false,edit:true,mandatory:true,mandatoryCheck:true}],
 ['NativeHidden',{order:70,read:true,edit:true,mandatory:true,mandatoryCheck:true}],
 ['Plan',{order:80,read:true,edit:true,mandatory:false,mandatoryCheck:false}],
 ['Basic',{order:90,read:true,edit:true,mandatory:false,mandatoryCheck:false}],
 ['Group',{order:100,read:true,edit:false,mandatory:false,mandatoryCheck:false}]
]);}
const find=(c,name)=>c.model.values().find(f=>f instanceof Field&&f.name===name);
async function load(c,response=row()){return c._onCompleteLoadModel(response);}
async function flush(){await new Promise(setImmediate);}
(async()=>{
 globals.UWA.Class=Root;
 tweakerManager=factory('facets/Properties/TweakerManager',{'UWA/Core':{clone:field=>({...field})},'UWA/Class':Root,
  'DS/WidgetServicesUI/helpers/Constants':{TYPES:new Proxy({},{get:(_,key)=>key})},
  'DS/EditPropWidget/models/EditPropAttributeModel':Field,'i18n!DS/EditPropWidget/assets/nls/langEditProp':nls}).prototype;
 const hook=fs.readFileSync(path.join(__dirname,'../webapps/ENOChgGovernanceUX/ENOChgGovernanceUX.js'),'utf8');
 const d0=hook.slice(hook.indexOf('/* [D0 삽입 후 생성자 전체'));
 const ctor=d0.slice(d0.indexOf('function r()'),d0.indexOf('\n*/'));
 for(const enabled of [false,true]){
  let received;const original={facets:['properties'],context:{},readOnly:false};
  vm.runInNewContext(ctor+';new r();',{
   widget:{getValue:()=>enabled},o:{getpropOptions:()=>original},i:{FACET_PROPERTIES:'properties'},
   t:function(options){received=options;}
  });
  if(enabled){assert.equal(received.facets[0].id,'properties');assert.equal(received.facets[0].options.sdxEccaDetail,true);}
  else {assert.equal(received,original);assert.deepEqual(received.facets,['properties']);}
 }
 // 실제 2026 OOTB가 인스턴스별 facet require 옵션을 처리하는지 확인합니다.
 const Main=factory('controllers/EditPropMainController',{'UWA/Class':Root});
 const mapping={properties:{require:'original',facet:{name:'properties'}}};
 const selected=Main.prototype._getFacet(mapping,{id:'properties',require:'custom',options:{sdxEccaDetail:true}});
 assert.equal(selected.require,'custom');assert.equal(selected.options.sdxEccaDetail,true);
 const otherMapping={properties:{require:'original'}};
 assert.equal(Main.prototype._getFacet(otherMapping,'properties').require,'original');

 read=()=>Promise.resolve(rules());requests=[];
 const firstOpen=controller();firstOpen.model=null;
 delete firstOpen.options.sdxEccaDetail;
 let finishInitialRules;
 read=()=>new Promise(resolve=>{finishInitialRules=resolve;});
 const firstOpenPending=load(firstOpen);await flush();
 assert.deepEqual(requests,['ECR_CREATE'],'첫 진입에서 native 모델 생성 후 제어 API를 호출');
 assert.equal(find(firstOpen,'Both').visible,false,'첫 규칙 응답 전에는 제어 필드를 노출하지 않음');
 finishInitialRules(rules());await firstOpenPending;
 assert.equal(find(firstOpen,'Both').visible,true);
 assert.equal(find(firstOpen,'Hidden').visible,false);
 read=()=>Promise.resolve(rules());
 requests=[];
 const c=controller(),input=row(),before=JSON.stringify(input);
 await load(c,input);assert.deepEqual(requests,['ECR_CREATE']);
 assert.equal(JSON.stringify(input),before,'원래 응답을 변경하지 않음');
 assert.equal(find(c,'Both').visible,true);assert.equal(find(c,'Hidden').visible,false);
 assert.equal(find(c,'Unknown').visible,false);assert.equal(find(c,'NativeHidden').visible,false);
 assert.equal(find(c,'Denied').readOnly,true);assert.equal(find(c,'Group').readOnly,true);
 assert.equal(find(c,'Basic').readOnly,false);assert.equal(find(c,'PlanCCMAttr').visible,true);
 assert.equal(validator.validateModels([c.model]),null,'조회 모드에서는 초기 필수 오류 없음');
 assert.equal(Object.keys(c.model.getChangedValues()).length,0,'UI 규칙으로 값 변경을 만들지 않음');
 const ordering=controller(),orderingResponse=row(),orderingRules=rules();
 orderingResponse.results[0].extensions={CustomExt:{deploymentExtension:true}};
 orderingResponse.results[0].data.push(
  {name:'ExtendedFirst',nls:'ExtendedFirst',path:'ExtendedFirst',type:'string',value:'a',readOnly:false,
   extension:'CustomExt',UIPosition:9},
  {name:'BasicSecond',nls:'BasicSecond',path:'BasicSecond',type:'string',value:'b',readOnly:false,UIPosition:1});
 orderingRules.set('ExtendedFirst',{read:true,edit:true,order:2});
 orderingRules.set('BasicSecond',{read:true,edit:true,order:10});
 read=()=>Promise.resolve(orderingRules);
 await load(ordering,orderingResponse);
 const first=find(ordering,'ExtendedFirst'),second=find(ordering,'BasicSecond');
 const Form=factory('form/Form',{'DS/EditPropWidget/models/CommonAbstract':Root,
  'DS/EditPropWidget/models/EditPropAttributeModel':Field,
  'DS/WidgetServices/WidgetServices':{compareValue:(a,b)=>b.localeCompare(a,undefined,{numeric:true,sensitivity:'base'})}});
 const nativeOrder=[];
 Form.prototype.setModel.call({clear(){},_addLine(model,field){nativeOrder.push(field.get('name'));}},
  ordering.model,{attrs:[second,first]});
 assert.deepEqual(nativeOrder,['ExtendedFirst','BasicSecond'],'native form order follows numeric rule across base and extension');
 assert.equal(first.get('extension'),'CustomExt','기존 확장 속성 구획을 유지');
 read=()=>Promise.resolve(rules());
 c.editPropertiesUI._switchEditionMode();
 assert.equal(find(c,'Both').mandatory,true);assert.equal(find(c,'Icon').mandatory,false);
 assert.equal(find(c,'Check').mandatory,true);assert.equal(find(c,'Optional').mandatory,false);
 assert.equal(find(c,'Denied').mandatory,false);assert.equal(find(c,'Hidden').mandatory,false);
 const lines=c.editPropertiesUI.getFormSection().getOrganizers().default._forms[0].fields;
 const iconVisible=name=>lines.find(l=>l._model.get(l._idAttr).name===name).label.icons.filter(i=>i.style.display!=='none').length;
 assert.equal(iconVisible('Both'),1);assert.equal(iconVisible('Icon'),1);assert.equal(iconVisible('Check'),0);
 assert.equal(iconVisible('Denied'),0);
 assert.ok(validator.validateModels([c.model]).length,'실제 2026 OOTB 필수 검증');
 await c.onSave();await flush();assert.equal(saved,0,'필수 빈값 저장 불가');
 for(const name of ['Both','Check']){find(c,name).set('value','ok');find(c,name).set('valueDB','ok');}
 assert.equal(validator.validateModels([c.model]),null);
 await c.onSave();await flush();assert.equal(saved,1,'입력 후 OOTB 저장 경로 사용');
 c.editPropertiesUI._switchEditionMode();assert.equal(find(c,'Both').mandatory,false);assert.equal(iconVisible('Both'),0);

 const nativeCommit = Parent.prototype._commitModels;
 let payload;
 Parent.prototype._commitModels = ([model]) => {
  payload = Object.fromEntries(saveRequests._createJSONModifiedAttribute(model).requests.flatMap(request =>
   request.body.map(operation => [operation.path, operation.value])));
 };
 try {
  for (const policy of ['sdxECR', 'sdxECO']) {
   const detail = controller(), response = row('sdxECChangeAction', policy.slice(-3) + '_CREATE');
   response.results[0].policy = policy;
   const detailRules = rules();
   detailRules.get('Both').mandatoryCheck = false;
   detailRules.get('Check').mandatoryCheck = false;
   for (const suffix of ['Plan', 'Reason', 'Condition']) {
    const source = 'sdxEC' + suffix;
    const attribute = (name, value) => ({name, nls:name, selectable:name, select:name,
     type:'string', value, readOnly:false, UIPosition:1});
    response.results[0].data.push(attribute(source, '<p>old</p>'),
     attribute(source + 'Text', suffix === 'Condition' ? '' : 'old'));
    detailRules.set(source, {read:true, edit:true, order:100});
   }
   read = () => Promise.resolve(detailRules);
   await load(detail, response);
   assert.equal(find(detail, 'sdxECPlanText').visible, false);
   detail._commitModels = Custom.prototype._commitModels;
   const edit = (name, value) => tweakerManager._modelChangeValue(detail.model, find(detail, name), value, value);
   edit('sdxECPlan', '<p>new plan</p>');
   edit('sdxECReason', '<p></p>');
   edit('Optional', 'changed');
   await detail.onSave();await flush();
   assert.deepEqual(payload, {Optional:'changed', sdxECPlan:'<p>new plan</p>',
    sdxECPlanText:'new plan', sdxECReason:'<p></p>', sdxECReasonText:''});
   edit('sdxECPlan', '<p>old</p>');
   edit('sdxECReason', '<p>old</p>');
   await detail.onSave();await flush();
   assert.deepEqual(payload, {Optional:'changed'}, '원본을 되돌려 재시도하면 파생 값도 제외합니다.');
   edit('sdxECCondition', '<p>new condition</p>');
   await detail.onSave();await flush();
   assert.deepEqual(payload, {Optional:'changed', sdxECCondition:'<p>new condition</p>',
    sdxECConditionText:'new condition'});
   detail.model.set(find(detail, 'sdxECPlanText').getIdentifier(), undefined);
   edit('sdxECPlan', '<p>new plan</p>');
   payload = undefined;
   await detail.onSave();await flush();
   assert.equal(payload, undefined, 'Text 속성이 누락되면 HTML만 저장하지 않습니다.');
   assert.match(detail.notifs.at(-1), /sdxECPlanText/);
  }
 } finally {
  Parent.prototype._commitModels = nativeCommit;
  read = () => Promise.resolve(rules());
 }

 const refreshed=controller();
 await load(refreshed);
 refreshed.editPropertiesUI._switchEditionMode();
 delete refreshed._sdxRules;
 const updated=row();
 const updatedField=updated.results[0].data.find(f=>f.name==='Optional');
 updatedField.value=updatedField.valueDB='saved';
 let refreshes=0, refresh;
 refreshed.onRefresh=()=>{refreshes++;refresh=load(refreshed,updated);};
 const commit=(id,status=200)=>({results:[{status,body:{physicalid:{value:id}}}]});
 refreshed._onCompleteCommit(commit('A',403));
 refreshed._onCompleteCommit(commit('B'));
 assert.equal(refreshes,0,'실패하거나 다른 객체의 저장 응답이면 재조회하지 않음');
 refreshed._onCompleteCommit(commit('A'));
 assert.equal(refreshes,1,'속성 제어 규칙 없이도 현재 CA 저장 성공 시 서버에서 재조회');
 await refresh;
 refreshed.editPropertiesUI._switchEditionMode();
 assert.equal(refreshed.editPropertiesUI.editMode,false);
 assert.equal(find(refreshed,'Optional').value,'saved','같은 CA의 조회 모드에서 저장값을 표시');

 requests=[];read=r=>Promise.resolve(r.state==='ECR_CREATE'?new Map():rules());
 const fallback=controller();await load(fallback);assert.deepEqual(requests,['ECR_CREATE','CREATE']);
 assert.equal(fallback._sdxRuleState,'CREATE');
 requests=[];read=()=>Promise.resolve(rules());
 const noState=row(),unknownState=controller();delete noState.results[0].current;
 const originalInfo=changeActionInfo;
 changeActionInfo=()=>Promise.resolve({data:[{type:'sdxECChangeAction',policy:'sdxECR'}]});
 await load(unknownState,noState);
 assert.deepEqual(requests,[],'실제 Policy 상태가 없으면 초기 상태로 가정하지 않음');
 assert.equal(unknownState._sdxPending,true);assert.match(unknownState.notifs[0],/Policy/);
 changeActionInfo=originalInfo;
 const stateField=row();delete stateField.results[0].current;
 stateField.results[0].basicData.push({name:'current',value:'작성',valueDB:'ECR_CREATE',type:'string',readOnly:true});
 await load(controller(),stateField);assert.deepEqual(requests,['ECR_CREATE'],'NLS 표시값이 아닌 DB 상태명 사용');
 requests=[];
 const localized=row();delete localized.results[0].type;delete localized.results[0].current;
 localized.results[0].basicData.push({name:'type',value:['EC']},{name:'current',value:['작성']});
 await load(controller(),localized);
 assert.deepEqual(requests,['ECR_CREATE'],'표시값만 있으면 CA 객체에서 실제 타입·상태를 조회');
 requests=[];
 const resolveDefault=changeActionInfo;
 changeActionInfo=()=>Promise.resolve({data:[{type:'Change Action',current:'Prepare'}]});
 const unrelated=controller();
 await load(unrelated,localized);
 assert.deepEqual(requests,[],'실제 타입이 다르면 제어 bus를 조회하지 않음');
 assert.equal(unrelated._sdxPending,false);
 changeActionInfo=resolveDefault;
 requestScopes=[];
 changeActionInfo=()=>Promise.resolve({data:[{type:'sdxECChangeAction',policy:'sdxECO'}]});
 const scoped=row();scoped.results[0].type={value:['EC']};
 scoped.results[0].data.push({name:'sdxECOrganization',type:'string',value:'NW',valueDB:'NW'});
 const scopedController=controller();
 await load(scopedController,scoped);
 assert.equal(scopedController._sdxPending,false,'타입 조회 결과에 상태가 없어도 기존 실제 상태를 사용');
 assert.equal(requestScopes.at(-1).state,'ECR_CREATE');
 assert.equal(requestScopes.at(-1).policy,'sdxECO');
 assert.equal(requestScopes.at(-1).organizationCode,'NW');
 changeActionInfo=()=>Promise.reject(Error('metadata failed'));
 const legacyController=controller();await load(legacyController);
 assert.equal(legacyController._sdxPending,false,'타입과 상태가 확인된 경우 기존 상태 조회 사용');
 assert.equal(requestScopes.at(-1).policy,undefined);
 changeActionInfo=resolveDefault;
 const failedSearchRender=controller();
 failedSearchRender._refreshModelSearch=()=>{throw Error('search renderer failed');};
 await load(failedSearchRender);
 assert.equal(failedSearchRender._sdxPending,false,'대표모델 UI 오류가 상세 패널을 비우지 않음');
 assert.equal(find(failedSearchRender,'Both').visible,true);
 assert.ok(searchRenderErrors.some(args=>args[1].message==='search renderer failed'));
 const locked=controller(),lockedResponse=row();lockedResponse.results[0].modifyAccess=false;
 await load(locked,lockedResponse);locked.editPropertiesUI._switchEditionMode();
 assert.equal(locked.editPropertiesUI.isReadonly(),true);assert.equal(find(locked,'Both').mandatory,false);
 const searchController=controller(), searchRow=row(), searchRules=rules();
 searchRow.results[0].data.filter(field => ['Both','Check'].includes(field.name))
  .forEach(field => { field.value = field.valueDB = 'existing'; });
 searchRow.results[0].data.push({name:'sdxECModel',nls:'대표모델',path:'sdxECModel',type:'string',
  value:'CURRENT',valueDB:'CURRENT',readOnly:false,UIPosition:1});
 searchRules.set('sdxECModel',{read:true,edit:true,order:1});
 const representativeFields = {
  sdxECModelStep:'DEVELOPMENT',
  sdxECModelCategoryCCMAttr:'CATEGORY',
  sdxECModelProduct:'PRODUCT',
  sdxECModelProjectName:'PROJECT',
  sdxECModelProjectCode:'CODE'
 };
 Object.keys(representativeFields).forEach(name => {
  searchRow.results[0].data.push({name,nls:name,path:name,type:'string',value:'previous',
   valueDB:'previous',readOnly:name==='sdxModelProjectCode',UIPosition:2});
  searchRules.set(name.replace(/CCMAttr$/, ''),{read:true,edit:name==='sdxModelProjectCode',order:2});
 });
 read=()=>Promise.resolve(searchRules);
 await load(searchController,searchRow);
 function modelInput(c){
  return c.editPropertiesUI.getFormSection().getOrganizers().default._forms[0].fields
   .find(line=>line._model.get(line._idAttr).get('name')==='sdxECModel').target;
 }
 const target=modelInput(searchController);
 assert.equal(target.children.length,1,'조회 모드에는 버튼이 없음');
 searchController.editPropertiesUI._sharedOptions={editMode:false};
 searchController.editPropertiesUI._switchEditionMode();
 assert.equal(searchController.editPropertiesUI._sharedOptions.editMode,false,'R2026x 원본에서는 공유 옵션 값이 고정될 수 있음');
 const button=target.children.find(child=>child.tag==='button');
 assert.equal(button.className,'sdxEccaDetailModelSearch');
 assert.equal(target.children[0].readOnly,true);
 assert.equal(find(searchController,'sdxECModel').get('valueDB'),'CURRENT');
 button.click();await flush();
 assert.equal(modelChoosers[0].allowedTypes,'sdxMTopAssy');
 modelChoosers[0].in_apps_callback([{type:'Change Action',id:'wrong'}]);
 assert.equal(modelLookups.length,0);
 modelChoosers[0].in_apps_callback([{type:'sdxMTopAssy',id:'PID'}]);
 assert.equal(modelLookups[0].scope.securityContext,'ctx');
 modelLookups[0].resolve({name:'BUS-SELECTED',partNumber:'SELECTED',attributes:{
  'sdxMbomReferenceExt.sdxMPartPlantOrigin':['DEVELOPMENT'],
  'sdxMbomReferenceExt.sdxMPartSpec':'CATEGORY',
  'sdxMbomReferenceExt.sdxMTempPartNo':'PRODUCT',
  'sdxMbomReferenceExt.sdxMRealPartNo':'PROJECT',
  'sdxMbomReferenceExt.sdxMPartReleaseAdmin':'CODE'
 }});await flush();
 assert.equal(find(searchController,'sdxECModel').get('valueDB'),'SELECTED',searchController.notifs.join(' | '));
 assert.equal(find(searchController,'sdxECModel').hasChanged(),true,'네이티브 변경 모델에 반영');
 Object.entries(representativeFields).forEach(([name, expected]) => {
  const field = find(searchController,name);
  assert.equal(field.get('visible'),true,name+' 표시');
  assert.equal(field.get('readOnly'),true,name+' 직접 입력 제한 유지');
  assert.equal(field.get('valueDB'),expected,name);
  assert.equal(field.hasChanged(),true,name+' 저장 대상');
 });
 let representativeSave;
 searchController._commitModels = ([model]) => {
  representativeSave = saveRequests._createJSONModifiedAttribute(model);
 };
 searchController.onSave();await flush();
 const savedModelValues = Object.fromEntries(representativeSave.requests.flatMap(request =>
  request.body.map(operation => [operation.path,operation.value])));
 assert.deepEqual(savedModelValues,{...representativeFields,sdxECModel:'SELECTED'});
 const auto=autocompletes[0], autoInput=auto.getContent();
 assert.equal(auto.options.allowFreeInputFlag,false);
 assert.equal((await auto.options.elementsTree('ab')).roots.length,0);
 autoInput.value='MODEL';autoInput.fire('input',{target:autoInput});
 assert.equal(autoInput.value,'MODEL','자동완성 검색어는 타이핑 중에 유지');
 assert.equal(find(searchController,'sdxECModel').get('valueDB'),'SELECTED');
 auto.selectedItems=new SearchNode({label:'free form'});
 assert.equal(modelLookups.length,1,'검색에서 확정하지 않은 값은 무시');
 const candidates=await auto.options.elementsTree('MODEL');
 auto.selectedItems=candidates.roots[0];await flush();
 assert.equal(modelLookups[1].scope.id,'AUTO-ID');
 modelLookups[1].resolve({name:'BUS-AUTOCOMPLETE',partNumber:'AUTOCOMPLETE',attributes:{
  'sdxMbomReferenceExt.sdxMPartPlantOrigin':'REVISED',
  'sdxMbomReferenceExt.sdxMTempPartNo':'NEW_PRODUCT'
 }});await flush();
 assert.equal(find(searchController,'sdxECModel').get('valueDB'),'AUTOCOMPLETE');
 assert.equal(find(searchController,'sdxECModelStep').get('valueDB'),'REVISED');
 assert.equal(find(searchController,'sdxECModelProduct').get('valueDB'),'NEW_PRODUCT');
 assert.equal(find(searchController,'sdxECModelCategoryCCMAttr').get('valueDB'),'CATEGORY');
 assert.equal(auto.selectedItems.options.label,'AUTOCOMPLETE');
 button.click();await flush();modelChoosers[1].in_apps_callback([{type:'sdxMTopAssy',id:'LATE'}]);
 searchController.editPropertiesUI._sharedOptions.editMode=false;
 searchController.editPropertiesUI._switchEditionMode();
 modelLookups[2].resolve({name:'BUS-LATE',partNumber:'LATE'});await flush();
 assert.equal(find(searchController,'sdxECModel').get('valueDB'),'AUTOCOMPLETE');
 assert.equal(target.children.length,1);assert.equal(target.children[0].readOnly,false);
 assert.equal(auto.destroyed,true);
 searchController.editPropertiesUI._switchEditionMode();
 assert.ok(target.children.some(child=>child.className==='sdxEccaDetailModelSearch'));
 const rebuilt = searchController.editPropertiesUI.updateFormSection({},searchController.model);
 assert.notEqual(rebuilt,target);
 assert.equal(target.children.length,1,'교체된 행에서 검색 UI 정리');
 assert.equal(rebuilt.children.filter(child=>child.className==='sdxEccaDetailModelSearch').length,1,
  '부분 갱신으로 교체된 대표모델 행에 돋보기 재연결');
 rebuilt.children.find(child=>child.tag==='button').click();await flush();
 modelChoosers.at(-1).in_apps_callback([{type:'sdxMTopAssy',id:'NO-PART-NUMBER'}]);
 modelLookups.at(-1).resolve({name:'BUS-ONLY',partNumber:'',attributes:{
  'sdxMbomReferenceExt.sdxMPartPlantOrigin':'UNRELATED'
 }});await flush();
 assert.match(searchController.notifs.at(-1), /V_PartNumber/);
 assert.equal(find(searchController,'sdxECModel').get('valueDB'),'AUTOCOMPLETE');
 assert.equal(find(searchController,'sdxECModelStep').get('valueDB'),'REVISED');
 const classified=controller();
 searchRow.results[0].data.push({name:'sdxECModelCCMAttr',nls:'대표모델',path:'sdxECModelCCMAttr',
  type:'string',value:'CLASSIFIED',valueDB:'CLASSIFIED',readOnly:false,UIPosition:2});
 await load(classified,searchRow);classified.editPropertiesUI._switchEditionMode();
 const classifiedLines=classified.editPropertiesUI.getFormSection().getOrganizers().default._forms[0].fields;
 assert.equal(find(classified,'sdxECModel').visible,false);
 assert.ok(classifiedLines.find(line=>line._model.get(line._idAttr).get('name')==='sdxECModelCCMAttr')
   .target.children.some(child=>child.className==='sdxEccaDetailModelSearch'));
 searchRow.results[0].data.pop();
 const readOnlySearch=controller();
 searchRules.set('sdxECModel',{read:true,edit:false,order:1});
 await load(readOnlySearch,searchRow);readOnlySearch.editPropertiesUI._switchEditionMode();
 assert.equal(modelInput(readOnlySearch).children.length,1,'읽기 전용 대표모델에는 버튼이 없음');
 const duplicates=controller(),duplicateResponse=row(),duplicateRules=rules();
 duplicateResponse.results[0].data.push(...['Plan','sdxECType','PlanText'].map(name=>({
  name,nls:name,path:name,type:'string',value:'stored',valueDB:'stored',readOnly:false,UIPosition:1
 })));
 for(const name of ['sdxECType','PlanText'])duplicateRules.set(name,{order:1,read:true,edit:true,mandatory:true,mandatoryCheck:true});
 read=()=>Promise.resolve(duplicateRules);await load(duplicates,duplicateResponse);
 assert.equal(find(duplicates,'Plan').visible,false);assert.equal(find(duplicates,'PlanCCMAttr').visible,true);
 assert.equal(find(duplicates,'PlanText').visible,false);assert.equal(find(duplicates,'sdxECType').visible,false);
 assert.equal(find(duplicates,'PlanText').valueDB,'stored');
 const modelDuplicates=controller(), modelResponse=row(), modelRules=rules();
 const modelField=(name,extra={})=>({name,nls:name,path:name,type:'string',value:'stored',readOnly:false,UIPosition:1,...extra});
 const modelRow=modelResponse.results[0];
 modelRow.data.push(modelField('sdxECModel'),modelField('sdxECModelStep'),modelField('sdxECModelStepCCMAttr'));
 modelRow.groupData.push(modelField('sdxECModel',{group:'Other',value:'other'}));
 modelRow.basicData.push(modelField('sdxECModelCCMAttr',{UIPosition:undefined}));
 modelRules.set('sdxECModel',{read:true,edit:true,order:1});
 modelRules.set('sdxECModelStep',{read:true,edit:true,order:2});
 read=()=>Promise.resolve(modelRules);await load(modelDuplicates,modelResponse);
 const modelFields=modelDuplicates.model.values().filter(field=>field instanceof Field&&field.name==='sdxECModel');
 assert.equal(modelFields.length,2);
 assert.equal(modelFields.filter(field=>field.visible).length,1);
 assert.equal(find(modelDuplicates,'sdxECModelStep').visible,true);
 assert.equal(find(modelDuplicates,'sdxECModelStepCCMAttr').visible,false);
 assert.equal(modelFields.find(field=>field.valueDB==='other').visible,false);
 requests=[];read=()=>Promise.resolve(new Map());const empty=controller();await load(empty);
 assert.deepEqual(requests,['ECR_CREATE','CREATE']);assert.equal(find(empty,'Both').visible,false);
 requests=[];read=()=>Promise.reject(Error('403 denied'));const failed=controller();await load(failed);
 assert.deepEqual(requests,['ECR_CREATE']);assert.equal(failed._sdxPending,true);assert.equal(failed.notifs[0],'403 denied');
 await failed.onSave();await flush();assert.equal(saved,1);
 requests=[];read=()=>Promise.resolve(new Map());await load(controller(),row('sdxECChangeAction','ECR_REVIEW'));
 assert.deepEqual(requests,['ECR_REVIEW'],'다른 상태는 CREATE로 대체하지 않음');
 requests=[];read=()=>Promise.resolve(rules());
 for(const type of ['Change Action','Change Order','Change Request']){
  const other=controller();await load(other,row(type));assert.equal(find(other,'Unknown').visible,undefined);
 }
 await load(controller({enabled:false}));
 const multi=controller();multi.model.isMergedModel=()=>true;
 multi._buildFromResponse=()=>({modifyAccess:false,allAttributeAreRO:true,oneSuccess:false});await load(multi);
 assert.deepEqual(requests,[],'다른 타입·명시적 표시 없는 창·병합 모델은 제어 조회 없음');

 function selection() {
  const c = controller(), objects = {A: makeModel('A'), B: makeModel('B')};
  c.model = Object.assign(makeModel('selection'), {
   isMergedModel: () => true,
   getMergingModels: () => objects,
   getMergedModelIds: () => Object.keys(objects)
  });
  const response = row();
  response.transactionid = 'selection';
  const entry = response.results[0];
  entry.ids = ['A', 'B'];
  entry.type = {A:'sdxECChangeAction', B:'sdxECChangeAction'};
  entry.current = {A:'ECR_CREATE', B:'ECO_CREATE'};
  entry.policy = {A:'sdxECR', B:'sdxECO'};
  entry.sdxECOrganization = {A:'MX', B:'NW'};
  ['data', 'basicData', 'groupData'].forEach(key => entry[key].forEach(field => {
   field.value = field.valueDB = {A:'existing', B:''};
  }));
  return {c, response, objects};
 }
 const bulk = selection();
 requestScopes = [];
 read = request => {
  const result = rules();
  if (request.organizationCode === 'MX') {
   result.set('Both', {...result.get('Both'), mandatory:false, mandatoryCheck:false});
  } else {
   result.delete('Optional');
   result.set('Icon', {...result.get('Icon'), edit:false});
   result.set('Both', {...result.get('Both'), order:5});
  }
  return Promise.resolve(result);
 };
 await load(bulk.c, bulk.response);
 assert.deepEqual(requestScopes.map(r => [r.state, r.policy, r.organizationCode]),
  [['ECR_CREATE','sdxECR','MX'], ['ECO_CREATE','sdxECO','NW']]);
 assert.equal(find(bulk.c,'Optional').get('visible'),false);
 assert.equal(find(bulk.c,'Icon').get('readOnly'),true);
 assert.equal(find(bulk.c,'Both').get('visible'),true);
 assert.deepEqual(bulk.c.notifs, []);
 assert.match(find(bulk.c,'Both').get('positionUI'), /^1-1-5-/);
 bulk.c.editPropertiesUI._switchEditionMode();
 assert.equal(bulk.c.editPropertiesUI.validateModel(),false,'두 번째 CA의 빈 필수값도 검사');
 assert.match(bulk.c.notifs.at(-1), /Both/);
 const beforeBulkSave = saved;
 bulk.c.onSave();await flush();
 assert.equal(saved,beforeBulkSave);
 for (const name of ['Both','Check']) {
  const field = bulk.objects.B.get(find(bulk.c,name).getIdentifier());
  field.set('valueDB','changed');
 }
 // 첫 번째 CA에서 Both는 선택값이므로 비어 있어도 두 번째 CA의 필수 확인을 통과합니다.
 bulk.objects.A.get(find(bulk.c,'Both').getIdentifier()).set('valueDB','');
 assert.equal(bulk.c.editPropertiesUI.validateModel(),true);
 bulk.c.onSave();await flush();
 assert.equal(saved,beforeBulkSave+1);

 const same = selection();
 Object.assign(same.response.results[0], {type:'sdxECChangeAction', current:'ECR_CREATE',
  policy:'sdxECR', sdxECOrganization:'MX'});
 requests = [];
 await load(same.c, same.response);
 assert.deepEqual(requests,['ECR_CREATE'],'동일한 정책·상태·사업부의 규칙 재사용');

 const incomplete = selection();
 delete incomplete.response.results[0].sdxECOrganization.B;
 delete incomplete.response.results[0].policy.B;
 const contextRequests = [];
 function individualResponse(organization) {
  const response = row('sdxECChangeAction','ECO_CREATE','B');
  response.results[0].data.push({name:'sdxECOrganization',valueDB:organization});
  return response;
 }
 const originalChangeActionInfo = changeActionInfo;
 changeActionInfo = id => {
  assert.equal(id,'B');
  return Promise.resolve({data:[{type:'sdxECChangeAction',policy:'sdxECO'}]});
 };
 readIndividualAttributes = request => {
  contextRequests.push(request);
  request.onComplete(individualResponse('NW'));
 };
 requestScopes = [];
 await load(incomplete.c, incomplete.response);
 assert.equal(contextRequests.length,1);
 assert.equal(contextRequests[0].securityContext,'ctx');
 assert.deepEqual(Array.from(contextRequests[0].modelList, item => item.get('objectId')),['B']);
 assert.ok(contextRequests[0].modelList.every(item => !item.isMergedModel()));
 assert.deepEqual(requestScopes.map(r => [r.policy, r.state, r.organizationCode]),
  [['sdxECR','ECR_CREATE','MX'],['sdxECO','ECO_CREATE','NW']]);
 assert.equal(incomplete.c._sdxPending,false);
 assert.ok(find(incomplete.c,'Both').get('visible'));

 const bothMissing = selection();
 delete bothMissing.response.results[0].sdxECOrganization;
 readIndividualAttributes = request => {
  assert.deepEqual(Array.from(request.modelList, item => item.get('objectId')),['A','B']);
  const response = individualResponse('NW');
  response.results.push({physicalID:'A', type:'sdxECChangeAction', policy:'sdxECR', current:'ECR_CREATE',
   sdxECOrganization:'MX'});
  request.onComplete(response);
 };
 requestScopes = [];
 await load(bothMissing.c, bothMissing.response);
 assert.deepEqual(requestScopes.map(r => r.organizationCode),['MX','NW']);

 const legacy = selection();
 delete legacy.response.results[0].sdxECOrganization.B;
 readIndividualAttributes = request => request.onComplete(individualResponse(''));
 requestScopes = [];
 await load(legacy.c, legacy.response);
 assert.deepEqual(requestScopes.map(r => r.organizationCode),['MX','MX'],'DB 값이 빈 기존 CA만 MX 기본값');

 const accessDenied = selection();
 delete accessDenied.response.results[0].sdxECOrganization.B;
 readIndividualAttributes = request => request.onComplete({success:false});
 await load(accessDenied.c, accessDenied.response);
 assert.equal(accessDenied.c.builds,0);
 assert.match(accessDenied.c.notifs.at(-1), /개별 속성 조회에 실패/);
 changeActionInfo = originalChangeActionInfo;

 const failedBulk = selection();
 read = request => request.organizationCode === 'NW' ?
  Promise.reject(Error('NW control query failed')) : Promise.resolve(rules());
 await load(failedBulk.c, failedBulk.response);
 assert.equal(failedBulk.c.builds,0);
 assert.equal(failedBulk.c._sdxPending,true);
 assert.match(failedBulk.c.notifs.at(-1), /NW control query failed/);

 let resolve;requests=[];read=()=>new Promise(r=>{resolve=r;});
 const late=controller();const pending=load(late);await flush();late.model=makeModel('B');resolve(rules());await pending;
 assert.equal(late.builds,0,'객체 전환 뒤 이전 응답 미적용');
 const contextChange=controller();const pending2=load(contextChange);await flush();contextChange.context='new';resolve(rules());await pending2;
 assert.equal(contextChange.builds,0,'권한 문맥 변경 뒤 이전 응답 미적용');
 const dead=controller();const pending3=load(dead);await flush();dead.destroyComponent();resolve(rules());await pending3;
 assert.equal(dead.builds,0);assert.equal(destroyed,1);
 console.log('PASS: 2026 OOTB single and merged response conversion, per-object required validation and save, permission preservation, empty-only fallback, stale responses and cleanup');
})().catch(e=>{console.error(e);process.exitCode=1;});

