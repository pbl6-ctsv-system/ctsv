#requires -Version 7.4
param(
    [Parameter(Mandatory,ParameterSetName='Local')][string]$ProjectFile,
    [Parameter(Mandatory,ParameterSetName='Tunnel')][string]$TunnelCa,
    [switch]$CheckOnly
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$deploy = Split-Path $PSScriptRoot
if ($TunnelCa) {
    $ca = (Resolve-Path -LiteralPath $TunnelCa).Path
    $homeDir = Split-Path $ca
    $origin = 'https://localhost:9543/'
    $profile = Join-Path $homeDir 'chrome-tunnel'
} else {
    $project = (Resolve-Path -LiteralPath $ProjectFile).Path
    $homeDir = Split-Path $project
    $ca = Join-Path $homeDir 'web-root.crt'
    $origin = 'https://localhost/'
    $profile = Join-Path $homeDir 'chrome-s9'
}
if (!(Test-Path -LiteralPath $ca)) { throw 'Missing S9 Caddy public root.' }

# Validate the hostname and chain before pinning the current short-lived leaf.
# The key is trusted only in this isolated Chrome invocation.
$probe = @"
const { readFileSync } = require('node:fs');
const { createHash, X509Certificate } = require('node:crypto');
const { get } = require('node:https');
const req = get(process.argv[2], {
  family: 4, agent: false, ca: readFileSync(process.argv[1]), timeout: 6000
}, res => {
  if (res.statusCode !== 200 || !res.socket.authorized ||
      res.socket.remoteAddress !== '127.0.0.1') throw Error('Unexpected local Web');
  const leaf = new X509Certificate(res.socket.getPeerCertificate().raw);
  const key = leaf.publicKey.export({format:'der', type:'spki'});
  console.log(createHash('sha256').update(key).digest('base64'));
  res.resume();
});
req.on('timeout', () => req.destroy(Error('Local Web timeout')));
"@
if (!$TunnelCa) {
    $dc = @('compose','--env-file',$project)
    foreach ($part in 'db','app','standalone','browser') {
        $dc += @('-f', (Join-Path $deploy "compose.$part.yaml"))
    }
    $active = @(docker @dc ps --status running --services)
    if ($active.Count -ne 3 -or !(docker port ctsv-standalone-ctsv-web-1)) {
        if (!(docker volume ls -q --filter 'name=^ctsv-standalone_sql-data$')) {
            throw 'Restore the S9 database first.'
        }
        docker @dc up --pull never -d --wait --wait-timeout 150 | Out-Host
    }
    if ((docker port ctsv-standalone-ctsv-web-1 443/tcp) -ne '127.0.0.1:443' -or
        (docker inspect ctsv-standalone-ctsv-api-1 --format '{{.State.Health.Status}}') -ne 'healthy') {
        throw 'Check S9 loopback port and API readiness.'
    }
}
$pin = node -e $probe $ca $origin
if ($pin -notmatch '^[A-Za-z0-9+/]{43}=$') { throw 'Invalid Web key' }
if ($CheckOnly) { return $pin }
$chrome = Join-Path $env:ProgramFiles 'Google/Chrome/Application/chrome.exe'

Start-Process -FilePath $chrome -ArgumentList @(
    "--user-data-dir=`"$profile`"", '--no-first-run', '--no-default-browser-check',
    '--disable-sync', '--disable-extensions', '--incognito',
    "--ignore-certificate-errors-spki-list=$pin", $origin
)
