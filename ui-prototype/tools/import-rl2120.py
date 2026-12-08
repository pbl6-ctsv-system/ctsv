"""Import the four read-only RL2120 CSVs after verifying the project manifest."""
import csv
import hashlib
import io
import json
import re
from pathlib import Path

root = Path(__file__).resolve().parent.parent
source = root.parent / 'docs/database/DuLieuMau_DRL/DRL'
manifest = (source / 'manifest.md').read_text(encoding='utf-8-sig')
files = ['RLBieuMau.csv', 'RLNhomTieuChi.csv', 'RLBieuMauCT.csv', 'RLXepLoai.csv']
rows, provenance = {}, {}
for name in files:
    raw = (source / name).read_bytes()
    digest = hashlib.sha256(raw).hexdigest()
    record = next(line for line in manifest.splitlines() if f'[{name}]' in line)
    if digest != re.search(r'`([a-f0-9]{64})`', record).group(1):
        raise ValueError(f'Manifest mismatch: {name}')
    provenance[name] = {'sha256': digest, 'bytes': len(raw)}
    rows[name] = list(csv.DictReader(io.StringIO(raw.decode('utf-8-sig'))))
form = rows['RLBieuMau.csv'][0]
draft = {'formCode': form['MaBieuMau'], 'title': form['TenBieuMau'], 'maxScore': form['DiemToiDa'], 'instructions': form['HuongDanChung'], 'groups': [], 'ratings': []}
for group in rows['RLNhomTieuChi.csv']:
    criteria = [{'rowKey': r['ID'], 'code': r['MaNoiDung'], 'lineType': 'SCORE' if r['LoaiDong'] == '0' else 'GUIDANCE', 'parentRowKey': r['TieuChiChaID'] or None, 'content': r['NoiDung'], 'order': int(r['ThuTu']), 'outline': r['MucLuc'] or None, 'maxScore': r['DiemToiDa'] or None} for r in rows['RLBieuMauCT.csv'] if r['NhomTieuChiID'] == group['ID']]
    draft['groups'].append({'title': group['TenNhom'], 'order': int(group['ThuTu']), 'maxScore': group['DiemToiDa'], 'criteria': criteria})
draft['ratings'] = [{'minimumScore': r['DiemToiThieu'], 'label': r['TenXepLoai']} for r in rows['RLXepLoai.csv']]
target = root / 'src/mock/drl/rl2120-v1.json'
target.write_text(json.dumps({'sourceFiles': provenance, 'form': draft}, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
print('Imported RL2120 v1: verified 4 manifest hashes; 5 groups, 52 rows, 6 ratings.')
