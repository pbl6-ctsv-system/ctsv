#requires -Version 7.4
param([Parameter(Mandatory)][ValidateSet('small','large')][string]$Scale,
      [Parameter(Mandatory)][ValidateSet('init','wake','schema','seed','admin','start','verify','delta','offline','stop','status','backup')][string]$Task,
      [switch]$AcceptSql2022DeveloperEula)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
Push-Location "$PSScriptRoot/.."
try {
$root="D:/PBL6-Deployment/s3/$Scale"
$p="$root/integration"
$project="ctsv-d2-s3$Scale"
$c="$project-sqlserver-1"
$dk=@('--context','desktop-linux')
& ./scripts/check-d2-path.ps1 $p
if($Task -eq 'init'){
    if(!$AcceptSql2022DeveloperEula -or (Test-Path $root) -or
       (docker @dk ps -aq --filter "name=$project") -or
       (docker @dk volume ls -q --filter "name=$project") -or
       (docker @dk network ls -q --filter "name=$project")){throw 'Need explicit EULA acceptance and unused S3 resources'}
    ./scripts/new-d2-local.ps1 integration $p -AcceptSql2022DeveloperEula
    ./scripts/new-d3-local.ps1 integration $root
    ./scripts/new-d4-local.ps1 $root
}
if(!(Get-Acl $p).AreAccessRulesProtected){throw 'Expected protected S3 secrets'}
$env:RUNTIME_ROOT=$p
$env:CTSV_IMAGE='ctsv-s3/api:4393f448'
$env:DAOTAO_IMAGE='ctsv-d8/daotao:local-7b799830db2e-aff17c12e7bc'
$dc=$dk+@('compose','-p',$project,'--env-file',"$p/project.env",'--env-file',"$p/d3.env",
    '-f','compose.db.yaml','-f','compose.app.yaml','-f','compose.local.yaml','-f','compose.d4.yaml','-f','s3/isolated.yaml','--profile','sync')
$model=docker @dc config --format json|ConvertFrom-Json
if($model.name -cne $project -or !$model.networks.data.internal -or !$model.networks.web.internal -or
   $model.volumes.'sql-data'.name -cne "${project}_sql-data" -or
   $model.services.sqlserver.ports -or $model.services.'ctsv-api'.ports -or $model.services.'daotao-api'.ports -or
   $model.services.'ctsv-api'.image -cne $env:CTSV_IMAGE -or $model.services.'daotao-api'.image -cne $env:DAOTAO_IMAGE){throw 'Invalid topology'}
$up=@('up','-d','--no-deps','--no-build','--pull','never')
if($Task -eq 'init'){docker @dc @up --wait --wait-timeout 150 sqlserver}
$id=docker @dk inspect --format '{{index .Config.Labels "com.docker.compose.project"}} {{range .Mounts}}{{if eq .Destination "/var/opt/mssql"}}{{.Name}}{{end}}{{end}} {{len .HostConfig.PortBindings}}' $c
if($id -cne "$project ${project}_sql-data 0"){throw 'Unexpected SQL mount or ports'}
$argsD2=@{Mode='integration';Root=$root;S3Scale=$Scale}
if($Task -eq 'wake'){
    docker @dk start $c
    for($i=0;$i -lt 60;$i++){
        if((docker @dk inspect --format '{{.State.Health.Status}}' $c) -eq 'healthy'){break}
        Start-Sleep 2
    }
}
if($Task -eq 'stop'){
    docker @dc stop -t 60 ctsv-api daotao-api
    $PSNativeCommandUseErrorActionPreference=$false
    'SHUTDOWN;' | docker @dk exec -i $c sh -c 'export SQLCMDPASSWORD="$MSSQL_SA_PASSWORD" SSL_CERT_FILE=/run/ctsv/sql-ca.crt; exec /opt/mssql-tools18/bin/sqlcmd -S tcp:sqlserver,1433 -N -U sa -b -l 5'
    for($i=0;$i -lt 30;$i++){
        if((docker @dk inspect --format '{{.State.Running}}' $c) -eq 'false'){break}
        Start-Sleep 2
    }
    if($i -eq 30 -or !(docker @dk logs --tail 120 $c 2>&1|Select-String 'Server shut down by request')){throw 'SQL shutdown not confirmed'}
    "$project stopped, SQL shutdown confirmed"
    return
}
./scripts/d2-sql.ps1 @argsD2 -Task status
if($Task -in 'init','wake','status'){return}
function Invoke-S3Query([string]$db,[string]$sql){
    $cmd='export SQLCMDPASSWORD="$MSSQL_SA_PASSWORD" SSL_CERT_FILE=/run/ctsv/sql-ca.crt; exec /opt/mssql-tools18/bin/sqlcmd -S tcp:sqlserver,1433 -N -U sa -b -l 5 -t 300 -W -d '+$db+' -v Scale='+$Scale
    $sql | docker @dk exec -i $c sh -c $cmd
}
$dbs='sis_demo','ctsv_demo'
if($Task -eq 'schema'){
    ./scripts/d2-sql.ps1 @argsD2 -Task bootstrap
    foreach($db in $dbs){
        Invoke-S3Query $db "IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=DB_NAME()) THROW 52501,'Wrong DB',1;
        IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'S3Scale') AND NOT EXISTS (SELECT 1 FROM sys.tables WHERE is_ms_shipped=0) EXEC sys.sp_addextendedproperty @name=N'S3Scale',@value=N'$Scale';"
    }
}
foreach($db in $dbs){
    Invoke-S3Query $db "IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'S3Scale' AND CONVERT(sysname,value)=N'$Scale') THROW 52502,'Wrong scale',1;"
}
switch($Task){
    schema {
        foreach($db in $dbs){./scripts/d2-java.ps1 @argsD2 -Database $db -Task migrate}
        ./scripts/d2-sql.ps1 @argsD2 -Task bootstrap
        foreach($db in $dbs){
            foreach($step in 'validate','hibernate'){./scripts/d2-java.ps1 @argsD2 -Task $step -Database $db}
            ./scripts/d2-sql.ps1 @argsD2 -Task verify -Database $db
        }
        Invoke-S3Query ctsv_demo (Get-Content ./d4/source.sql -Raw)
    }
    seed {
        ./s3/seed-test.ps1
        Invoke-S3Query sis_demo (Get-Content ./s3/seed.sql -Raw)
    }
    admin {
        Invoke-S3Query ctsv_demo "IF EXISTS(SELECT 1 FROM dbo.nguoi_dung) THROW 52503,'Already initialized',1;"
        docker @dc @up daotao-api
        docker @dc -f compose.bootstrap.yaml @up ctsv-api
    }
    start {
        docker @dc @up daotao-api
        docker @dc @up --force-recreate ctsv-api
    }
    verify {Invoke-S3Query ctsv_demo (Get-Content ./s3/verify.sql -Raw)}
    backup {
        docker @dk exec $c mkdir -p /var/opt/mssql/backup
        foreach($db in $dbs){./scripts/d2-sql.ps1 @argsD2 -Task backup -Database $db}
    }
    delta {
        Invoke-S3Query sis_demo "SET XACT_ABORT ON; BEGIN TRAN;
          UPDATE dbo.QuocTich SET TenQuocTich=N'S3 Nation B' WHERE QuocTichID=1 AND MaQuocTich='S3QT01' AND TenQuocTich=N'S3 Nation A';
          IF @@ROWCOUNT<>1 THROW 52504,'Unexpected delta state',1;
          COMMIT; SELECT CHANGE_TRACKING_CURRENT_VERSION() AS version;"
    }
    offline {docker @dc stop daotao-api}
}
} finally { Pop-Location }
