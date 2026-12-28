#requires -Version 7.4
param([Parameter(Mandatory)][ValidateSet('d7pair','d7solo')][string]$Target,
      [Parameter(Mandatory)][string]$Backup,
      [Parameter(Mandatory)][ValidatePattern('^[0-9A-Fa-f]{64}$')][string]$ManifestHash,
      [switch]$ResumePairBeforeLogin,
      [string]$Root='D:/PBL6-Deployment/d2')
. "$PSScriptRoot/d7-project.ps1" $Target $Root
& "$PSScriptRoot/check-d2-path.ps1" $Backup
if((Split-Path $Backup -Leaf) -notmatch '^backup-d6-\d{14}(-solo)?$' -or
    (Resolve-Path (Split-Path $Backup)).Path -ne (Resolve-Path $Root).Path -or
    (Get-FileHash "$Backup/manifest.txt").Hash -ne $ManifestHash){throw 'Expected pinned D2 snapshot'}
$files=@{}
foreach($line in Get-Content "$Backup/manifest.txt"){
    $hash,$path=$line -split '  ',2
    if($hash -notmatch '^[A-F0-9]{64}$' -or $path -match '\.\.' -or
        $path -notmatch '^(ctsv_demo\.bak|sis_demo\.bak|(demo-files|drl|hocbong|mghp)[\\/][\w.\\/-]+)$'){throw 'Unexpected manifest entry'}
    if(!$pair -and $path -eq 'sis_demo.bak'){continue}
    if((Get-FileHash -LiteralPath "$Backup/$path").Hash -ne $hash){throw 'Backup hash mismatch'}
    $files[$path]=$hash
}
if(!$files.ContainsKey('ctsv_demo.bak') -or ($pair -and !$files.ContainsKey('sis_demo.bak'))){
    throw 'Missing database in manifest'
}
foreach($dir in 'demo-files','drl','hocbong','mghp'){
    if(!(Test-Path "$Backup/$dir" -PathType Container)){throw 'Missing state directory'}
    & "$PSScriptRoot/check-d2-path.ps1" "$Backup/$dir"
    foreach($item in Get-ChildItem "$Backup/$dir" -Recurse -Force){
        if($item.LinkType -or (!$item.PSIsContainer -and !$files.ContainsKey([IO.Path]::GetRelativePath($Backup,$item.FullName)))){
            throw 'Unexpected state file'
        }
    }
}
$expected=docker @dk image inspect --format '{{.Id}}' ((Get-Content .env.example|Where-Object {$_ -match '^SQL_IMAGE='}).Split('=')[1])
$actual=docker @dk inspect --format '{{index .Config.Labels "com.docker.compose.project"}} {{.Image}} {{.State.Health.Status}} {{len .HostConfig.PortBindings}} {{range .Mounts}}{{if eq .Destination "/var/opt/mssql"}}{{.Name}}{{end}}{{end}}' $c
if($actual -ne "$project $expected healthy 0 ${project}_sql-data" -or
   (docker @dk network inspect --format '{{range .Containers}}{{.Name}}{{end}}' "${project}_data") -ne $c){
    throw 'Expected only isolated D7 SQL'
}
function Invoke-RestoreSql([string]$Script,[string]$Database='master',[string[]]$Keys=@()){
    $cmd='export SQLCMDPASSWORD="$MSSQL_SA_PASSWORD" SSL_CERT_FILE=/run/ctsv/sql-ca.crt; exec /opt/mssql-tools18/bin/sqlcmd -S tcp:sqlserver,1433 -N -U sa -b -l 5 -t 240 -W -d '+$Database
    $vars=foreach($key in $Keys){
        $file=($key -creplace '([a-z])([A-Z])','$1_$2').ToLowerInvariant()
        $line=Get-Content "$runtime/$file.env"|Where-Object {$_ -match '^D2_PASSWORD='}
        if([string]$line -cnotmatch '^D2_PASSWORD=(xX9![a-zA-Z0-9+/]{40})$'){throw 'Invalid D2 credential'}
        ':setvar '+$key+' "'+$Matches[1]+'"'
    }
    $PSNativeCommandUseErrorActionPreference=$false
    $output=(@($vars)+$Script -join [char]10) | docker @dk exec -i $c sh -c $cmd 2>&1
    if($LASTEXITCODE){$output|Where-Object {"$_" -match '^Msg [0-9]+,'};throw 'D7 SQL failed'}
    if(!$Keys.Count){$output}
}
Invoke-RestoreSql @'
DECLARE @rc int;
EXEC @rc=sys.sp_getapplock @Resource=N'D7-Readiness', @LockMode=N'Exclusive', @LockOwner=N'Session', @LockTimeout=500;
IF @rc<0 THROW 52707,'Missing SQL lock',1;
EXEC sys.sp_executesql N'SELECT 1 AS ready';
'@
if($ResumePairBeforeLogin){
    if(!$pair){throw 'Expected pair'}
    Invoke-RestoreSql @'
IF EXISTS(SELECT 1 FROM sys.databases WHERE database_id>4 AND name<>'ctsv_demo')
 OR EXISTS(SELECT 1 FROM sys.sql_logins WHERE name IN ('ctsv_runtime','ctsv_migrate'))
 OR (SELECT COUNT(*) FROM msdb.dbo.restorehistory)<>1
 OR NOT EXISTS(SELECT 1 FROM msdb.dbo.restorehistory WHERE destination_database_name='ctsv_demo')
 THROW 52708,'Not at pre-login boundary',1;
'@
}else{
    Invoke-RestoreSql "IF EXISTS(SELECT 1 FROM sys.databases WHERE database_id>4) THROW 52705,'Nonempty target',1;"
}
docker @dk exec $c mkdir -p /var/opt/mssql/backup
$dbs=@('ctsv_demo')
if($pair){$dbs+='sis_demo'}
foreach($db in $dbs){
    $file="/var/opt/mssql/backup/$db.bak"
    if(!$ResumePairBeforeLogin){docker @dk cp "$Backup/$db.bak" "${c}:$file"}
    if((docker @dk exec $c sha256sum $file).Split(' ')[0] -ne $files["$db.bak"]){throw 'Staged hash mismatch'}
}
if(!$ResumePairBeforeLogin){Invoke-RestoreSql (Get-Content sql/restore.sql -Raw)}
Invoke-RestoreSql (Get-Content sql/rebind.sql -Raw) master CtsvMigrate,CtsvRuntime
if($pair){Invoke-RestoreSql (Get-Content sql/d7-sis.sql -Raw) master SisMigrate,SisRuntime}
foreach($db in $dbs){Invoke-RestoreSql (Get-Content sql/verify.sql -Raw) $db}
Invoke-RestoreSql "IF EXISTS (SELECT 1 FROM dbo.RefreshToken WHERE ThuHoiLuc IS NULL AND SuDungLuc IS NULL AND HetHanLuc>SYSUTCDATETIME()) THROW 52706,'Active refresh tokens',1;" ctsv_demo
foreach($dir in 'demo-files','drl','hocbong','mghp'){
    $vol=if($dir -eq 'demo-files'){$dir}else{"$dir-state"}
    $volume="${project}_$vol"
    if((docker @dk volume inspect -f '{{index .Labels "com.docker.compose.project"}}' $volume) -ne $project){throw 'Wrong volume'}
    $source=(Resolve-Path "$Backup/$dir").Path
    docker @dk run --rm --network none --pull never --user 10001:10001 --entrypoint sh -v "${source}:/source:ro" -v "${volume}:/state/$dir" ctsv-d7/ctsv:local -ec 'cd "/state/$1"; test -z "$(ls -A)"; cp -R /source/. .; diff -qr /source . ' sh $dir
}
"$project restored and verified"
