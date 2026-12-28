# Dot-source from ctsv/deploy in a dedicated PowerShell 7.4+ shell.
param([Parameter(Mandatory)][ValidateSet('d7pair','d7solo')][string]$Target,
      [string]$Root='D:/PBL6-Deployment/d2')
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
if ((Get-Location).Path -ne (Resolve-Path "$PSScriptRoot/..").Path) {throw 'Run in deploy'}
$pair=$Target -eq 'd7pair'
$mode=if($pair){'integration'}else{'standalone'}
$runtime=Join-Path $Root $mode
& "$PSScriptRoot/check-d2-path.ps1" $runtime
$env:RUNTIME_ROOT=(Resolve-Path $runtime).Path.Replace('\','/')
$env:D7_ROOT=(Resolve-Path $Root).Path
$project="ctsv-d2-$Target"
$env:DEPLOY_PROJECT=$project
$env:D7_TARGET=$Target
$env:D7_PREFIX=if($pair){'172.30.56'}else{'172.30.57'}
$dk=@('--context','desktop-linux')
$d7=$dk+@('compose','-p',$project,'--env-file',"$runtime/project.env",'--env-file',"$runtime/d3.env",
    '-f','compose.db.yaml','-f','compose.app.yaml')
if($pair){$d7+=@('--env-file',"$runtime/d4.env",'-f','compose.local.yaml','-f','compose.d4.yaml','--profile','sync')}
$d7+=@('-f','compose.d5.yaml','-f','compose.d7.yaml')
$model=docker @d7 config --format json | ConvertFrom-Json
$api=$model.services.'ctsv-api'
if($model.name -ne $project -or $api.environment.CTSV_DEPLOY_PROJECT -ne $project -or
    $model.volumes.'sql-data'.name -ne "${project}_sql-data" -or
    $model.services.sqlserver.ports -or $api.ports -or
    ($model.services.'ctsv-web'.ports|Where-Object host_ip -ne '127.0.0.1') -or
    !$model.networks.data.internal -or !$model.networks.proxy.internal -or
    $api.environment.CTSV_SYNC_ENABLED -ne $pair.ToString() -or
    (!$pair -and ($model.services.'daotao-api' -or $api.environment.CTSV_SYNC_BASEURL -or
        ($api.volumes|Where-Object target -like '*sis-trust*')))){throw 'Unexpected restore topology'}
Remove-Variable model,api
$up=@('up','-d','--no-deps','--no-build','--pull','never')
$c="$project-sqlserver-1"
"$project configuration OK"
