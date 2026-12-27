import test from 'node:test';
import assert from 'node:assert/strict';
import {tileGap,tileSide,tileContent} from '../src/home/layout.ts';

test('giữ mỗi hàng đúng số ô ở hai bên ngưỡng 350 và khi tăng cỡ chữ',()=>{
  for(const [width,scale,columns] of [[349,1,2],[350,1,3],[371.5,1,3],[360,1.2,2],[280,2,2]]){
    const side=tileSide(width,scale);
    const span=side*columns+tileGap*(columns-1);
    assert.ok(span<=width&&width-span<columns);
  }
});

test('không để icon ép nhãn dài và lịch sử ra ngoài ô vuông',()=>{
  for(const [width,scale] of [[350,1.12],[320,1.3],[280,2],[350,2]]){
    const side=tileSide(width,scale);
    for(const history of [true,false]){
      const {iconSide,lineHeight,captionHeight}=tileContent(side,scale,history);
      assert.ok(iconSide+2*lineHeight+captionHeight+20<=side);
      assert.equal(!!captionHeight,history);
    }
  }
});
