#requires -Version 7.4
using namespace System.Security.Cryptography
using namespace System.Security.Cryptography.X509Certificates

[CmdletBinding()]
param(
    [Parameter(Mandatory, ParameterSetName='Test')][switch]$SelfTest,
    [Parameter(Mandatory, ParameterSetName='Check')][string]$Certificate,
    [Parameter(Mandatory, ParameterSetName='Check')][string]$CaFile,
    [Parameter(Mandatory, ParameterSetName='Check')][string]$DnsName,
    [Parameter(ParameterSetName='Check')][string]$Intermediates
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
Get-Command openssl -CommandType Application | Out-Null

function Test-ServerCertificate($Leaf, $Root, $Name, $Chain) {
    $path = (Get-Item -LiteralPath $Leaf).FullName
    $cert = [X509Certificate2]::CreateFromPem([IO.File]::ReadAllText($path))
    try {
        # OpenSSL hostname verification alone may fall back to Common Name.
        $names = $cert.Extensions['2.5.29.17']
        if (!$names -or $Name -notin $names.EnumerateDnsNames() -or $Name.Contains('*')) { return $false }
    } finally { $cert.Dispose() }
    $options = @('verify', '-purpose', 'sslserver', '-verify_hostname', $Name,
        '-no-CApath', '-no-CAstore', '-CAfile', (Get-Item -LiteralPath $Root).FullName)
    if ($Chain) { $options += @('-untrusted', (Get-Item -LiteralPath $Chain).FullName) }
    & openssl @options $path *> $null
    return $LASTEXITCODE -eq 0
}

if (!$SelfTest) {
    if (!(Test-ServerCertificate $Certificate $CaFile $DnsName $Intermediates)) {
        throw 'Certificate chain, validity, purpose or exact DNS SAN failed.'
    }
    Write-Output 'Verified TLS server certificate.'
    return
}

# Keep temporary signing keys in memory. Only public certificates reach disk.
$tmp = [IO.Directory]::CreateTempSubdirectory('ctsv-tls-')
$rootPath = Join-Path $tmp.FullName 'ca.crt'
$leafPath = Join-Path $tmp.FullName 'server.crt'
$otherPath = Join-Path $tmp.FullName 'other.crt'
$start = [DateTimeOffset]::UtcNow.AddMinutes(-5)
$key = [ECDsa]::Create()
$serverKey = [ECDsa]::Create()
$otherKey = [ECDsa]::Create()
try {
    foreach ($pair in @(@($key, $rootPath), @($otherKey, $otherPath))) {
        $req = [CertificateRequest]::new('CN=Test CA', $pair[0], [HashAlgorithmName]::SHA256)
        $req.CertificateExtensions.Add([X509BasicConstraintsExtension]::new($true, $false, 0, $true))
        $ca = $req.CreateSelfSigned($start, $start.AddDays(1))
        [IO.File]::WriteAllText($pair[1], $ca.ExportCertificatePem())
        if ($pair[1] -eq $rootPath) { $issuer = $ca }
    }
    $req = [CertificateRequest]::new('CN=sqlserver', $serverKey, [HashAlgorithmName]::SHA256)
    $san = [SubjectAlternativeNameBuilder]::new()
    $san.AddDnsName('sqlserver')
    $req.CertificateExtensions.Add($san.Build())
    $leaf = $req.Create($issuer, $start, $start.AddHours(1), [byte[]]@(1))
    [IO.File]::WriteAllText($leafPath, $leaf.ExportCertificatePem())
    if (!(Test-ServerCertificate $leafPath $rootPath 'sqlserver')) { throw 'Valid fixture rejected.' }
    if (Test-ServerCertificate $leafPath $rootPath 'daotao-api') { throw 'Wrong SAN accepted.' }
    if (Test-ServerCertificate $leafPath $otherPath 'sqlserver') { throw 'Wrong CA accepted.' }
    $expired = $req.Create($issuer, $start, $start.AddMinutes(1), [byte[]]@(3))
    [IO.File]::WriteAllText($leafPath, $expired.ExportCertificatePem())
    if (Test-ServerCertificate $leafPath $rootPath 'sqlserver') { throw 'Expired certificate accepted.' }
    $cnOnly = [CertificateRequest]::new('CN=sqlserver', $serverKey, [HashAlgorithmName]::SHA256)
    $noSan = $cnOnly.Create($issuer, $start, $start.AddHours(1), [byte[]]@(2))
    [IO.File]::WriteAllText($leafPath, $noSan.ExportCertificatePem())
    if (Test-ServerCertificate $leafPath $rootPath 'sqlserver') { throw 'Missing SAN accepted.' }
    Write-Output 'TLS self-test passed (5 cases).'
} finally {
    $key.Dispose()
    $serverKey.Dispose()
    $otherKey.Dispose()
    foreach ($path in @($leafPath, $rootPath, $otherPath)) {
        if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path }
    }
    Remove-Item -LiteralPath $tmp.FullName
}
