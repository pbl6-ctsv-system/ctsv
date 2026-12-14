$ErrorActionPreference='Stop'
. "$PSScriptRoot/Dev.Common.ps1"
$passed=0
function Check($condition,$message) { if(-not $condition){throw $message}; $script:passed++ }
$homePath=Get-DevHome (Resolve-Path "$PSScriptRoot/../..").Path
Check (-not $homePath.StartsWith((Resolve-Path "$PSScriptRoot/../..").Path)) 'Secrets must live outside checkout'
Check ((Get-DevHome (Resolve-Path "$PSScriptRoot/../..").Path) -eq $homePath) 'Stable per-checkout path'
Check (Test-DevProcessIdentity @{Pid=42;Created='a';Command='b'} @{Pid=42;Created='a';Command='b'}) 'Same process owned'
Check (-not (Test-DevProcessIdentity @{Pid=42;Created='a';Command='b'} @{Pid=42;Created='c';Command='b'})) 'PID reuse rejected'
Check (-not (Test-DevProcessIdentity @{Pid=42;Created='a';Command='b'} @{Pid=42;Created='a';Command='other'})) 'Foreign command rejected'
Check (-not (Test-DevProcessIdentity @{Pid=42;Created='a';Command='b'} $null)) 'Exited process rejected'
$stamp='2026-11-13T02:17:41.0858070Z'
$persisted=@{Pid=42;Created=$stamp;Command='java local-dev'}|ConvertTo-Json|ConvertFrom-Json -AsHashtable
Check (Test-DevProcessIdentity $persisted @{Pid=42;Created=$stamp;Command='java local-dev'}) 'Owned identity survives JSON DateTime roundtrip'
$sample=ConvertTo-DevProperty 'D:\folder with space\key.pem'
Check ($sample -eq 'D:/folder with space/key.pem') 'Java properties Windows path escaping'
Check ((Get-DevJdbcUrl 56789) -match 'databaseName=ctsv_dev;') 'Only named dev DB'
Check ((Get-DevJdbcUrl 56789) -notmatch 'test_') 'Never fallback to test DB'
Check ((ConvertFrom-DevResponse ([Text.Encoding]::UTF8.GetBytes('{"code":"UNAUTHENTICATED"}'))).code -eq 'UNAUTHENTICATED') 'ProblemDetail byte response readiness'
Check ((Get-DevPresetPassword) -ceq 'CtsvDev@2026!') 'Owner-approved synthetic DEV password'
$fileProperties=Get-DevFileProperties @{}
Check ($fileProperties -contains 'ctsv.files.enabled=true') 'DEV exposes the PDF API even when storage is missing'
Check ($fileProperties -contains 'ctsv.files.cloudinary.enabled=false') 'Missing credentials do not start Cloudinary'
$fileProperties=Get-DevFileProperties @{CLOUDINARY_CLOUD_NAME='synthetic';CLOUDINARY_API_KEY='synthetic-key'}
Check ($fileProperties -contains 'ctsv.files.cloudinary.enabled=false') 'Partial credentials never start Cloudinary'
$fileProperties=Get-DevFileProperties @{CLOUDINARY_CLOUD_NAME='synthetic';CLOUDINARY_API_KEY='synthetic-key';CLOUDINARY_API_SECRET='synthetic-secret';CLOUDINARY_FOLDER='ctsv';CLOUDINARY_FOLDER_MODE='dynamic'}
Check ($fileProperties -contains 'ctsv.files.cloudinary.enabled=true') 'A complete configuration enables Cloudinary'
Check (($fileProperties -join '') -notmatch 'synthetic') 'Generated properties omit credential values'
$cloudNames=@('CLOUDINARY_CLOUD_NAME','CLOUDINARY_API_KEY','CLOUDINARY_API_SECRET','CLOUDINARY_FOLDER','CLOUDINARY_FOLDER_MODE')
$original=@{}
$fixtureHome=Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
$fixtureFile=Join-Path $fixtureHome 'cloudinary.dpapi.json'
try{
    foreach($name in $cloudNames){
        $original[$name]=[Environment]::GetEnvironmentVariable($name,'Process')
        [Environment]::SetEnvironmentVariable($name,$null,'Process')
    }
    [IO.Directory]::CreateDirectory($fixtureHome)|Out-Null
    $saved=@{}
    foreach($name in $cloudNames[0..2]){$saved[$name]=Protect-DevSecret 'synthetic-value'}
    $saved|ConvertTo-Json|Set-Content -LiteralPath $fixtureFile
    $loaded=Get-DevCloudinaryEnvironment $fixtureHome
    Check ($loaded.CLOUDINARY_API_SECRET -eq 'synthetic-value') 'Windows account can reload the local encrypted config'
    Check ($loaded.CLOUDINARY_FOLDER -eq 'ctsv' -and $loaded.CLOUDINARY_FOLDER_MODE -eq 'dynamic') 'Defaults target the approved Dynamic Folder'
    [Environment]::SetEnvironmentVariable('CLOUDINARY_API_KEY','synthetic-override','Process')
    $loaded=Get-DevCloudinaryEnvironment $fixtureHome
    Check ($loaded.CLOUDINARY_API_KEY -eq 'synthetic-value') 'Saved DEV key wins over a stale partial shell configuration'
    foreach($name in $cloudNames){[Environment]::SetEnvironmentVariable($name,'synthetic-override','Process')}
    $loaded=Get-DevCloudinaryEnvironment $fixtureHome
    Check ($loaded.CLOUDINARY_API_SECRET -eq 'synthetic-value') 'Saved DEV credentials win over a complete stale shell configuration'
    Check ($loaded.CLOUDINARY_FOLDER -eq 'ctsv' -and $loaded.CLOUDINARY_FOLDER_MODE -eq 'dynamic') 'Shell folder variables cannot redirect saved DEV credentials'
    Remove-Item -LiteralPath $fixtureFile
    $loaded=Get-DevCloudinaryEnvironment $fixtureHome
    Check ($loaded.CLOUDINARY_API_KEY -eq 'synthetic-override') 'Shell configuration works when no saved file exists'
}finally{
    foreach($name in $original.Keys){[Environment]::SetEnvironmentVariable($name,$original[$name],'Process')}
    if(Test-Path -LiteralPath $fixtureFile){Remove-Item -LiteralPath $fixtureFile}
    if(Test-Path -LiteralPath $fixtureHome){Remove-Item -LiteralPath $fixtureHome}
}
$defaultSyncArgs=@(Get-DevSyncCliArgs @{})
Check ($defaultSyncArgs.Count -eq 1 -and $defaultSyncArgs[0] -eq '--ctsv.sync.enabled=false') 'Default dev start explicitly overrides ctsv.sync.enabled=false'
$syncArgs=Get-DevSyncCliArgs @{BaseUrl='https://127.0.0.1:9443';ServiceKey='synthetic-sync-key'} 56789
Check ($syncArgs -contains '--ctsv.sync.enabled=true') 'Opt-in sync enables orchestrator on CLI'
Check ($syncArgs -contains '--ctsv.sync.authoritative-source-code=DEV-SIS-SYNC') 'Opt-in sync pins DEV-SIS-SYNC'
Check ($syncArgs -contains '--ctsv.sync.base-url=https://127.0.0.1:9443') 'Opt-in sync targets loopback HTTPS provider'
Check ($syncArgs -contains '--ctsv.sync.expected-database=ctsv_dev') 'Opt-in sync guards ctsv_dev'
Check ($syncArgs -contains '--ctsv.sync.expected-instance=DEV2022') 'Opt-in sync guards DEV2022'
Check (@($syncArgs|Where-Object{$_ -like '--ctsv.sync.jdbc-url=*databaseName=ctsv_dev;*'}).Count -eq 1) 'Opt-in sync JDBC targets ctsv_dev'
Check (($syncArgs -join ' ') -notmatch 'synthetic-sync-key') 'CLI sync args never carry service key secret'
$syncArgsNoPort=Get-DevSyncCliArgs @{BaseUrl='https://127.0.0.1:9443';ServiceKey='synthetic-sync-key'}
Check (@($syncArgsNoPort|Where-Object{$_ -like '--ctsv.sync.jdbc-url=*'}).Count -eq 0) 'Default SqlPort=0 omits sync JDBC arg'
foreach($badUrl in @('','http://127.0.0.1:9443','https://untrusted.example:9443','https://user@127.0.0.1:9443','https://127.0.0.1:9443/extra','https://127.0.0.1:9443/?a=1','https://127.0.0.1:9443/#frag')){
    $badSync=$false;try{Get-DevSyncCliArgs @{BaseUrl=$badUrl;ServiceKey='k'} 56789|Out-Null}catch{$badSync=$true}
    Check $badSync "Opt-in sync rejects unsafe origin '$badUrl'"
}
$badKey=$false;try{Get-DevSyncCliArgs @{BaseUrl='https://127.0.0.1:9443';ServiceKey='   '} 56789|Out-Null}catch{$badKey=$true}
Check $badKey 'Opt-in sync rejects blank service key'
$syncHomeFixture=Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString())
$syncCfgDir=Join-Path $syncHomeFixture 'sync'
$syncCfgFile=Join-Path $syncCfgDir 'config.json'
try{
    [IO.Directory]::CreateDirectory($syncCfgDir)|Out-Null
    $missingSync=$false;try{Get-DevSyncConfig $syncHomeFixture|Out-Null}catch{$missingSync=$true}
    Check $missingSync 'Get-DevSyncConfig rejects missing sync/config.json'
    @{ProviderPort=0;ServiceKey=(Protect-DevSecret 'k')}|ConvertTo-Json|Set-Content -LiteralPath $syncCfgFile
    $badPort=$false;try{Get-DevSyncConfig $syncHomeFixture|Out-Null}catch{$badPort=$true}
    Check $badPort 'Get-DevSyncConfig rejects port 0'
    @{ProviderPort=70000;ServiceKey=(Protect-DevSecret 'k')}|ConvertTo-Json|Set-Content -LiteralPath $syncCfgFile
    $badPort2=$false;try{Get-DevSyncConfig $syncHomeFixture|Out-Null}catch{$badPort2=$true}
    Check $badPort2 'Get-DevSyncConfig rejects port > 65535'
    @{ProviderPort=9443;ServiceKey=(Protect-DevSecret 'synthetic-sync-secret')}|ConvertTo-Json|Set-Content -LiteralPath $syncCfgFile
    $loadedSync=Get-DevSyncConfig $syncHomeFixture
    Check ($loadedSync.BaseUrl -eq 'https://127.0.0.1:9443' -and $loadedSync.ServiceKey -eq 'synthetic-sync-secret') 'Get-DevSyncConfig reloads DPAPI service key'
}finally{
    if(Test-Path -LiteralPath $syncHomeFixture){Remove-Item -LiteralPath $syncHomeFixture -Recurse -Force}
}
Write-Output "Dev tools checks: $passed PASS"
