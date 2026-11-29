import test from 'node:test';
import assert from 'node:assert/strict';
import {editable,rootContent,versionContent,percentInput,versionPath,availabilityLabel} from '../src/features/mghp/configuration/policies/model.mjs';
test('edit eligibility is server capability per object, including a free version under a blocked root',()=>{
 assert.equal(editable({canEdit:false,unfinishedRounds:[{status:'closed'}]}),false);
 assert.equal(editable({canEdit:true,unfinishedRounds:[]}),true);
 assert.equal(editable({canEdit:true,used:true,unfinishedRounds:[]}),true);
 assert.equal(editable(null),false);assert.equal(editable({}),false);
});
test('root command sends only trimmed code and content, never permissions or rule identity',()=>{
 assert.deepEqual(rootContent({code:' M03 ',name:' Đối tượng ',canEdit:true,ruleCode:'M9',id:'5'}),{code:'M03',name:'Đối tượng'});
});
test('percentage adapter preserves decimal string semantics and typed children while discarding server metadata',()=>{
 const dto={id:'100',version:3,revision:9,rate:'0.5',name:'A',criteria:[{id:'7',code:'C1',required:true}],documentGroups:[{id:'8',code:'G1',minimumRequired:1,documents:[{id:'9',code:'D1',name:'Giấy',hardCopyRequired:true}]}]};
 const form={...dto,ratePercent:percentInput(dto.rate)};assert.equal(form.ratePercent,'50');const body=versionContent(form);
 assert.equal(body.rate,'0.5');assert.equal('id' in body,false);assert.equal('id' in body.criteria[0],false);assert.equal(body.documentGroups[0].documents[0].hardCopyRequired,true);
 assert.equal(versionContent({...form,ratePercent:'12.5'}).rate,'0.125');assert.equal(versionContent({...form,ratePercent:'100'}).rate,'1');
});
test('management path keeps business version identity independent of physical content revision',()=>{
 assert.equal(versionPath('2',3),'/api/ctsv/mghp/chinh-sach/2/phien-ban/3');
 assert.equal(availabilityLabel({active:true}),'Đang sử dụng');assert.equal(availabilityLabel({active:true,selectable:false}),'Chưa đủ cấu hình áp dụng');assert.equal(availabilityLabel({active:false}),'Ngừng sử dụng');
});
