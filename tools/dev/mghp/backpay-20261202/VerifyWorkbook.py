import json, sys, zipfile, xml.etree.ElementTree as ET
N={'s':'http://schemas.openxmlformats.org/spreadsheetml/2006/main'}
def read(p):
    with zipfile.ZipFile(p) as z:
        strings=[]
        if 'xl/sharedStrings.xml' in z.namelist():
            strings=[''.join(e.itertext()) for e in ET.fromstring(z.read('xl/sharedStrings.xml')).findall('s:si',N)]
        root=ET.fromstring(z.read('xl/worksheets/sheet1.xml'))
        rows=[]
        for row in root.findall('s:sheetData/s:row',N):
            cells=[]
            for c in row.findall('s:c',N):
                assert c.find('s:f',N) is None, 'Unexpected formula'
                v=c.find('s:v',N); value=v.text if v is not None else ''
                if c.get('t')=='s': value=strings[int(value)]
                elif c.get('t')=='inlineStr': value=''.join(c.find('s:is',N).itertext())
                cells.append((c.get('r'),c.get('t'),value))
            rows.append(cells)
        return rows
a,b=read(sys.argv[1]),read(sys.argv[2]); assert a==b, 'Frozen download changed'
assert len(a[0])==13;assert len(a)==5
assert a[0][6][2]=='Học phí đã nộp (VND)'
assert all(r[6][1] in ('n',None) and float(r[6][2])>0 for r in a[1:])
assert all(r[7][1] in ('n',None) and float(r[7][2])==0 for r in a[1:])
assert all(r[1][1]=='s' for r in a[1:]), 'MSSV must be text'
print(json.dumps({'periods':len(a)-1,'students':len({r[1][2] for r in a[1:]}),'columns':len(a[0]),'snapshotPreserved':a==b,'totalPaidTuition':sum(float(r[6][2]) for r in a[1:])}))
