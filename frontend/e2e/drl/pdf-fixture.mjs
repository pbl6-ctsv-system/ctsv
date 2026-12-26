export function pdfBytes(label, twoPages = false, table = false) {
  const objects = [
    '<< /Type /Catalog /Pages 2 0 R >>',
    '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>',
    '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>',
  ];
  const stream = table ? [
    'BT /F1 15 Tf 105 780 Td (BANG TONG HOP KET QUA REN LUYEN) Tj ET',
    'BT /F1 10 Tf 190 754 Td (DU LIEU KIEM THU - ' + label + ') Tj ET',
    '0.5 w 40 96 515 624 re S',
    ...[85,190,390,450].map(x => x+' 96 m '+x+' 720 l S'),
    ...Array.from({length:26},(_,i)=>{
      const y=720-24*i;
      const cells=i ? [i,'SV'+String(i).padStart(3,'0'),'Sinh vien '+i,80+i%8,'Tot']
        : ['STT','MSSV','Ho va ten','Diem','Xep loai'];
      return ['40 '+y+' m 555 '+y+' l S',...cells.map((cell,j)=>
        'BT /F1 11 Tf '+[50,95,200,400,460][j]+' '+(y-16)+' Td ('+cell+') Tj ET')].join('\n');
    }),
  ].join('\n') : 'BT /F1 18 Tf 40 500 Td (' + label + ') Tj ET';
  objects.push('<< /Length ' + Buffer.byteLength(stream) + ' >>\nstream\n' + stream + '\nendstream');
  if (twoPages) {
    objects[1] = '<< /Type /Pages /Kids [3 0 R 6 0 R] /Count 2 >>';
    objects.push(objects[2]);
  }
  let text = '%PDF-1.4\n';
  const offsets = [];
  for (const [index, object] of objects.entries()) {
    offsets.push(Buffer.byteLength(text));
    text += (index + 1) + ' 0 obj\n' + object + '\nendobj\n';
  }
  const xref = Buffer.byteLength(text);
  text += 'xref\n0 ' + (objects.length + 1) + '\n0000000000 65535 f \n'
    + offsets.map(offset => String(offset).padStart(10, '0') + ' 00000 n \n').join('')
    + 'trailer\n<< /Size ' + (objects.length + 1) + ' /Root 1 0 R >>\nstartxref\n' + xref + '\n%%EOF\n';
  return Buffer.from(text);
}
