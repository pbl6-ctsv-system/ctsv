#requires -Version 7.4
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$dk=@('--context','desktop-linux')
$p='D:/PBL6-Deployment/d2/integration'
$ep=foreach($service in @('ctsv-api','daotao-api','sqlserver')){
  $port=@{'ctsv-api'=8080;'daotao-api'=9443;sqlserver=1433}[$service]
  $ips=docker @dk inspect --format '{{range .NetworkSettings.Networks}}{{.IPAddress}} {{end}}' "ctsv-d2-integration-$service-1"
  foreach($ip in $ips.Trim().Split(' ')){if($ip){"${ip}:$port"}}
}
if($ep.Count -ne 4){throw 'Expected four addresses'}
$scriptPath=(Resolve-Path "$PSScriptRoot/test-d5-network.mjs").Path
docker @dk run --rm --pull never --network ctsv-d2-integration_clients --mount "type=bind,source=$scriptPath,target=/test.mjs,readonly" --mount "type=bind,source=$p/caddy-d5-root.crt,target=/ca.crt,readonly" node:24.12.0-bookworm-slim@sha256:7326fb2dbdce998edd72140946851be64ef4a643e8715e138ca467e8e9d92c99 node /test.mjs @ep
