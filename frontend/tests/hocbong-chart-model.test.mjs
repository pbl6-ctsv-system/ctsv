import test from 'node:test';
import assert from 'node:assert/strict';
import {axisRatio,colorIndex,makeAxis,rankRows,unitsDecimal} from '../src/features/hocbong/components/statistics/chart-model.mjs';
import {statsUnits} from '../src/features/hocbong/api/statistics-math.mjs';

test('axis covers exact signed tuition/fund decimals with bounded, ordered grid lines',()=>{
 for(const values of [['-80','30'],['0','0'],['0.000000000001','-0.000000000002'],['1234567890123456789012345678901234567890','1']]){
  const axis=makeAxis(values);assert(axis.step>0n);assert(axis.ticks.length>=2&&axis.ticks.length<=12);
  for(const value of values){const n=statsUnits(value);assert(n>=axis.min&&n<=axis.max);assert(axisRatio(n,axis)>=0&&axisRatio(n,axis)<=1);}
  assert.equal(axisRatio(axis.min,axis),0);assert.equal(axisRatio(axis.max,axis),1);
 }
});
test('static rankings preserve exact money and deterministic ties without interpolation',()=>{
 const rows=[{id:'b',label:'B',value:'9007199254740993123456789.123456789012'},{id:'a',label:'A',value:'9007199254740993123456789.123456789012'},{id:'c',label:'C',value:'-1'}];
 assert.deepEqual(rankRows(rows).map(r=>r.id),['a','b','c']);
 assert.equal(unitsDecimal(rankRows(rows)[0].units),rows[0].value);
 assert.equal(unitsDecimal(-1n),'-0.000000000001');
 assert.deepEqual(rankRows([]),[]);assert.deepEqual(rows.map(r=>r.id),['b','a','c']);
 assert.equal(colorIndex('123456'),colorIndex('123456'));assert(colorIndex('123456')<8);
});
