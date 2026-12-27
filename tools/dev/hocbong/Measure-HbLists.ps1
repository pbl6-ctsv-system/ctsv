# Isolated SQL workload. No application writes, migrations, cache flushes or DEV fallback.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateRange(1,65535)][int]$Port,
    [ValidateRange(2,30)][int]$Samples=5,
    [ValidateSet(1,2)][int]$Workers=1
)
$ErrorActionPreference='Stop'
$measure = {
    param($Port,$Samples,$Worker)
    $ErrorActionPreference='Stop'
    $db='ctsv_hocbong_nctdt07_fresh_test'
    $connection = [System.Data.SqlClient.SqlConnection]::new(
        "Server=tcp:127.0.0.1,$Port;Database=$db;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=45;Pooling=False;Application Name=HB-PERF-01")
    try {
        $connection.Open()
        $cmd=$connection.CreateCommand()
        $cmd.CommandTimeout=90
        $cmd.CommandText=@'
IF DB_NAME() <> N'ctsv_hocbong_nctdt07_fresh_test' OR @@SERVICENAME <> N'DEV2022'
    THROW 51000,'Wrong TEST instance',1;
SET NOCOUNT ON;
CREATE TABLE #hb(id bigint PRIMARY KEY, semester int, group_id int, name nvarchar(80), score decimal(6,3), stage int);
SELECT COUNT(*) FROM sys.tables WHERE name LIKE 'kkht[_]%' OR name LIKE 'hbtt[_]%';
'@
        $tables=$cmd.ExecuteScalar()
        Write-Verbose "Worker $Worker connected to TEST ($tables scholarship tables)" -Verbose
        $cmd.CommandText="SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet WHERE hoc_ky_foundation_id IS NOT NULL"
        $rounds=$cmd.ExecuteScalar()
        $cmd.CommandText="SELECT id, hoc_ky_foundation_id, so_dot, ten_dot FROM dbo.kkht_dot_xet WHERE hoc_ky_foundation_id IS NOT NULL ORDER BY id DESC OFFSET 0 ROWS FETCH NEXT 10 ROWS ONLY"
        $watch=[Diagnostics.Stopwatch]::StartNew()
        $reader=$cmd.ExecuteReader()
        try {$rows=0;while($reader.Read()){$rows++}} finally {$reader.Dispose()}
        Write-Verbose "TEST rounds: total=$rounds page=$rows selectMs=$($watch.Elapsed.TotalMilliseconds)" -Verbose
        $connection.StatisticsEnabled=$true
        foreach($n in 1000,10000,30000){
            $cmd.CommandText=@"
TRUNCATE TABLE #hb;
WITH digits(i) AS (SELECT * FROM (VALUES(0),(1),(2),(3),(4),(5),(6),(7),(8),(9)) d(i)),
seq AS (SELECT TOP ($n) ROW_NUMBER() OVER(ORDER BY (SELECT NULL)) i
 FROM digits a CROSS JOIN digits b CROSS JOIN digits c CROSS JOIN digits d CROSS JOIN digits e)
INSERT #hb SELECT i, i%6, CASE WHEN i%3=0 THEN 1 ELSE i%73+2 END,
 CONCAT(CASE WHEN i%4=0 THEN N'Nguyen' ELSE N'SYN' END,i),
 CASE WHEN i%17<>0 THEN (i%101)/10.0 END,i%8 FROM seq OPTION (MAXDOP 1);
"@
            [void]$cmd.ExecuteNonQuery()
            $middle=[int]($n/2)
            $last=$n-20
            $cases=[ordered]@{
                first='ORDER BY id DESC OFFSET 0 ROWS FETCH NEXT 20 ROWS ONLY'
                middle="ORDER BY id DESC OFFSET $middle ROWS FETCH NEXT 20 ROWS ONLY"
                last="ORDER BY id DESC OFFSET $last ROWS FETCH NEXT 20 ROWS ONLY"
                none='WHERE id=-1'
                search="WHERE CHARINDEX(N'Nguyen',name)>0 ORDER BY id DESC OFFSET 0 ROWS FETCH NEXT 20 ROWS ONLY"
                scores='ORDER BY CASE WHEN score IS NULL THEN 1 ELSE 0 END,score DESC,id DESC OFFSET 0 ROWS FETCH NEXT 20 ROWS ONLY'
                detail='WHERE id=1'
                selection='WHERE group_id=1 AND id<=500 ORDER BY id'
                export='ORDER BY id'
            }
            foreach($case in $cases.Keys){
                $cmd.CommandText="SELECT id,semester,group_id,name,score,stage FROM #hb "+$cases[$case]
                for($sample=0;$sample -le $Samples;$sample++){
                    $connection.ResetStatistics()
                    $watch=[Diagnostics.Stopwatch]::StartNew()
                    $reader=$cmd.ExecuteReader()
                    try {$rows=0;while($reader.Read()){$rows++}} finally {$reader.Dispose()}
                    $watch.Stop()
                    $stats=$connection.RetrieveStatistics()
                    [pscustomobject]@{worker=$Worker;tables=$tables;n=$n;scenario=$case;sample=$sample;
                        ms=[math]::Round($watch.Elapsed.TotalMilliseconds,3);rows=$rows;bytes=$stats['BytesReceived'];trips=$stats['ServerRoundtrips']}
                }
            }
        }
    } finally {$connection.Dispose()}
}
if($Workers -eq 1){ & $measure $Port $Samples 1 }
else {
    $jobs=@()
    try {
        foreach($i in 1..$Workers){$jobs+=Start-Job -ScriptBlock $measure -ArgumentList $Port,$Samples,$i}
        $jobs | Receive-Job -Wait -ErrorAction Stop
    } finally {if($jobs){$jobs | Remove-Job -Force}}
}
