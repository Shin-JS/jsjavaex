const readSource = require('./read-source.cjs');
// 실제 WUX/검색 서버를 대체한 UI 계약 검사입니다. 설치본 렌더링은 별도 확인합니다.
'use strict';
const fs=require('fs'),vm=require('vm'),path=require('path'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..');
const source=readSource(path.join(root,'webapps/sdxECCAAutoClass/sdxECCAObjectSearch.js'),'utf8');
let normalizer;
vm.runInNewContext(readSource(path.join(root,'webapps/sdxECCAAutoClass/sdxECCAModelSearchService.js'),'utf8'),{define(id,deps,factory){normalizer=factory({},{}).normalize;}});
class Element {
 constructor(tag='div'){this.tagName=tag.toUpperCase();this.children=[];this.parentNode=null;this.style={display:''};this.events=new Map();this.value='';this.readOnly=false;const c=new Set();this.classList={add:x=>c.add(x),remove:x=>c.delete(x)};}
 appendChild(n){if(n.parentNode)n.parentNode.removeChild(n);this.children.push(n);n.parentNode=this;}
 removeChild(n){this.children.splice(this.children.indexOf(n),1);n.parentNode=null;}
 setAttribute(){}
 addEventListener(name,fn){if(!this.events.has(name))this.events.set(name,new Set());this.events.get(name).add(fn);}
 removeEventListener(name,fn){this.events.get(name)?.delete(fn);}
 fire(name,event={}){for(const fn of this.events.get(name)||[])fn(event);}
 querySelector(selector){if(selector==='.formValue')return this.formValue;return null;}
 querySelectorAll(){const values=[];function walk(n){for(const c of n.children){if(c.tagName==='INPUT'||c.tagName==='TEXTAREA')values.push(c);walk(c);}}walk(this);return values;}
 click(){if(!this.disabled)this.fire('click');}
}
class Model {
 constructor(m){Object.assign(this,m);}
 get(k){return this[k];}set(k,v){this[k]=v;}
 getIdentifier(){return 'ExtensionsFacet-'+this.name;}
}
const representativeValues={
 'sdxMbomReferenceExt.sdxMPartPlantOrigin':'STEP',
 'sdxMbomReferenceExt.sdxMPartSpec':'CATEGORY',
 'sdxMbomReferenceExt.sdxMTempPartNo':'PRODUCT',
 'sdxMbomReferenceExt.sdxMRealPartNo':'PROJECT-NAME',
 'sdxMbomReferenceExt.sdxMPartReleaseAdmin':'PROJECT-CODE'
};
const representativeTargets={
 sdxECModelStep:'STEP',sdxECModelCategory:'CATEGORY',sdxECModelProduct:'PRODUCT',
 sdxECModelProjectName:'PROJECT-NAME',sdxECModelProjectCode:'PROJECT-CODE'
};
function fixture(mode={}) {
 let api,observer,current=new Model({name:'sdxECModel',value:'unselected-default',valueDB:'unselected-default',visible:true,mandatory:false});
 const representative=Object.fromEntries(Object.keys(representativeTargets).map(name=>[name,new Model({name,value:'',valueDB:'',visible:true})]));
 const displayed = {};
 if(mode.readOnlyDerived) {
  Object.values(representative).forEach(field => { field.readOnly=true; });
  representative.sdxECModelProjectCode.visible=false;
 }
 const requests=[],searches=[],details=[];let destroyed=0,changes=0,bundle=false;
 const service={normalize:normalizer,readAttributes(scope){
   const result={success:true,id:scope.id,name:scope.id==='CHOOSER-ID'?'CHOOSER':scope.id.replace(/^ID-/,''),type:'sdxMTopAssy',
    attributes:{sdxModelCode:'CODE',Description:'한글',...representativeValues}};
   result.partNumber = mode.noPartNumber ? '' : 'PART-'+result.name;
   if(!mode.deferDetails)return Promise.resolve(result);
   return new Promise((resolve,reject)=>details.push({scope,result,resolve,reject}));
 }};
 const util={initialize(){this.socket={};},launchSearch(opts){searches.push(opts);},destroy(){destroyed++;}};
 const target=new Element(),nativeBox=new Element(),nativeInput=new Element('input');nativeBox.style.display='flex';nativeBox.appendChild(nativeInput);target.appendChild(nativeBox);
 const line={_idAttr:current.getIdentifier(),elements:{flexLine:new Element()}};line.elements.flexLine.formValue=target;
 const form={fields:[line]};
 const session={type:mode.type||'sdxECChangeAction',createPolicy:mode.policy||'sdxECR',context:'ctx::Leader.Org.Space',tenant:'OnPremise',status:'ready'};
 const facet={skeleton:new Element(),listview:{
  refresh(){Object.entries(representative).forEach(([name, field])=>{
   if(field.visible) displayed[name]=field.value;
  });},
  propModel:{getAttributeFromField(key,name){assert.equal(key,'name');return name==='sdxECModel'?[current]:representative[name]?[representative[name]]:[];},
   set(id,m){assert.equal(id,m.getIdentifier());if(m.name==='sdxECModel')current=m;else representative[m.name]=m;changes++;}},
  propUI:{getFormSection:()=>({getOrganizers:()=>({Default:{_forms:[form]}})})}
 }};
 vm.runInNewContext(source,{console:{error(){}},Map,Promise,document:{createElement:tag=>new Element(tag)},MutationObserver:class{constructor(fn){observer=fn;}observe(){}disconnect(){observer=null;}},
  define(id,deps,factory){api=factory((ids,done,fail)=>{
   requests.push(Array.from(ids));
   if(ids[0]==='DS/EditPropWidget/models/EditPropAttributeModel'){
    if(mode.failCore){fail(new Error('missing model service'));return;}
    done(Model,service);return;
   }
   if(ids[0]==='DS/ENOXSearchUIController/ENOXSearchUIController'){
    if(mode.failBundle){fail(new Error('bundle unavailable'));return;}
    bundle=true;done();return;
   }
   assert(bundle,'6W internal module was requested before its bundle');
   assert.deepEqual(Array.from(ids),['DS/ENOXSearchUIController/ObjectOpenSearchUtil']);done(util);
  });}
 });
 const cleanup=api.install(facet,session,{enabled:mode.enabled,allowedTypes:'IGNORED'});
 return {session,facet,line,searches,details,requests,target,nativeBox,nativeInput,representative,displayed,mode,cleanup,observe:()=>observer?.(),current:()=>current,destroyed:()=>destroyed,changes:()=>changes};
}
const record=(name='MODEL-1')=>({id:'ID-'+name,name,title:'Title '+name,type:'sdxMTopAssy'});
const settle=async()=>{for(let i=0;i<8;i++)await Promise.resolve();};
(async()=>{
 const clear=f=>f.target.children.find(n=>n.className==='sdxECCAObjectSearchClear').click();
 const f=fixture(),button=f.target.children.find(n=>n.className==='sdxECCAObjectSearchButton');
 assert.equal(f.current().mandatory,false);
 assert.equal(f.current().valueDB,'');assert.equal(f.nativeInput.readOnly,true);assert.equal(f.nativeBox.style.display,'flex');
 assert.equal(f.requests.flat().some(id=>id.includes('AutoComplete')),false);
 button.click();f.searches.at(-1).in_apps_callback([record()]);await settle();
 assert.equal(f.current().valueDB,'PART-MODEL-1');assert.equal(f.session.modelSearchSelection.id,'ID-MODEL-1');
 assert.equal(f.current().isModified,true);assert.equal(f.current().isUIModified,true);
 for(const [name,value] of Object.entries(representativeTargets)){
  const field=f.representative[name];
  assert.equal(field.value,value);assert.equal(field.valueDB,value);assert.equal(field.isModified,true);assert.equal(field.isUIModified,true);
 }
 f.representative.sdxECModelStep.valueDB='Manual';
 f.representative.sdxECModelStep.value='Manual';
 clear(f);assert.equal(f.current().valueDB,'');assert.equal(f.session.modelSearchSelection,null);
 assert.equal(f.representative.sdxECModelStep.valueDB,'Manual');assert.equal(f.representative.sdxECModelCategory.valueDB,'');
 button.click();f.searches.at(-1).in_apps_callback([record('NEW')]);await settle();
 button.click();
 assert.equal(f.searches.at(-1).allowedTypes,'sdxMTopAssy');assert.equal(f.searches.at(-1).multiSel,false);
 f.searches.at(-1).in_apps_callback([]);assert.equal(f.current().valueDB,'PART-NEW');
 f.searches.at(-1).in_apps_callback([record('A'),record('B')]);assert.equal(f.current().valueDB,'PART-NEW');
 f.searches.at(-1).in_apps_callback([{...record(),type:'OtherType'}]);assert.equal(f.current().valueDB,'PART-NEW');
 f.searches.at(-1).in_apps_callback([{id:'id-only'}]);assert.equal(f.current().valueDB,'PART-NEW');
 f.searches.at(-1).in_apps_callback([{'ds6w:identifier':'CHOOSER','ds6w:label':'Chooser title',id:'CHOOSER-ID','ds6w:type':'sdxMTopAssy'}]);await settle();
 assert.equal(f.current().valueDB,'PART-CHOOSER');
 button.click();const beforeClear=f.searches.at(-1);clear(f);
 beforeClear.in_apps_callback([record('BEFORE-CLEAR')]);assert.equal(f.current().valueDB,'');
 const children=f.target.children.length;f.observe();assert.equal(f.target.children.length,children);
 const replaced=new Element('textarea');f.target.appendChild(replaced);f.observe();assert.equal(replaced.readOnly,true);
 f.cleanup();assert.equal(f.nativeInput.readOnly,false);assert.equal(replaced.readOnly,false);assert.equal(f.destroyed(),1);
 assert.equal(f.target.children.length,2);
 const remount=fixture();remount.target.children.find(n=>n.className==='sdxECCAObjectSearchButton').click();remount.searches[0].in_apps_callback([record('PRESERVED')]);
 await settle();
 const newTarget=new Element(),newBox=new Element(),newInput=new Element('input');newBox.appendChild(newInput);newTarget.appendChild(newBox);
 remount.line.elements.flexLine.formValue=newTarget;remount.observe();assert.equal(newInput.readOnly,true);assert.equal(remount.current().valueDB,'PART-PRESERVED');assert.equal(remount.nativeBox.style.display,'flex');remount.cleanup();assert.equal(newBox.style.display,'');
 const optional=fixture({failCore:true});assert.equal(optional.nativeInput.readOnly,true);optional.cleanup();
 const retry=fixture({failBundle:true}),retryButton=retry.target.children.find(n=>n.className==='sdxECCAObjectSearchButton');
 retryButton.click();assert.equal(retry.searches.length,0);retry.mode.failBundle=false;retryButton.click();assert.equal(retry.searches.length,1);retry.cleanup();
 const other=fixture({type:'Change Action'});assert.equal(other.requests.length,0);assert.equal(other.nativeInput.readOnly,false);
 const disabled=fixture({enabled:false});assert.equal(disabled.requests.length,0);

 const detail=fixture({deferDetails:true}),detailButton=detail.target.children.find(n=>n.className==='sdxECCAObjectSearchButton');
 detailButton.click();detail.searches.at(-1).in_apps_callback([record('FIRST')]);await settle();
 assert.equal(detail.session.modelSearchLoading,true);assert.equal(detail.session.modelSearchSelection,null);
 assert.equal(detail.details[0].scope.securityContext,detail.session.context);
 detailButton.click();detail.searches.at(-1).in_apps_callback([record('SECOND')]);await settle();
 detail.details[1].resolve(detail.details[1].result);await settle();
 assert.equal(detail.current().valueDB,'PART-SECOND');assert.equal(detail.session.modelSearchSelection.record.attributes.sdxModelCode,'CODE');
 assert.equal(detail.session.modelSearchSelection.record.attributes.Description,'한글');assert.equal(detail.session.modelSearchLoading,false);
 assert.equal(detail.representative.sdxECModelProjectCode.valueDB,'PROJECT-CODE');
 detail.details[0].result.attributes['sdxMbomReferenceExt.sdxMPartReleaseAdmin']='STALE';
 detail.details[0].resolve(detail.details[0].result);await settle();assert.equal(detail.current().valueDB,'PART-SECOND');
 assert.equal(detail.representative.sdxECModelProjectCode.valueDB,'PROJECT-CODE');
 detailButton.click();detail.searches.at(-1).in_apps_callback([record('CLEAR')]);await settle();
 clear(detail);detail.details[2].resolve(detail.details[2].result);await settle();
 assert.equal(detail.current().valueDB,'');assert.equal(detail.session.modelSearchSelection,null);
 assert.equal(detail.representative.sdxECModelProjectCode.valueDB,'');
 detailButton.click();detail.searches.at(-1).in_apps_callback([record('FAIL')]);await settle();
 detail.details[3].reject(new Error('no access'));await settle();assert.equal(detail.session.modelSearchLoading,false);assert.equal(detail.session.modelSearchSelection,null);
 detailButton.click();detail.searches.at(-1).in_apps_callback([record('CONTEXT')]);await settle();
 detail.session.context='ctx::Leader.Other.Space';detail.details[4].resolve(detail.details[4].result);await settle();assert.equal(detail.current().valueDB,'');
 detail.cleanup();assert.equal(detail.session.modelSearchLoading,false);
 const eco=fixture({policy:'sdxECO'});eco.target.children.find(n=>n.className==='sdxECCAObjectSearchButton').click();
 eco.searches[0].in_apps_callback([record('ECO')]);await settle();
 assert.equal(eco.current().valueDB,'PART-ECO');assert.equal(eco.representative.sdxECModelStep.valueDB,'');eco.cleanup();
 const noPart=fixture({noPartNumber:true});
 noPart.target.children.find(n=>n.className==='sdxECCAObjectSearchButton').click();
 noPart.searches[0].in_apps_callback([record('BUS-ONLY')]);await settle();
 assert.equal(noPart.current().valueDB,'');
 assert.equal(noPart.session.modelSearchSelection,null);
 noPart.cleanup();
 const derived=fixture({readOnlyDerived:true});
 derived.target.children.find(n=>n.className==='sdxECCAObjectSearchButton').click();
 derived.searches[0].in_apps_callback([record('DERIVED')]);await settle();
 assert.equal(derived.current().valueDB,'PART-DERIVED');
 for(const [name, expected] of Object.entries(representativeTargets)){
  const field=derived.representative[name];
  assert.equal(field.readOnly,true);
  if(!field.visible){assert.equal(field.valueDB,'');continue;}
  assert.equal(derived.displayed[name],expected);
  assert.equal(field.valueDB,expected);
  assert.equal(field.isModified,true);
 }
 clear(derived);
 assert.equal(derived.representative.sdxECModelStep.valueDB,'');
 derived.cleanup();
 console.log('PASS: chooser only, read-only input, clear, ECR/ECO mapping, stale responses, remount and retry');
})().catch(error=>{console.error(error);process.exitCode=1;});
