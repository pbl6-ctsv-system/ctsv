const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict'),ts=require('../node_modules/typescript');
const root=path.resolve(__dirname,'../..'),baseline=JSON.parse(fs.readFileSync(path.join(__dirname,'fixtures/role-ui-controls-c97f1d1.json'),'utf8'));
const kept=new Set(['onClick','onSubmit','onChange','onBlur','onKeyDown','disabled','required','min','max','minLength','maxLength','pattern','type','name','value','checked','readOnly','multiple','accept','href']);
let count=0;
for(const row of baseline){const text=fs.readFileSync(path.join(root,row.file),'utf8'),source=ts.createSourceFile(row.file,text,ts.ScriptTarget.Latest,true,ts.ScriptKind.TSX),controls=[];
 function visit(n){if(ts.isJsxOpeningElement(n)||ts.isJsxSelfClosingElement(n)){const attrs=n.attributes.properties.filter(a=>ts.isJsxAttribute(a)&&kept.has(a.name.getText(source))).map(a=>a.getText(source).replace(/\s+/g,' ').trim()).sort();if(attrs.length)controls.push({tag:n.tagName.getText(source),attrs});}ts.forEachChild(n,visit);}visit(source);assert.deepEqual(controls,row.controls,row.file+' changed control/validation bindings');count+=controls.length;
}
console.log(JSON.stringify({result:'PASS',checkpoint:'c97f1d1',files:baseline.length,preservedControls:count,scope:'All captured callbacks, hrefs, field values, constraints and disabled conditions unchanged'},null,2));
