#requires -Version 7.4
param([string]$Root='D:\PBL6-Deployment\d2')
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$false
$p=Join-Path $Root standalone
& "$PSScriptRoot/check-d2-path.ps1" $p
$dc=@('--context','desktop-linux','compose','-p','ctsv-d2-standalone','--env-file',"$p/project.env",
    '--env-file',"$p/d3.env",'-f',"$PSScriptRoot/../compose.db.yaml",'-f',"$PSScriptRoot/../compose.app.yaml")
$model=docker @dc config --format json | ConvertFrom-Json
$service=$model.services.'ctsv-api'
$url=$service.environment.SPRING_DATASOURCE_URL
if ($LASTEXITCODE -or $service.image -cne 'ctsv-d3/ctsv:local' -or !$url.StartsWith('jdbc:sqlserver://sqlserver:1433;databaseName=ctsv_demo;') -or
    $service.environment.CTSV_AUTH_BOOTSTRAPENABLED -ne 'false' -or $service.environment.CTSV_SYNC_ENABLED -ne 'false') { throw 'Unexpected D3 settings' }
$cases=@(
    @('CTSV_SQL_TRUST_PASSWORD=', 'Invalid CTSV deploy SQL'),
    @(('SPRING_DATASOURCE_URL='+$url.Replace('//sqlserver:', '//127.0.0.1:')), 'Connection refused|TCP/IP connection to the host 127.0.0.1'),
    @('SPRING_JPA_MAPPINGRESOURCES=d3-invalid.xml', 'Schema-validation: missing table.*d3_missing_table')
)
foreach ($case in $cases) {
    $setting=$case[0]
    $opts=@('ctsv-api')
    if ($setting.StartsWith('SPRING_JPA_MAPPINGRESOURCES=')) {
        $probe=(Resolve-Path "$PSScriptRoot/../probes").Path
        $opts=@('--entrypoint','java','-v',"${probe}:/probe:ro",'ctsv-api','-Dloader.path=/probe',
            '-cp','/app/service.jar','org.springframework.boot.loader.launch.PropertiesLauncher')
    }
    $id=docker @dc run --pull never -d --no-deps -T -e $setting @opts
    if ($LASTEXITCODE -or $id -notmatch '^[a-f0-9]{64}$') { throw 'Unexpected test container' }
    try {
        $deadline=(Get-Date).AddSeconds(100)
        do {
            Start-Sleep 2
            $state=docker --context desktop-linux inspect --format '{{.State.Status}}' $id
        } while ($state -eq 'running' -and (Get-Date) -lt $deadline)
        $exit=docker --context desktop-linux inspect --format '{{.State.ExitCode}}' $id
        $lines=docker --context desktop-linux logs $id 2>&1
    } finally {
        if ($state -eq 'running') { docker --context desktop-linux stop $id | Out-Null }
        docker --context desktop-linux rm $id | Out-Null
    }
    $name=$setting.Split('=')[0]
    if ($exit -ne 1 -or !($lines -match $case[1]) -or ($lines -match 'Started CtsvApplication')) {
        throw "Unexpected outcome for $name (exit $exit)"
    }
    "Rejected $name"
}
