import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {bootstrapRule,commandFromDraft,draftFromRule,decimalInput} from '../src/features/hocbong/quytac/form.ts';
const parent=JSON.parse(readFileSync(new URL('./fixtures/hocbong-rule-v2.json',import.meta.url),'utf8'));
test('T03.4/HB04-047: decimal UI canonicalizes comma without IEEE rounding and keeps exact upper bound',()=>{
 assert.equal(decimalInput('001,2',4,9999999999999999999n,'x'),'1.2000');
 assert.equal(decimalInput('999999999999999,9999',4,9999999999999999999n,'x'),'999999999999999.9999');
 for(const value of ['1e2','-1','NaN','1.23456','1000000000000000'])assert.throws(()=>decimalInput(value,4,9999999999999999999n,'x'));
});
test('T03.4/HB04-043: inherited command fixes parent, keeps full dates/levels and removes selected gate',()=>{
 const d=draftFromRule(parent);d.decisionNumber='SYN quyết định mới';d.conditions[0].enabled=false;
 const c=commandFromDraft(d,parent,parent,'inherit');assert.equal(c.parentVersionId,parent.id);assert.equal(c.conditions.length,parent.conditions.length-1);assert.equal(c.conditions.some(v=>v.type==='ACADEMIC_AVERAGE_MIN'),false);
 assert.deepEqual(c.levels,parent.levels);assert.equal(c.effectiveTo,parent.effectiveTo);
});
test('T03.4/HB04-045/048: absent parent condition cannot be reintroduced, empty gates keep A/B/C',()=>{
 const base={...parent,conditions:[]},d=draftFromRule(base);
 assert.deepEqual(commandFromDraft(d,base,base,'inherit').levels,parent.levels);
 d.conditions.push({type:'PROGRAM_TYPE',enabled:true,minimum:''});assert.throws(()=>commandFromDraft(d,base,base,'inherit'));
});
test('T03.4/HB04-047/055: bad dates, fractional conduct, bad order and C below remaining gate are rejected',()=>{
 for(const change of [d=>d.effectiveFrom='2026-02-30',d=>d.effectiveTo='0000-01-01',d=>d.levels.A.conductScoreMin='90.5',d=>d.levels.A.academicAverageMin='7',d=>d.levels.C.academicAverageMin='6',d=>d.levels.B.tuitionMultiplier='0']){
  const d=draftFromRule(parent);change(d);assert.throws(()=>commandFromDraft(d,parent,parent,'inherit'));
 }
});
test('T03.4/HB04-050: edit preserves immutable decision/parent even if local draft is tampered',()=>{
 const d=draftFromRule(parent);d.decisionNumber='tampered';
 const c=commandFromDraft(d,parent,null,'edit');assert.equal(c.decisionNumber,parent.decisionNumber);assert.equal(c.parentVersionId,parent.parentVersionId);
});
test('T03.4/HB04-040/042: bootstrap requires explicit legal basis/date and frozen approved 1414 values',()=>{
 const base=bootstrapRule(),d=draftFromRule(base);assert.throws(()=>commandFromDraft(d,base,null,'bootstrap'));
 d.legalBasis='SYN căn cứ';d.effectiveFrom='2026-01-01';assert.equal(commandFromDraft(d,base,null,'bootstrap').parentVersionId,null);
 d.conditions[0].enabled=false;assert.throws(()=>commandFromDraft(d,base,null,'bootstrap'));
});
test('T03.4/HB04-050: editing the root keeps its approved 1414 condition values',()=>{
 const base={...bootstrapRule(),legalBasis:'SYN root',effectiveFrom:'2026-01-01'},d=draftFromRule(base);
 d.conditions[0].minimum='6';assert.throws(()=>commandFromDraft(d,base,null,'edit'));
});
