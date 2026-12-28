#requires -Version 7.0
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
foreach ($name in 'RUNTIME_ROOT','DEPLOY_PROJECT','COMPOSE_PROFILES','COMPOSE_FILE','COMPOSE_PROJECT_NAME','COMPOSE_ENV_FILES','WEB_HOST','WEB_IMAGE','CTSV_IMAGE','DAOTAO_IMAGE','SQL_IMAGE','SQL_HOST','AUTH_ISSUER','SOURCE_CODE','SIS_SOURCE_EPOCH') {
    if (Test-Path "Env:$name") { throw "Use a clean shell for the fixture. Found $name" }
}
$root = Split-Path $PSScriptRoot
$fixture = Join-Path ([IO.Path]::GetTempPath()) ("ctsv-d1-" + [guid]::NewGuid())
$cases = @(
    @{ Name='standalone'; Files='app','db'; Services='ctsv-web','ctsv-api','sqlserver' }
    @{ Name='app'; Files=@('app'); Services='ctsv-web','ctsv-api' }
    @{ Name='db'; Files=@('db'); Services=@('sqlserver') }
    @{ Name='integration'; Files='app','db','local'; Services='ctsv-web','ctsv-api','sqlserver' }
    @{ Name='sync'; Files='app','db','local'; Services='ctsv-web','ctsv-api','sqlserver','daotao-api' }
)
function Assert-Model($ok, $detail) {
    if (!$ok) { throw "$($case.Name) failed: $detail" }
}
function Read-Model([switch]$Reject) {
    # Never write the rendered environment to the terminal.
    $arguments = @('compose','--env-file',$settings)
    foreach ($part in $case.Files) { $arguments += '-f', (Join-Path $fixture "compose.$part.yaml") }
    if ($case.Name -eq 'sync') { $arguments += '--profile','sync' }
    if ($case.Name -eq 'db') { $arguments += '-f','-' }
    $arguments += 'config','--format','json'
    $json = $binding | docker @arguments 2>$null
    if ($Reject) { Assert-Model ($LASTEXITCODE -ne 0) 'accepted missing input'; return }
    Assert-Model ($LASTEXITCODE -eq 0) 'compose config'
    $json | ConvertFrom-Json -AsHashtable
}
try {
    New-Item -ItemType Directory -Path $fixture | Out-Null
    Copy-Item (Join-Path $root 'compose.provider.yaml') $fixture
    $settings = Join-Path $fixture 'fixture.env'
    $bash = if ($IsWindows) { Join-Path $env:ProgramFiles 'Git/bin/bash.exe' } else { 'bash' }
    $script = Join-Path $PSScriptRoot 'ec2-db-port.sh'
    foreach ($ip in '0.0.0.0','203.0.113.8','172.32.1.2','10.1.2.300','10.0.0.2:1433') {
        & $bash $script $ip 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { throw "Accepted invalid private address $ip" }
    }
    $binding = & $bash $script 10.20.1.7
    if ($LASTEXITCODE -ne 0) { throw 'Private address rejected' }
    foreach ($case in $cases) {
        $project = 'd1-' + $case.Name
        $inputs = @("DEPLOY_PROJECT=$project",'RUNTIME_ROOT=.')
        foreach ($part in $case.Files) {
            Copy-Item (Join-Path $root "compose.$part.yaml") $fixture
            switch ($part) {
                app { $inputs += 'CTSV_IMAGE=example.invalid/api:d1','WEB_IMAGE=example.invalid/web:d1','WEB_HOST=ctsv.home.arpa','SQL_HOST=sqlserver','AUTH_ISSUER=https://issuer.invalid','SOURCE_CODE=SIMULATED' }
                db { $inputs += 'SQL_IMAGE=example.invalid/sql:d1' }
                local { $inputs += 'DAOTAO_IMAGE=example.invalid/sis:d1','SIS_SOURCE_EPOCH=11111111-1111-4111-8111-111111111111' }
            }
        }
        if ($case.Name -eq 'app') { $inputs = $inputs -replace '^SQL_HOST=.*','SQL_HOST=sql.ctsv.internal' }
        $inputs | Set-Content $settings
        foreach ($file in 'ctsv','sqlserver','sync','daotao') {
            "D1_$($file.ToUpper())=fixture" | Set-Content (Join-Path $fixture "$file.env")
        }
        $model = Read-Model
        Assert-Model ($model.name -eq $project) 'project'
        Assert-Model (!(Compare-Object $case.Services @($model.services.Keys))) 'services'
        foreach ($entry in $model.services.GetEnumerator()) {
            $s = $entry.Value
            $id = $entry.Key
            $isSis = $id -eq 'daotao-api'
            Assert-Model ($s.restart -eq ($isSis ? 'no' : 'unless-stopped')) "$id restart"
            Assert-Model ($s.logging.options.'max-size' -and $s.logging.options.'max-file') "$id logs"
            Assert-Model ($s.cpus -and $s.mem_limit) "$id limits"
            if ($id -eq 'sqlserver') {
                Assert-Model ($s.environment.MSSQL_PID -eq 'Developer' -and $s.hostname -eq 'sqlserver') 'SQL edition or hostname'
                Assert-Model ($s.healthcheck.test -match 'SELECT 1' -and $s.healthcheck.timeout) 'SQL bounded readiness'
                Assert-Model ($s.volumes.target -contains '/var/opt/mssql/mssql.conf') 'SQL TLS configuration'
                Assert-Model ($s.volumes.target -contains '/var/opt/mssql') 'SQL data volume'
                Assert-Model (!$s.environment.ACCEPT_EULA) 'unexpected baked-in acceptance'
            }
            foreach ($v in $s.volumes) {
                if ($v.type -eq 'bind') { Assert-Model ($v.read_only -and !$v.bind.create_host_path) "$id mount" }
            }
            if ($id -eq 'ctsv-web') {
                Assert-Model (!(Compare-Object @(80,443) @($s.ports.target))) 'web ports'
                Assert-Model (!$s.networks.Contains('data')) 'web network'
            } elseif ($case.Name -eq 'db') {
                Assert-Model ($s.ports.Count -eq 1 -and $s.ports[0].host_ip -eq '10.20.1.7' -and $s.ports[0].published -eq '1433') 'private SQL'
            } else { Assert-Model (!$s.ports) "$id published" }
        }
        foreach ($resource in @($model.volumes.Values) + @($model.networks.Values)) {
            Assert-Model ($resource.name.StartsWith($project + '_')) 'isolation'
        }
        $api = $model.services['ctsv-api']
        if ($api) {
            Assert-Model ($api.environment.D1_CTSV -eq 'fixture') 'missing application settings'
            Assert-Model ($api.environment.CTSV_AUTH_TRUSTEDSOURCES -eq 'SIMULATED') 'wrong trusted source'
            Assert-Model ($api.environment.CTSV_AUTH_PRIVATEKEY -in $api.volumes.target) 'missing JWT mount'
            $sync = $case.Files -contains 'local'
            Assert-Model (!$api.depends_on) 'API startup dependency'
            Assert-Model ($api.environment.CTSV_SYNC_ENABLED -eq $sync.ToString()) 'sync flag'
            Assert-Model ([bool]$api.environment.D1_SYNC -eq $sync) 'source credential'
            Assert-Model ([bool]($api.volumes.target -match 'sis-trust') -eq $sync) 'source trust'
            Assert-Model (!$api.environment.D1_SQLSERVER -and !$api.environment.D1_DAOTAO) 'cross-service credentials'
            Assert-Model ($api.networks.Contains('web') -and $api.networks.Contains('data')) 'API networks'
            if (!$sync) { Assert-Model (($model | ConvertTo-Json -Depth 30) -notmatch 'daotao-api|sis_demo|sis-trust') 'source leakage' }
        }
        $inputs | Where-Object { $_ -notmatch '^RUNTIME_ROOT=' } | Set-Content $settings
        Read-Model -Reject
        $inputs | Set-Content $settings
        $missing = switch ($case.Name) { db {'sqlserver'} sync {'daotao'} integration {'sync'} default {'ctsv'} }
        Remove-Item -LiteralPath (Join-Path $fixture "$missing.env")
        Read-Model -Reject
        Write-Output "$($case.Name) OK (model + missing root + missing $missing.env)"
    }
} finally {
    if ((Test-Path -LiteralPath $fixture) -and ((Resolve-Path $fixture).Path -eq $fixture)) {
        Remove-Item -LiteralPath $fixture -Force -Recurse
    }
}
