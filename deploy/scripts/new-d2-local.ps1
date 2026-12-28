#requires -Version 7.4
using namespace System.Security.Cryptography
using namespace System.Security.Cryptography.X509Certificates
param(
    [Parameter(Mandatory)][ValidateSet('integration','standalone')][string]$Mode,
    [Parameter(Mandatory)][string]$Directory,
    [switch]$AcceptSql2022DeveloperEula
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
if (!$AcceptSql2022DeveloperEula) { throw 'Explicit SQL Server 2022 Developer EULA acceptance required.' }
if (!$IsWindows -or ![IO.Path]::IsPathFullyQualified($Directory) -or (Test-Path -LiteralPath $Directory)) {
    throw 'Use a new absolute directory on the Windows demo host.'
}
$path = [IO.Path]::GetFullPath($Directory)
& "$PSScriptRoot/check-d2-path.ps1" $path
function New-DemoPassword { 'xX9!' + [Convert]::ToBase64String([RandomNumberGenerator]::GetBytes(30)) }
$null = New-Item -ItemType Directory -Path $path
$sid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
icacls.exe $path /inheritance:r /grant:r "*$($sid):(OI)(CI)F" '*S-1-5-18:(OI)(CI)F' | Out-Null
function Write-DemoFile($file, $lines) {
    [IO.File]::WriteAllText((Join-Path $path $file), ($lines -join [char]10) + [char]10)
}
$tag = Get-Content "$PSScriptRoot/../.env.example" | Where-Object { $_ -match '^SQL_IMAGE=mcr.microsoft.com/mssql/server@sha256:[a-f0-9]{64}$' }
if (!$tag) { throw 'Missing SQL image digest' }
$collation = if ($Mode -eq 'standalone') { 'SQL_Latin1_General_CP1_CI_AS' } else { 'Vietnamese_100_CI_AS_SC' }
Write-DemoFile 'project.env' @("DEPLOY_PROJECT=ctsv-d2-$Mode","RUNTIME_ROOT=$($path.Replace('\','/'))",$tag,"SQL_INSTANCE_COLLATION=$collation")
Write-DemoFile 'sqlserver.env' @('ACCEPT_EULA=Y',"MSSQL_SA_PASSWORD=$(New-DemoPassword)")
$trust = New-DemoPassword
foreach ($db in @('ctsv','sis')) {
    if ($Mode -eq 'standalone' -and $db -eq 'sis') { continue }
    foreach ($role in 'migrate','runtime') {
        Write-DemoFile "$($db)_$role.env" @("D2_USER=$($db)_$role","D2_PASSWORD=$(New-DemoPassword)","D2_TRUST_PASSWORD=$trust")
    }
}
# A different ephemeral CA for each project. Keep only its public certificate.
$caKey = [RSA]::Create(3072)
$key = [RSA]::Create(3072)
$hash = [HashAlgorithmName]::SHA256
$padding = [RSASignaturePadding]::Pkcs1
$start = [DateTimeOffset]::UtcNow.AddMinutes(-10)
try {
    $request = [CertificateRequest]::new("CN=D2-$Mode",$caKey,$hash,$padding)
    $request.CertificateExtensions.Add([X509BasicConstraintsExtension]::new($true,$false,0,$true))
    $issuer = $request.CreateSelfSigned($start,$start.AddDays(180))
    $request = [CertificateRequest]::new('CN=sqlserver',$key,$hash,$padding)
    $names = [SubjectAlternativeNameBuilder]::new()
    $names.AddDnsName('sqlserver')
    $request.CertificateExtensions.Add($names.Build())
    $usage = [OidCollection]::new()
    $null = $usage.Add([Oid]::new('1.3.6.1.5.5.7.3.1'))
    $request.CertificateExtensions.Add([X509EnhancedKeyUsageExtension]::new($usage,$false))
    $leaf = $request.Create($issuer,$start,$start.AddDays(90),[RandomNumberGenerator]::GetBytes(16))
    Write-DemoFile 'sql-ca.crt' $issuer.ExportCertificatePem()
    Write-DemoFile 'sqlserver.crt' $leaf.ExportCertificatePem()
    Write-DemoFile 'sqlserver.key' $key.ExportRSAPrivateKeyPem()
    $env:D2_IMPORT_PASS = $trust
    keytool -importcert -noprompt -alias sql-demo -file "$path/sql-ca.crt" -keystore "$path/sql-trust.p12" -storetype PKCS12 -storepass:env D2_IMPORT_PASS
} finally {
    Remove-Item Env:D2_IMPORT_PASS -ErrorAction SilentlyContinue
    $key.Dispose()
    $caKey.Dispose()
}
& "$PSScriptRoot/test-tls.ps1" -Certificate "$path/sqlserver.crt" -CaFile "$path/sql-ca.crt" -DnsName sqlserver
