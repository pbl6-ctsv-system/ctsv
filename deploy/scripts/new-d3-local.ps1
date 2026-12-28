#requires -Version 7.4
using namespace System.Security.Cryptography
using namespace System.Security.Cryptography.X509Certificates
param([Parameter(Mandatory)][ValidateSet('integration','standalone')][string]$Mode,
      [string]$Root = 'D:\PBL6-Deployment\d2')
$ErrorActionPreference = 'Stop'
$path = Join-Path $Root $Mode
& "$PSScriptRoot/check-d2-path.ps1" $path
if (!(Get-Acl $path).AreAccessRulesProtected -or !(Select-String -LiteralPath "$path/project.env" -SimpleMatch "DEPLOY_PROJECT=ctsv-d2-$Mode" -Quiet)) {
    throw 'Expected an isolated D2 runtime directory'
}
$files = 'd3.env','jwt-private.pem','jwt-public.pem','ctsv.env','admin.env'
if ($Mode -eq 'integration') { $files += 'daotao.env','daotao-api.crt','daotao-api.key' }
foreach($file in $files) { if (Test-Path "$path/$file") { throw "Already exists: $file" } }
function Write-D3File($name, $lines) {
    $stream = [IO.File]::Open("$path/$name",'CreateNew','Write','None')
    try { $stream.Write([Text.Encoding]::UTF8.GetBytes(($lines -join [char]10)+[char]10)) }
    finally { $stream.Dispose() }
}
function New-D3Secret { 'D3a!' + [Convert]::ToHexString([RandomNumberGenerator]::GetBytes(24)) }
function Read-D2Login($db) {
    $cfg = ConvertFrom-StringData (Get-Content "$path/${db}_runtime.env" -Raw)
    if ($cfg.D2_USER -cne "${db}_runtime" -or !$cfg.D2_PASSWORD -or !$cfg.D2_TRUST_PASSWORD) { throw 'Invalid D2 login' }
    return $cfg
}
$settings = @('CTSV_IMAGE=ctsv-d3/ctsv:local','WEB_IMAGE=example.invalid/unbuilt:d5',
    'WEB_HOST=ctsv.home.arpa','SQL_HOST=sqlserver','AUTH_ISSUER=https://issuer.ctsv.home.arpa','SOURCE_CODE=SIMULATED')
$c = Read-D2Login ctsv
Write-D3File 'ctsv.env' @('SPRING_DATASOURCE_USERNAME=ctsv_runtime',"SPRING_DATASOURCE_PASSWORD=$($c.D2_PASSWORD)",
    "CTSV_SQL_TRUST_PASSWORD=$($c.D2_TRUST_PASSWORD)")
Write-D3File 'admin.env' @('CTSV_AUTH_BOOTSTRAP_USERNAME=d3admin',"CTSV_AUTH_BOOTSTRAP_PASSWORD=$(New-D3Secret)")
$jwt = [RSA]::Create(3072)
try {
    Write-D3File 'jwt-private.pem' $jwt.ExportPkcs8PrivateKeyPem()
    Write-D3File 'jwt-public.pem' $jwt.ExportSubjectPublicKeyInfoPem()
} finally { $jwt.Dispose() }
if ($Mode -eq 'integration') {
    $settings += 'DAOTAO_IMAGE=ctsv-d3/daotao:local',"SIS_SOURCE_EPOCH=$([guid]::NewGuid())"
    $s = Read-D2Login sis
    Write-D3File 'daotao.env' @('SPRING_DATASOURCE_USERNAME=sis_runtime',"SPRING_DATASOURCE_PASSWORD=$($s.D2_PASSWORD)",
        "SQL_TRUST_PASSWORD=$($s.D2_TRUST_PASSWORD)","SIS_CT26_SERVICEKEYS_CTSV=$(New-D3Secret)",
        'SIS_CT26_SERVICERESOURCES_CTSV=ethnicities')
    $key = [RSA]::Create(3072)
    try {
        $request = [CertificateRequest]::new('CN=daotao-api',$key,[HashAlgorithmName]::SHA256,[RSASignaturePadding]::Pkcs1)
        $san = [SubjectAlternativeNameBuilder]::new()
        $san.AddDnsName('daotao-api')
        $request.CertificateExtensions.Add($san.Build())
        $now = [DateTimeOffset]::UtcNow
        $cert = $request.CreateSelfSigned($now.AddMinutes(-5),$now.AddDays(90))
        Write-D3File 'daotao-api.crt' $cert.ExportCertificatePem()
        Write-D3File 'daotao-api.key' $key.ExportPkcs8PrivateKeyPem()
    } finally { $key.Dispose() }
}
Write-D3File 'd3.env' $settings
