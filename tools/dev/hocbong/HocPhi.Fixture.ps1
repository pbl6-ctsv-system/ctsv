#requires -Version 7.0
[CmdletBinding()]param([switch]$Apply)
# Only creates an owned SYN workbook in DEV home. Never reads the owner's Excel/CSV.
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$taskRoot=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../../..'))
. (Join-Path $taskRoot 'tools/dev/Dev.Common.ps1')
$taskHome=Get-DevHome $taskRoot;$taskConfig=Read-DevConfig $taskHome
if([IO.Path]::GetFullPath($taskConfig.Root) -cne $taskRoot){throw 'DEV checkout/config mismatch'}
if(-not $Apply){'PLAN ONLY: creates SYN8810 A/B tuition workbook, A=0/B=1234567.8901234567. No DB/CSV/account writes.';return}
$parts=[ordered]@{
 '[Content_Types].xml'='<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>'
 '_rels/.rels'='<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>'
 'xl/workbook.xml'='<?xml version="1.0" encoding="UTF-8"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets></workbook>'
 'xl/_rels/workbook.xml.rels'='<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>'
 'xl/worksheets/sheet1.xml'='<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>MaSinhVien</t></is></c><c r="B1" t="inlineStr"><is><t>MaHocKy</t></is></c><c r="C1" t="inlineStr"><is><t>HocPhiDaNop</t></is></c></row><row r="2"><c r="A2" t="inlineStr"><is><t>SYN-HB-V05-20261130-SV-A</t></is></c><c r="B2"><v>881</v></c><c r="C2"><v>0</v></c></row><row r="3"><c r="A3" t="inlineStr"><is><t>SYN-HB-V05-20261130-SV-B</t></is></c><c r="B3"><v>881</v></c><c r="C3" t="inlineStr"><is><t>1234567.8901234567</t></is></c></row></sheetData></worksheet>'
}
$memory=[IO.MemoryStream]::new()
try{
 $zip=[IO.Compression.ZipArchive]::new($memory,[IO.Compression.ZipArchiveMode]::Create,$true)
 try{foreach($name in $parts.Keys){$entry=$zip.CreateEntry($name,[IO.Compression.CompressionLevel]::Optimal);$entry.LastWriteTime=[DateTimeOffset]::Parse('2026-12-01T00:00:00+00:00');$stream=$entry.Open();try{$bytes=[Text.Encoding]::UTF8.GetBytes($parts[$name]);$stream.Write($bytes,0,$bytes.Length)}finally{$stream.Dispose()}}}finally{$zip.Dispose()}
 $content=$memory.ToArray();$expected=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($content))
 $path=Join-Path $taskHome 'hocbong-t044-synthetic.xlsx'
 if(Test-Path $path){if((Get-FileHash -LiteralPath $path).Hash -cne $expected){throw 'Owned SYN workbook differs; do not overwrite'}}else{[IO.File]::WriteAllBytes($path,$content)}
 'Owned SYN workbook ready; bytes reused unchanged. No DB/CSV/account writes.'
}finally{$memory.Dispose()}
