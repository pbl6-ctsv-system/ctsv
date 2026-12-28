#requires -Version 7.4
param([Parameter(Mandatory)][ValidateSet('small','large')][string]$Scale,
      [Parameter(Mandatory)][ValidateSet('initial','repeat','delta','offline')][string]$Task)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$Scale=$Scale.ToLowerInvariant()
$Task=$Task.ToLowerInvariant()
$project="ctsv-d2-s3$Scale"
$net="${project}_data"
$p="D:/PBL6-Deployment/s3/$Scale/integration"
& "$PSScriptRoot/../scripts/check-d2-path.ps1" $p
$cfg=ConvertFrom-StringData (Get-Content "$p/d3.env" -Raw)
if ($cfg.SOURCE_CODE -cne 'SIMULATED' -or $cfg.WEB_HOST -cne 'ctsv.home.arpa' -or
    $cfg.AUTH_ISSUER -cne 'https://issuer.ctsv.home.arpa') { throw 'Unexpected S3 identity' }
$dk=@('--context','desktop-linux')
$network=(docker @dk network inspect $net|ConvertFrom-Json)[0]
if (!$network.Internal -or $network.Labels.'com.docker.compose.project' -cne $project) {
    throw 'Unexpected S3 network'
}
$members=@($network.Containers.PSObject.Properties.Value.Name)
$targets=@("$project-sqlserver-1","$project-ctsv-api-1")
if($Task -ne 'offline'){$targets+="$project-daotao-api-1"}
if (Compare-Object $targets $members -CaseSensitive) {throw 'Unexpected S3 network membership'}
foreach($name in $targets) {
    $state=docker @dk inspect --format '{{index .Config.Labels "com.docker.compose.project"}} {{.State.Running}} {{len .HostConfig.PortBindings}}' $name
    if ($state -cne "$project true 0") {throw "Unexpected S3 container $name"}
}
$mount=docker @dk inspect --format '{{range .Mounts}}{{if eq .Destination "/var/opt/mssql"}}{{.Name}}{{end}}{{end}}' "$project-sqlserver-1"
if ($mount -cne "${project}_sql-data") {throw 'Unexpected S3 SQL volume'}
$base=(Resolve-Path "$PSScriptRoot/../..").Path
$lib=(Resolve-Path "$base/target/d2-lib").Path
$out="$base/target/s3-$Scale"
javac -encoding UTF-8 -cp "$lib/*" -d $out "$base/deploy/d4/SyncProbe.java"
$java='eclipse-temurin@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b'
$run=$dk+@('run','--rm','--pull','never','--network',$net,'--read-only','--tmpfs','/tmp:rw,nosuid,nodev,size=64m',
    '-v',"${out}:/probe:ro",'-v',"${lib}:/lib-d2:ro",'--env-file',"$p/admin.env",
    '-e',"SIS_SOURCE_EPOCH=$($cfg.SIS_SOURCE_EPOCH)",'-e',"CTSV_AUTH_ORIGINS=https://$($cfg.WEB_HOST)",
    '-e',"SOURCE_CODE=$($cfg.SOURCE_CODE)")
docker @run $java java -cp '/probe:/lib-d2/*' SyncProbe "s3-$Task"
