import test from 'node:test';
import assert from 'node:assert/strict';
import {isReviewDisplay,reviewTitle} from '../src/features/hocbong/api/review-label.mjs';
const display={roundName:'2025/2026 - Học kỳ 1 - Đợt 2',roundNumber:2,runNumber:3};
test('review labels accept an explicit canonical year without deriving it from the title',()=>{
 assert.equal(isReviewDisplay({...display,academicYear:'2024-2025'}),true);
 for(const academicYear of [null,2025,'2025/2026','2025-2027','0000-0001'])assert.equal(isReviewDisplay({...display,academicYear}),false);
});
test('HBUI-N01 shows business run number, never the unrelated database ID',()=>assert.equal(reviewTitle({roundId:'900',runId:'1200',display}),display.roundName+' · Lần xét 3'));
test('HBUI-N02 older server without optional labels remains readable without inventing numbers',()=>{for(const v of [undefined,null])assert.equal(reviewTitle({roundId:'900',runId:'1200',display:v}),'Hồ sơ gửi kiểm tra');});
test('HBUI-N03 rejects incomplete, oversized or untrusted display metadata',()=>{for(const v of [[],{...display,runNumber:'3'},{...display,roundNumber:0},{...display,roundName:' '},{...display,roundName:'x'.repeat(513)},{...display,canConfirm:true}])assert.equal(isReviewDisplay(v),false);assert.equal(isReviewDisplay(display),true);});
