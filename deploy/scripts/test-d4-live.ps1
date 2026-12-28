#requires -Version 7.4
param([Parameter(Mandatory)][ValidateSet('target','full','resume','offline','delta','concurrent','forbidden','tls',
    'epoch','recover','interrupt','interrupted','expired','verify','disabled','provision','accounts')][string]$Task,
    [string]$Root='D:\PBL6-Deployment\d2')
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$p=Join-Path $Root integration
& "$PSScriptRoot/check-d2-path.ps1" $p
& "$PSScriptRoot/d2-sql.ps1" -Mode integration -Root $Root -Task status | Out-Null
$dk=@('--context','desktop-linux')
$cfg=ConvertFrom-StringData (Get-Content "$p/d3.env" -Raw)
$net='ctsv-d2-integration_data'
$members=docker @dk network inspect --format '{{range .Containers}}{{println .Name}}{{end}}' $net
foreach($name in $members) {
    if (!$name) { continue }
    if ($name -notin 'ctsv-d2-integration-sqlserver-1','ctsv-d2-integration-ctsv-api-1','ctsv-d2-integration-daotao-api-1') {
        throw 'Unexpected D2 network member'
    }
}
$base=(Resolve-Path "$PSScriptRoot/../..").Path
$lib=(Resolve-Path "$base/target/d2-lib").Path
$out="$base/target/d4"
$java='eclipse-temurin@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b'
$run=$dk+@('run','--rm','--pull','never','--network',$net,'-v',"${out}:/probe:ro",'-v',"${lib}:/lib-d2:ro")
if ($Task -eq 'target') {
    javac -encoding UTF-8 -cp "$base/target/classes;$lib/*" -d $out "$base/deploy/d4/TargetProbe.java"
    docker @run -v "${base}/target/classes:/app:ro" -v "${p}/sql-trust.p12:/sql.p12:ro" --env-file "$p/ctsv_runtime.env" $java java -cp '/probe:/app:/lib-d2/*' TargetProbe
    return
}
$provider=$Task -eq 'expired'
$svc=if ($provider) {'daotao'} else {'ctsv'}
$tag=if ($provider) {'ctsv-d3/daotao:local'} else {'ctsv-d4/ctsv:local'}
$id=docker @dk image inspect --format '{{.Id}}' $tag
$c="ctsv-d2-integration-$svc-api-1"
$state=docker @dk inspect --format '{{index .Config.Labels "com.docker.compose.project"}} {{.Image}} {{.State.Running}} {{len .HostConfig.PortBindings}}' $c
if ($state -ne "ctsv-d2-integration $id true 0" -or $members -notcontains $c) { throw 'Unexpected API target' }
$account=$Task -in 'accounts','provision'
$class=if ($account) {'AccountProbe'} else {'SyncProbe'}
javac -encoding UTF-8 -cp "$lib/*" -d $out "$base/deploy/d4/$class.java"
$args4=@('-e',"SIS_SOURCE_EPOCH=$($cfg.SIS_SOURCE_EPOCH)")
try {
    if ($provider) {
        $env:SIS_CT26_SERVICEKEYS_CTSV=(ConvertFrom-StringData (Get-Content "$p/provider-d4.env" -Raw)).SIS_CT26_SERVICEKEYS_CTSV
        $args4+=@('-e','SIS_CT26_SERVICEKEYS_CTSV','-v',"${p}/daotao-api.crt:/run/ctsv/daotao-api.crt:ro")
    } else {
        $args4+=@('--env-file',"$p/admin.env",'-e',"CTSV_AUTH_ORIGINS=https://$($cfg.WEB_HOST)",'-e',"SOURCE_CODE=$($cfg.SOURCE_CODE)")
        if ($account) {
            $args4+=@('--env-file',"$p/accounts.env",'-e',"CTSV_AUTH_ISSUER=$($cfg.AUTH_ISSUER)")
            if ($Task -eq 'accounts') { $Task='verify' }
        }
    }
    docker @run @args4 $java java -cp '/probe:/lib-d2/*' $class $Task
} finally {
    if ($provider) { Remove-Item Env:SIS_CT26_SERVICEKEYS_CTSV -ErrorAction SilentlyContinue }
}
