# Isolated comparison. Writes only session temp tables on the approved TEST instance.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateRange(1,65535)][int]$Port,
    [ValidateRange(2,30)][int]$Samples=10
)
$ErrorActionPreference='Stop'
$db='ctsv_hocbong_nctdt07_fresh_test'
$connection=[System.Data.SqlClient.SqlConnection]::new(
    "Server=tcp:127.0.0.1,$Port;Database=$db;Integrated Security=True;Encrypt=True;TrustServerCertificate=True;Connect Timeout=45;Pooling=False;Application Name=HB-PERF-04")
try {
    $connection.Open()
    $cmd=$connection.CreateCommand()
    $cmd.CommandTimeout=90
    $cmd.CommandText=@'
IF DB_NAME()<>N'ctsv_hocbong_nctdt07_fresh_test' OR @@SERVICENAME<>N'DEV2022'
    THROW 51000,'Wrong TEST instance',1;
SET NOCOUNT ON;
CREATE TABLE #runs(id bigint PRIMARY KEY,generation bigint,published_generation bigint,ket_qua_cong_bo_json nvarchar(max),flat nvarchar(max));
CREATE TABLE #expected(id bigint PRIMARY KEY,grp int,pos int,eligible_rank int,amount decimal(19,2),flag bit);
CREATE TABLE #parsed(grp int,pos int,id bigint PRIMARY KEY);
CREATE TABLE #passed(grp int,eligible_rank int,id bigint PRIMARY KEY);
CREATE TABLE #ranked(run_id bigint,gen bigint,grp int,pos int,id bigint,eligible_rank int,
    PRIMARY KEY(run_id,gen,grp,pos),UNIQUE(run_id,gen,id));
SELECT COUNT_BIG(*) FROM dbo.kkht_lan_xet WHERE trang_thai='succeeded' AND published_generation=generation;
'@
    Write-Verbose "Completed runs on TEST: $($cmd.ExecuteScalar())" -Verbose
    $all=@'
SELECT CONVERT(int,g.[key])+1 grp,CONVERT(int,s.[key])+1 pos,CONVERT(bigint,s.value) id
FROM #runs l CROSS APPLY OPENJSON(l.ket_qua_cong_bo_json,'$.groups') g
CROSS APPLY OPENJSON(g.value,'$.resultIds') s
WHERE l.id=1 AND l.published_generation=l.generation AND l.generation=2
'@
    $eligible=$all.Replace('resultIds','eligibleResultIds').Replace(' pos,',' eligible_rank,')
    foreach($n in 1000,10000,30000){
        $cmd.CommandText=@"
TRUNCATE TABLE #expected;
TRUNCATE TABLE #ranked;
TRUNCATE TABLE #parsed;
TRUNCATE TABLE #passed;
TRUNCATE TABLE #runs;
WITH digits(i) AS (SELECT * FROM (VALUES(0),(1),(2),(3),(4),(5),(6),(7),(8),(9)) d(i)),
seq AS (SELECT TOP ($n) CONVERT(int,ROW_NUMBER() OVER(ORDER BY (SELECT NULL))) i
 FROM digits a CROSS JOIN digits b CROSS JOIN digits c CROSS JOIN digits d CROSS JOIN digits e)
INSERT #expected
SELECT 9007199254740993+($n-i),1+(i-1)/200,1+(i-1)%200,
 CASE WHEN (i-1)%200<120 AND (i-1)/200%5<>4 THEN 1+(i-1)%200 END,
 CASE WHEN i%97<>0 OR (i-1)/200%2=0 THEN 5000000 END,CASE WHEN i%11=0 THEN 1 ELSE 0 END FROM seq OPTION(MAXDOP 1);
DECLARE @manifest nvarchar(max),@flat nvarchar(max);
SELECT @manifest=(SELECT grp AS [fund.groupId],
 JSON_QUERY(CONCAT('[',STRING_AGG(CONVERT(nvarchar(max),id),',') WITHIN GROUP(ORDER BY pos),']')) AS resultIds,
 JSON_QUERY(CONCAT('[',STRING_AGG(CASE WHEN eligible_rank IS NOT NULL THEN CONVERT(nvarchar(max),id) END,',') WITHIN GROUP(ORDER BY pos),']')) AS eligibleResultIds
 FROM #expected GROUP BY grp ORDER BY grp FOR JSON PATH);
SELECT @flat=(SELECT id,eligible_rank AS [rank] FROM #expected WHERE eligible_rank IS NOT NULL ORDER BY grp,pos FOR JSON PATH);
INSERT #runs VALUES(1,2,2,CONCAT('{"formatVersion":2,"groups":',@manifest,'}'),@flat);
"@
        [void]$cmd.ExecuteNonQuery()
        # Simulate a write at completion, with both positions already known.
        $cmd.CommandText=@"
INSERT #ranked SELECT 1,2,grp,pos,id,eligible_rank FROM #expected OPTION(MAXDOP 1);

"@
        $timer=[Diagnostics.Stopwatch]::StartNew()
        [void]$cmd.ExecuteNonQuery()
        $timer.Stop()
        $build=$timer.Elapsed.TotalMilliseconds
        $cmd.CommandText=@"
INSERT #parsed $all OPTION(MAXDOP 1);
INSERT #passed $eligible OPTION(MAXDOP 1);
IF EXISTS(SELECT id,grp,pos FROM #expected EXCEPT SELECT id,grp,pos FROM #parsed)
OR EXISTS(SELECT id,grp,pos FROM #parsed EXCEPT SELECT id,grp,pos FROM #expected)
OR EXISTS(SELECT id,grp,eligible_rank FROM #expected WHERE eligible_rank IS NOT NULL EXCEPT SELECT id,grp,eligible_rank FROM #passed)
OR EXISTS(SELECT id,grp,eligible_rank FROM #passed EXCEPT SELECT id,grp,eligible_rank FROM #expected WHERE eligible_rank IS NOT NULL)
    THROW 51002,'JSON projection mismatch',1;
IF EXISTS(SELECT id,grp,pos,eligible_rank FROM #expected EXCEPT SELECT id,grp,pos,eligible_rank FROM #ranked)
OR EXISTS(SELECT id,grp,pos,eligible_rank FROM #ranked EXCEPT SELECT id,grp,pos,eligible_rank FROM #expected)
    THROW 51001,'Order, group or rank mismatch',1;
-- A missing amount makes a group's total unknown. No eligible student means zero.
IF EXISTS(
    SELECT grp,COUNT(eligible_rank),
       CASE WHEN COUNT(eligible_rank)=COUNT(CASE WHEN eligible_rank IS NOT NULL THEN amount END)
            THEN COALESCE(SUM(CASE WHEN eligible_rank IS NOT NULL THEN amount END),0) END
    FROM #expected GROUP BY grp
    EXCEPT
    SELECT a.grp,COUNT(e.id),
       CASE WHEN COUNT(e.id)=COUNT(k.amount) THEN COALESCE(SUM(k.amount),0) END
    FROM #parsed a LEFT JOIN #passed e ON e.id=a.id AND e.grp=a.grp
    LEFT JOIN #expected k ON k.id=e.id GROUP BY a.grp
) THROW 51003,'Eligible count or group total mismatch',1;
SELECT COUNT(*) FROM #expected WHERE eligible_rank IS NOT NULL;
"@
        $count=[int]$cmd.ExecuteScalar()
        $queries=[ordered]@{
            legacy="SELECT CONVERT(bigint,JSON_VALUE(s.value,'$.id')) id,CONVERT(int,JSON_VALUE(s.value,'$.rank')) eligible_rank,0 grp,CONVERT(int,s.[key]) pos FROM #runs l CROSS APPLY OPENJSON(l.flat) s WHERE l.id=1"
            direct="SELECT id,eligible_rank,grp,eligible_rank pos FROM ($eligible) e"
            indexed='SELECT id,eligible_rank,grp,pos FROM #ranked WHERE run_id=1 AND gen=2 AND eligible_rank IS NOT NULL'
        }
        foreach($case in 'first','last','warning'){
            $where=if($case -eq 'warning'){'WHERE k.flag=1'}else{''}
            $skip=if($case -eq 'last'){$count-20}else{0}
            $cmd.CommandText="SELECT id,eligible_rank,amount,COUNT_BIG(*) OVER() AS row_count FROM #expected k WHERE eligible_rank IS NOT NULL $(if($where){'AND k.flag=1'}) ORDER BY grp,pos OFFSET $skip ROWS FETCH NEXT 20 ROWS ONLY"
            $reference=[System.Data.DataTable]::new()
            $reader=$cmd.ExecuteReader()
            try {$reference.Load($reader)} finally {$reader.Dispose()}
            for($sample=0;$sample -le $Samples;$sample++){
                $modes=@($queries.Keys)
                for($i=0;$i -lt $modes.Length;$i++){
                    $mode=$modes[($i+$sample)%$modes.Length]
                    $cmd.CommandText="SELECT s.id,s.eligible_rank,k.amount,COUNT_BIG(*) OVER() AS row_count FROM ("+$queries[$mode]+") s JOIN #expected k ON k.id=s.id $where ORDER BY s.grp,s.pos OFFSET $skip ROWS FETCH NEXT 20 ROWS ONLY OPTION(MAXDOP 1)"
                    $timer=[Diagnostics.Stopwatch]::StartNew()
                    $reader=$cmd.ExecuteReader()
                    try {
                        $row=0
                        while($reader.Read()){
                            foreach($col in 0..3){
                                if(!$reader.GetValue($col).Equals($reference.Rows[$row][$col])){throw "Mismatch $mode $case row $row"}
                            }
                            $row++
                        }
                    } finally {$reader.Dispose()}
                    $timer.Stop()
                    if($row -ne $reference.Rows.Count){throw 'Page size mismatch'}
                    [pscustomobject]@{n=$n;mode=$mode;scenario=$case;sample=$sample;eligible=$count;rows=$row;
                        ms=[math]::Round($timer.Elapsed.TotalMilliseconds,3);buildMs=[math]::Round($build,3)}
                }
            }
        }
    }
} finally {$connection.Dispose()}
