import test from 'node:test';
import assert from 'node:assert/strict';
import * as editor from '../src/features/mghp/configuration/policies/editor-model.mjs';
import {deletable,versionContent} from '../src/features/mghp/configuration/policies/model.mjs';

test('POL-UI-02 combined paper is one required slot with existing fields',()=>{
  const group=editor.createPaperGroup?.('disability',[],{});
  assert.equal(group?.minimumRequired,1);
  assert.equal(group.documents.length,1);
  assert.match(group.documents[0].name,/khuyết tật hoặc quyết định trợ cấp xã hội/);
  assert.equal(group.documents[0].type,'xac_nhan_khuyet_tat');
  assert.equal(group.documents[0].certifiedCopyRequired,true);
});

test('POL-UI-03 residency choices retain distinct subjects with one existing type',()=>{
  const student=editor.createPaperGroup?.('residence-student',[],{});
  const parent=editor.createPaperGroup?.('residence-parent',student?[student]:[],{});
  assert.equal(student?.documents[0].type,'xac_nhan_cu_tru');
  assert.equal(parent.documents[0].type,'xac_nhan_cu_tru');
  assert.equal(student.documents[0].evidenceSubject,'sinh_vien');
  assert.equal(parent.documents[0].evidenceSubject,'cha_hoac_me');
  assert.notEqual(parent.code,student.code);
});

test('POL-UI-03 household paper retains current semester update mode',()=>{
  const group=editor.createPaperGroup?.('household',[],{evidenceUpdateMode:'moi_hoc_ky'});
  assert.equal(group?.documents[0].evidenceRules.eachSemester,true);
  assert.equal(group.documents[0].evidenceRules.trackActualExpiry,false);
});

test('POL-UI-04 new form carries internal settings, never guesses from mutable root code',()=>{
  const previous={ruleVersion:'OFFICIAL-V2',evidenceUpdateMode:'theo_don_vi_cong_tac',evidenceUpdateGuidance:'Theo đơn vị đã đối chiếu',ageReferenceRule:'chuyen_vien_xac_nhan_khoang_ngay',minimumAge:16,maximumAge:22,tiePriority:7,sourceUrl:'https://example.test/source',criteria:[{code:'OLD'}],documentGroups:[{code:'OLD'}]};
  const result=editor.newVersionForm?.({id:'12',code:'NEW-CODE',name:'Chính sách'},previous);
  assert.equal(result?.ruleVersion,'OFFICIAL-V2');
  assert.equal(result.evidenceUpdateMode,'theo_don_vi_cong_tac');
  assert.equal(result.ageReferenceRule,previous.ageReferenceRule);
  assert.equal(result.tiePriority,7);
  assert.equal(result.sourceUrl,previous.sourceUrl);
  assert.deepEqual(result.criteria,[]);
  assert.deepEqual(result.documentGroups,[]);
});

test('POL-UI-04 first standard form has internal rule metadata without extra API fields',()=>{
  const form=editor.newVersionForm?.({id:'12',name:'Chính sách'});
  assert.ok(form?.ruleVersion);
  assert.equal(form.evidenceUpdateMode,'mot_lan_cap_nhat_khi_thay_doi');
  assert.equal(form.name,'Chính sách');
});

test('POL-UI-04 legacy alternatives and hidden metadata remain untouched',()=>{
  const group={code:'G1',name:'Giấy xác nhận',minimumRequired:1,order:1,documents:[{code:'D1',name:'Giấy A',type:'xac_nhan_khuyet_tat',hardCopyRequired:false,evidenceSubject:'sinh_vien',evidenceTypeId:'71',evidenceRules:{eachSemester:true}},{code:'D2',name:'Giấy B',type:'quyet_dinh_tro_cap_xa_hoi',certifiedCopyRequired:true}]};
  const before=structuredClone(group);
  assert.match(editor.paperGroupLabel?.(group)??'',/Giấy A hoặc Giấy B/);
  assert.equal(editor.paperChoiceValue(group),'retained');
  assert.deepEqual(group,before);
});

test('POL-UI-02 blank paper is blocked, two residency subjects are allowed',()=>{
  const blank=editor.createPaperGroup?.('',[],{});
  const form={name:'Tên',ratePercent:'100',effectiveFrom:'2026-09-01',legalBasis:'Căn cứ',criteria:[{name:'Điều kiện'}],documentGroups:blank?[blank]:[]};
  assert.match(editor.editorIssues?.(form)?.map(i=>i.message).join(' ')??'',/chọn loại giấy/i);
  form.documentGroups=[editor.createPaperGroup('residence-student',[],{}),editor.createPaperGroup('residence-parent',[],{})];
  assert.deepEqual(editor.editorIssues(form),[]);
});

test('POL-DEL-03 deletion uses explicit server capability, independent of active/editable flags',()=>{
  for(const value of [null,{}, {canEdit:true}, {active:false}, {canDelete:false}, {canDelete:'true'}])assert.equal(deletable(value),false);
  assert.equal(deletable({canDelete:true,canEdit:false}),true);
});

test('POL-UI-04 edited legacy content retains hidden metadata through wire adapter',()=>{
  const form={...editor.newVersionForm({name:'Chính sách'}),ratePercent:'70.1234567',
    minimumAge:16,maximumAge:22,ageReferenceRule:'Mốc tuổi cũ',sourceUrl:'https://example.test/old',
    evidenceUpdateGuidance:'Hướng dẫn cũ',benefitDuration:'toan_khoa',tiePriority:4,
    criteria:[{code:'C1',name:'Đã đổi tên',assessmentGuidance:'Hướng dẫn xét cũ',conditional:true,applicabilityGuidance:'Áp dụng cũ',required:true,order:1}],
    documentGroups:[{code:'G1',name:'Cũ',minimumRequired:1,order:1,documents:[{code:'D1',name:'Giấy cũ',type:'xac_nhan_khuyet_tat',hardCopyRequired:false,certifiedCopyRequired:false,evidenceSubject:'sinh_vien',evidenceTypeId:'42',evidenceRules:{initialRequired:true,eachSemester:true}}]}]};
  const saved=versionContent(form);
  for(const key of ['minimumAge','maximumAge','ageReferenceRule','sourceUrl','evidenceUpdateGuidance','benefitDuration','tiePriority'])assert.equal(saved[key],form[key]);
  assert.equal(saved.rate,'0.701234567');
  assert.equal(saved.criteria[0].assessmentGuidance,'Hướng dẫn xét cũ');
  assert.equal(saved.criteria[0].conditional,true);
  assert.equal(saved.documentGroups[0].documents[0].hardCopyRequired,false);
  assert.equal(saved.documentGroups[0].documents[0].evidenceTypeId,'42');
  assert.equal(saved.documentGroups[0].documents[0].evidenceRules.eachSemester,true);
});
