#requires -Version 7.4
param([Parameter(Mandatory)][ValidateSet('integration','standalone')][string]$Mode,
      [Parameter(Mandatory)][ValidateSet('sis','ctsv','ready')][string]$Task,
      [string]$Root='D:\PBL6-Deployment\d2')
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
if ($Task -eq 'sis' -and $Mode -ne 'integration') { throw 'Integration only' }
$p=Join-Path $Root $Mode
& "$PSScriptRoot/check-d2-path.ps1" $p
$project="ctsv-d2-$Mode"
$dk=@('--context','desktop-linux')
$svc=if ($Task -eq 'sis') { 'daotao-api' } else { 'ctsv-api' }
$expected="ctsv-d3/$($svc.Replace('-api','')):local"
$id=docker @dk image inspect --format '{{.Id}}' $expected
$container="$project-$svc-1"
$identity=docker @dk inspect --format '{{index .Config.Labels "com.docker.compose.project"}} {{.Image}} {{.State.Running}} {{len .HostConfig.PortBindings}}' $container
if ($identity -ne "$project $id true 0") { throw 'Unexpected service identity, port or state' }
$out=[IO.Path]::GetFullPath("$PSScriptRoot/../../target/d3")
javac -encoding UTF-8 -d $out "$PSScriptRoot/../probes/D3Probe.java"
$net="${project}_data"
$cfg=ConvertFrom-StringData (Get-Content "$p/d3.env" -Raw)
$options=@()
if ($Task -eq 'sis') {
    $env:SIS_CT26_SERVICEKEYS_CTSV=(ConvertFrom-StringData (Get-Content "$p/daotao.env" -Raw)).SIS_CT26_SERVICEKEYS_CTSV
    $options=@('-e','SIS_CT26_SERVICEKEYS_CTSV','-e',"SIS_SOURCE_EPOCH=$($cfg.SIS_SOURCE_EPOCH)",'-v',"${p}/daotao-api.crt:/run/ctsv/daotao-api.crt:ro")
} elseif ($Task -eq 'ctsv') {
    $options=@('--env-file',"$p/admin.env",'-e',"CTSV_AUTH_ORIGINS=https://$($cfg.WEB_HOST)",'-e',"CTSV_AUTH_ISSUER=$($cfg.AUTH_ISSUER)")
} else { $net="container:$container" }
try {
    docker @dk run --rm --pull never --network $net -v "${out}:/probe:ro" @options eclipse-temurin:21-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b java -cp /probe D3Probe $Task
    "$Mode $Task OK"
} finally {
    if ($Task -eq 'sis') { Remove-Item Env:SIS_CT26_SERVICEKEYS_CTSV -ErrorAction SilentlyContinue }
}
