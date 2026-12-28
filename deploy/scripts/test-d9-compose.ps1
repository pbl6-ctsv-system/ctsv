#requires -Version 7.4
# Render only. Use no service credentials or real domain.
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
Set-Location "$PSScriptRoot/.."
$env:DEPLOY_PROJECT='ctsv-aws-demo'
$env:DB_PRIVATE_IP='10.20.1.7'
$env:SQL_HOST='sqlserver'
$env:WEB_HOST='demo.example.org'
$env:WEB_IMAGE='ghcr.io/fixture/web@sha256:'+('1'*64)
$env:CTSV_IMAGE='ghcr.io/fixture/api@sha256:'+('2'*64)
$env:AUTH_ISSUER='https://issuer.ctsv.home.arpa'
$env:SOURCE_CODE='SIMULATED'
$env:SQL_IMAGE=((Get-Content .env.example | Where-Object {$_ -match '^SQL_IMAGE='}) -split '=',2)[1]
function Read-Topology($role){
    docker compose --env-file .env.example -f "compose.$role.yaml" -f "compose.aws-$role.yaml" config --no-env-resolution --format json | ConvertFrom-Json
}
$directory=[IO.Directory]::CreateTempSubdirectory('ctsv-d9-')
$previousRoot=$env:RUNTIME_ROOT
try {
    # Some Compose releases stat required env files even with --no-env-resolution.
    $env:RUNTIME_ROOT=$directory.FullName.Replace('\','/')
    foreach($name in 'ctsv.env','sqlserver.env'){
        New-Item -ItemType File -Path (Join-Path $directory.FullName $name) | Out-Null
    }
    $app=Read-Topology app
    $db=Read-Topology db
    $env:SOURCE_CODE='DEV-SIS-SYNC'
    $env:AUTH_ISSUER="https://$env:WEB_HOST"
    $snapshot=docker compose --env-file .env.example -p ctsv-snapshot-app -f compose.app.yaml -f compose.aws-snapshot.yaml config --no-env-resolution --format json | ConvertFrom-Json
    $env:WEB_HOST='localhost'
    $env:AUTH_ISSUER='https://localhost:9543'
    $tunnel=docker compose --env-file .env.example -p ctsv-tunnel-app -f compose.app.yaml -f compose.aws-snapshot.yaml -f compose.tunnel.yaml config --no-env-resolution --format json | ConvertFrom-Json
} finally {
    $env:RUNTIME_ROOT=$previousRoot
    foreach($name in 'ctsv.env','sqlserver.env'){
        [IO.File]::Delete((Join-Path $directory.FullName $name))
    }
    $directory.Delete()
}
$api=$app.services.'ctsv-api'
$web=$app.services.'ctsv-web'
if($app.name -ne 'ctsv-aws-demo' -or @($app.services.psobject.Properties).Count -ne 2 -or
   $api.ports -or $api.environment.CTSV_DEPLOY_PROJECT -ne $app.name -or
   $web.depends_on.'ctsv-api'.condition -ne 'service_healthy' -or
   $api.healthcheck.test[-1] -notmatch '/internal/ready' -or
   $api.environment.CTSV_DEPLOY_PROXY_IP -ne $web.networks.web.ipv4_address -or
   $api.extra_hosts -notcontains 'sqlserver=10.20.1.7' -or
   $api.environment.SPRING_DATASOURCE_URL -notlike 'jdbc:sqlserver://sqlserver:1433;databaseName=ctsv_demo;encrypt=true;trustServerCertificate=false;*' -or
   $api.environment.CTSV_SYNC_ENABLED -ne 'false' -or $api.environment.CTSV_SYNC_BASEURL -or
   $api.environment.CTSV_DEPLOY_DEMOFILES -ne 'true' -or $api.volumes.target -notcontains '/state/demo-files' -or
   ($web.ports.published -join ',') -ne '80,443' -or
   !($web.volumes|Where-Object {$_.target -eq '/etc/caddy/Caddyfile' -and $_.read_only -and $_.source.EndsWith('Caddyfile.aws')})){
    throw 'Unexpected app topology'
}
$sql=$db.services.sqlserver
if($db.name -ne 'ctsv-aws-db' -or @($db.services.psobject.Properties).Count -ne 1 -or
   $sql.healthcheck.test[-1] -notmatch 'APPLOCK_MODE' -or $sql.ports.Count -ne 1 -or $sql.ports.host_ip -ne $env:DB_PRIVATE_IP -or
   $sql.ports.published -ne '1433' -or $sql.ports.target -ne 1433 -or $sql.image -ne $env:SQL_IMAGE){
    throw 'Unexpected DB topology'
}
'App and private DB models OK'
$service=$snapshot.services.'ctsv-api'
$settings=$service.environment
if($snapshot.name -ne 'ctsv-snapshot-app' -or $snapshot.services.sqlserver -or
   $service.ports -or $service.extra_hosts -notcontains 'sqlserver=10.20.1.7' -or
   $settings.CTSV_DEPLOY_PROJECT -ne 'ctsv-standalone' -or
   $settings.CTSV_DEPLOY_PROXY_IP -ne $snapshot.services.'ctsv-web'.networks.web.ipv4_address -or
   $settings.CTSV_AUTH_ISSUER -ne $settings.CTSV_AUTH_ORIGINS -or
   $settings.CTSV_SHCN_PERSISTENCE_ENABLED -ne 'true' -or
   $settings.CTSV_SHCN_PHANCONGKHOA_SOURCECODE -ne 'DEV-SIS-SYNC' -or
   $settings.CTSV_SYNC_ENABLED -ne 'false' -or $settings.CTSV_DEPLOY_INTEGRATIONS -ne 'false' -or
   $settings.CTSV_DEPLOY_DEMOFILES -ne 'false' -or $snapshot.volumes.'demo-files'){
    throw 'Unexpected snapshot topology'
}
'Standalone snapshot model OK'
$localWeb=$tunnel.services.'ctsv-web'
$localApi=$tunnel.services.'ctsv-api'
if ($localWeb.ports.Count -ne 1 -or $localWeb.ports.host_ip -ne '127.0.0.1' -or
    $localWeb.ports.published -ne '9543' -or $localWeb.ports.target -ne 443 -or
    $localWeb.environment.WEB_HOST -ne 'localhost' -or $localApi.ports -or
    $localApi.environment.CTSV_AUTH_ORIGINS -ne 'https://localhost:9543' -or
    $localApi.environment.CTSV_AUTH_ISSUER -ne 'https://localhost:9543' -or
    !($localWeb.volumes | Where-Object {$_.target -eq '/etc/caddy/Caddyfile' -and $_.read_only -and $_.source.EndsWith('Caddyfile')})){
    throw 'Unexpected tunnel topology'
}
'Tunnel model OK'
