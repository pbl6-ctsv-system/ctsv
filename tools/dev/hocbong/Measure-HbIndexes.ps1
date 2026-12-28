# HB-PERF-05. Synthetic workloads only. No persistent objects or application writes.
[CmdletBinding()]
param([Parameter(Mandatory)][ValidateRange(1,65535)][int]$Port,
      [ValidateRange(3,15)][int]$Samples=5)
$ErrorActionPreference='Stop'
$db='ctsv_hocbong_nctdt07_fresh_test'
$conn=[System.Data.SqlClient.SqlConnection]::new("Server=tcp:127.0.0.1,$Port;Database=$db;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Pooling=False;Application Name=HB-PERF-05")
try {
 $conn.Open()
 $cmd=$conn.CreateCommand()
 $cmd.CommandTimeout=60
 function Invoke-HbIndexSql([string]$Sql) {
  $cmd.CommandText=$Sql
  [void]$cmd.ExecuteNonQuery()
 }
 Invoke-HbIndexSql @'
IF DB_NAME()<>N'ctsv_hocbong_nctdt07_fresh_test' OR @@SERVICENAME<>N'DEV2022' THROW 51000,'Unexpected target',1;
SET NOCOUNT ON;
WITH d(n) AS (SELECT * FROM (VALUES(0),(1),(2),(3),(4),(5),(6),(7),(8),(9)) v(n))
SELECT TOP (33000) ROW_NUMBER() OVER(ORDER BY (SELECT NULL)) id INTO #nums FROM d a,d b,d c,d e,d f;
CREATE TABLE #apps(id bigint PRIMARY KEY,thong_bao_tt_id bigint,sinh_vien_id bigint,ma_sv nvarchar(64),ten_hb nvarchar(200),trang_thai varchar(16),nop_luc datetimeoffset,
 UNIQUE(thong_bao_tt_id,sinh_vien_id), UNIQUE(thong_bao_tt_id,ma_sv));
CREATE INDEX app_own ON #apps(sinh_vien_id,id DESC);
CREATE TABLE #ledger(id bigint PRIMARY KEY,ma_sv nvarchar(64) COLLATE Latin1_General_100_BIN2,nam_hoc varchar(9),ten_hb nvarchar(200),so_tien_da_nhan decimal(19,0),ghi_nhan_luc datetimeoffset,xac_nhan_luc datetimeoffset,trang_thai_xac_nhan varchar(16));
CREATE INDEX student_year ON #ledger(ma_sv,nam_hoc,ghi_nhan_luc,id);
CREATE TABLE #results(id bigint PRIMARY KEY,lan_xet_id bigint,generation bigint,khoa_hoc_id bigint,nhom_ctdt_id bigint,thu_tu_hien_thi int,thu_hang int,trang_thai varchar(16),hoc_ky_id bigint,sinh_vien_id bigint);
CREATE INDEX configured_group ON #results(lan_xet_id,generation,nhom_ctdt_id,id);
CREATE INDEX student_period ON #results(hoc_ky_id,sinh_vien_id,lan_xet_id,generation);
CREATE UNIQUE INDEX position_idx ON #results(lan_xet_id,generation,khoa_hoc_id,nhom_ctdt_id,thu_tu_hien_thi) WHERE thu_tu_hien_thi IS NOT NULL;
CREATE UNIQUE INDEX rank_idx ON #results(lan_xet_id,generation,khoa_hoc_id,nhom_ctdt_id,thu_hang) WHERE thu_hang IS NOT NULL;
'@
 $writes=[ordered]@{
 apps="INSERT #apps SELECT id,id%100,id,CONCAT('10',id),CONCAT(N'Hoc bong ',id%100),'DA_NOP',DATEADD(second,id,'20250101') FROM #nums"
 ledger="INSERT #ledger SELECT id,CONCAT('10',id),CONCAT(2020+id%5,'-',2021+id%5),CONCAT(N'Hoc bong ',id%101),5000000,DATEADD(second,id,'20250101'),'20250101','DA_XAC_NHAN' FROM #nums"
 results="INSERT #results SELECT id,1,2,1,(id-1)/300+1,(id-1)%300+1,CASE WHEN id%2=1 THEN (id-1)%300/2+1 END,IIF(id%2=1,'DAT','KHONG_DAT'),1,id FROM #nums"
 }
 foreach($q in $writes.Values){Invoke-HbIndexSql "$q WHERE id<=30000"}
 $a=" FROM #apps WHERE thong_bao_tt_id=13"
 $l=" FROM #ledger WHERE trang_thai_xac_nhan='DA_XAC_NHAN' AND ghi_nhan_luc<='20270101' AND xac_nhan_luc<='20270101'"
 $y="$l AND nam_hoc='2024-2025'"
 $r=" FROM #results WHERE lan_xet_id=1 AND generation=2 AND thu_tu_hien_thi IS NOT NULL"
 $queries=[ordered]@{
  AppPage="SELECT * $a ORDER BY id DESC OFFSET 0 ROWS FETCH NEXT 20 ROWS ONLY"
  AppDeep="SELECT * $a ORDER BY id DESC OFFSET 280 ROWS FETCH NEXT 20 ROWS ONLY"
  AppCount="SELECT COUNT_BIG(*) $a"
  AppSearch="SELECT COUNT_BIG(*) $a AND (CHARINDEX(N'312',ma_sv)>0 OR CHARINDEX(N'312',ten_hb)>0)"
  LedgerYear="SELECT * $y ORDER BY ghi_nhan_luc DESC,id DESC OFFSET 0 ROWS FETCH NEXT 20 ROWS ONLY"
  LedgerDeep="SELECT * $y ORDER BY ghi_nhan_luc DESC,id DESC OFFSET 5980 ROWS FETCH NEXT 20 ROWS ONLY"
  LedgerIds="SELECT id $y ORDER BY ghi_nhan_luc DESC,id DESC OFFSET 5980 ROWS FETCH NEXT 20 ROWS ONLY"
  AppIds="SELECT id $a ORDER BY id DESC OFFSET 280 ROWS FETCH NEXT 20 ROWS ONLY"
  LedgerCount="SELECT COUNT_BIG(*) $y"
  LedgerSearch="SELECT COUNT_BIG(*) $y AND (CHARINDEX(N'312',ma_sv COLLATE Vietnamese_100_CI_AS_SC)>0 OR CHARINDEX(N'312',ten_hb)>0)"
  LedgerAll="SELECT * $l ORDER BY ghi_nhan_luc DESC,id DESC OFFSET 0 ROWS FETCH NEXT 20 ROWS ONLY"
  LedgerOwn="SELECT SUM(so_tien_da_nhan) $y AND ma_sv=N'101234'"
  ResultDeep="SELECT id,thu_hang $r ORDER BY khoa_hoc_id,nhom_ctdt_id,thu_tu_hien_thi OFFSET 29980 ROWS FETCH NEXT 20 ROWS ONLY"
  ResultRank="SELECT id,thu_hang FROM #results WHERE lan_xet_id=1 AND generation=2 AND thu_hang IS NOT NULL AND khoa_hoc_id=1 AND nhom_ctdt_id=50 ORDER BY thu_hang OFFSET 100 ROWS FETCH NEXT 20 ROWS ONLY"
  ResultCount="SELECT COUNT_BIG(*) $r AND trang_thai='DAT'"
  ResultGroup="SELECT id,thu_hang $r AND khoa_hoc_id=1 AND nhom_ctdt_id=50 AND trang_thai='DAT' ORDER BY khoa_hoc_id,nhom_ctdt_id,thu_hang OFFSET 100 ROWS FETCH NEXT 20 ROWS ONLY"
 }
 $expected=@{}
 foreach($variant in 'base','trial','ordered'){
  if($variant -eq 'trial'){
   Invoke-HbIndexSql @'
CREATE INDEX notice_page ON #apps(thong_bao_tt_id,id DESC);
CREATE INDEX year_page ON #ledger(nam_hoc,ghi_nhan_luc DESC,id DESC) INCLUDE(xac_nhan_luc) WHERE trang_thai_xac_nhan='DA_XAC_NHAN';
DROP INDEX position_idx ON #results;
CREATE UNIQUE INDEX result_cover ON #results(lan_xet_id,generation,khoa_hoc_id,nhom_ctdt_id,thu_tu_hien_thi) INCLUDE(thu_hang,trang_thai) WHERE thu_tu_hien_thi IS NOT NULL;
'@
  }
  if($variant -eq 'ordered'){
   Invoke-HbIndexSql "DROP INDEX year_page ON #ledger; CREATE INDEX time_page ON #ledger(ghi_nhan_luc DESC,id DESC) INCLUDE(nam_hoc,xac_nhan_luc) WHERE trang_thai_xac_nhan='DA_XAC_NHAN'"
  }
  foreach($table in $writes.Keys){
   Invoke-HbIndexSql "UPDATE STATISTICS #$table WITH FULLSCAN"
   $cmd.CommandText="SELECT COALESCE(SUM(used_page_count),0)*8 FROM tempdb.sys.dm_db_partition_stats WHERE object_id=OBJECT_ID('tempdb..#$table')"
   Write-Verbose "$variant $table KiB=$($cmd.ExecuteScalar())" -Verbose
  }
  foreach($key in $queries.Keys){
   if($variant -eq 'ordered' -and $key -notlike 'Ledger*'){continue}
   $sql=$queries[$key]
   Invoke-HbIndexSql $sql
   $times=foreach($i in 1..$Samples){
    $sw=[Diagnostics.Stopwatch]::StartNew()
    Invoke-HbIndexSql $sql
    $sw.Elapsed.TotalMilliseconds
   }
   $cmd.CommandText="SET STATISTICS XML ON; $sql; SET STATISTICS XML OFF;"
   $reader=$cmd.ExecuteReader()
   try{
    $values=while($reader.Read()){$reader.GetValue(0)}
    if(!$reader.NextResult() -or !$reader.Read()){throw "No plan $key"}
    [xml]$plan=$reader.GetString(0)
   }finally{$reader.Dispose()}
   if($variant -eq 'base'){$expected[$key]=$values -join ','}
   elseif($expected[$key] -ne ($values -join ',')){throw "Mismatch $key"}
   if($key -eq 'LedgerIds' -and ($values -join ',') -ne $expected['LedgerDeep']){throw 'Ledger IDs'}
   if($key -eq 'AppIds' -and ($values -join ',') -ne $expected['AppDeep']){throw 'App IDs'}
   if($key -eq 'ResultGroup' -and ($values -join ',') -ne $expected['ResultRank']){throw 'Rank IDs'}
   $reads=($plan.SelectNodes('//*[@ActualLogicalReads]') | Measure-Object -Property ActualLogicalReads -Sum).Sum
   $sort=$plan.SelectNodes('//*[@PhysicalOp="Sort"]').Count
   $spill=$plan.SelectNodes('//*[local-name()="SpillToTempDb"]').Count
   $indexes=($plan.SelectNodes('//*[@Index]') | ForEach-Object {$_.GetAttribute('Index')} | Sort-Object -Unique) -join ','
   "$variant $key reads=$reads medianMs=$([Math]::Round(($times | Sort-Object)[[int][Math]::Floor($Samples/2)],3)) sort=$sort spill=$spill $indexes"
  }
 }
 foreach($variant in 'ordered','trial','base'){
  if($variant -eq 'trial'){Invoke-HbIndexSql 'DROP INDEX time_page ON #ledger; CREATE INDEX year_page ON #ledger(nam_hoc,ghi_nhan_luc DESC,id DESC) INCLUDE(xac_nhan_luc) WHERE trang_thai_xac_nhan=''DA_XAC_NHAN'''}
  if($variant -eq 'base'){
   Invoke-HbIndexSql @'
DROP INDEX notice_page ON #apps;
DROP INDEX year_page ON #ledger;
DROP INDEX result_cover ON #results;
CREATE UNIQUE INDEX position_idx ON #results(lan_xet_id,generation,khoa_hoc_id,nhom_ctdt_id,thu_tu_hien_thi) WHERE thu_tu_hien_thi IS NOT NULL;
'@
  }
  foreach($table in $writes.Keys){
   if($variant -eq 'ordered' -and $table -ne 'ledger'){continue}
   $times=foreach($i in 1..$Samples){
    Invoke-HbIndexSql 'BEGIN TRANSACTION'
    try{
     $sw=[Diagnostics.Stopwatch]::StartNew()
     Invoke-HbIndexSql "$($writes[$table]) WHERE id>30000"
     $sw.Elapsed.TotalMilliseconds
    }finally{Invoke-HbIndexSql 'ROLLBACK'}
   }
   "$variant insert3000 $table medianMs=$([Math]::Round(($times | Sort-Object)[[int][Math]::Floor($Samples/2)],3))"
  }
 }
}finally{$conn.Dispose()}
