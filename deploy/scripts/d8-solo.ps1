#requires -Version 7.4
# Run from deploy after d7-project.ps1. Do not change SQL, data, credentials or network.
param([Parameter(Mandatory)][string]$Images,
      [Parameter(Mandatory)][ValidateSet('candidate','rollback')][string]$Action,
      [string]$Root='D:/PBL6-Deployment/d2',
      [switch]$WithShcn)
if($WithShcn -and $Action -ne 'candidate'){throw 'Rollback must restore the default D7 configuration'}
. "$PSScriptRoot/d7-project.ps1" d7solo $Root
$manifest=Get-Content -LiteralPath $Images -Raw | ConvertFrom-Json
if($manifest.status -cne 'LOCAL_ONLY' -or $manifest.ctsv -cne (git rev-parse HEAD)){
    throw 'Expected local manifest at this CTSV revision'
}
foreach($name in 'compose.app.yaml','compose.db.yaml','compose.d5.yaml','compose.d7.yaml','compose.d8.yaml'){
    if($manifest.composeSHA256.$name -ne (Get-FileHash $name).Hash){throw "Changed $name"}
}
$expected=@{api='ctsv-d7/ctsv:local';web='ctsv-d5/web:local'}
foreach($name in 'api','web'){
    $previous=docker @dk image inspect --format '{{.Id}}' $expected[$name]
    if($previous -ne $manifest.rollback.$name){throw 'Previous image changed'}
    if($Action -eq 'candidate' -and
       (docker @dk inspect --format '{{.Image}}' "$project-ctsv-$name-1") -ne $previous){
        throw 'Expected the previous D7 container before rehearsal'
    }
}
if($Action -eq 'candidate'){
    foreach($name in 'api','web'){
        $ref=$manifest.standalone.$name.reference
        if($ref -cnotmatch "^ctsv-d8/$name@sha256:[0-9a-f]{64}$"){throw 'Expected local digest'}
        $meta=(docker @dk image inspect $ref|ConvertFrom-Json)[0]
        if($meta.Id -ne $manifest.standalone.$name.id -or
           $meta.Config.Labels.'org.opencontainers.image.revision' -ne $manifest.ctsv){throw 'Wrong image'}
        $expected[$name]=$ref
    }
    $env:D8_API=$expected.api
    $env:D8_WEB=$expected.web
    if($WithShcn){
        if($manifest.composeSHA256.'compose.d6.yaml' -ne (Get-FileHash compose.d6.yaml).Hash){
            throw 'Changed compose.d6.yaml'
        }
        $env:D6_SECRETARY_UNTIL=[DateTimeOffset]::UtcNow.AddMinutes(30).ToString('o')
        $d7+=@('-f','compose.d6.yaml')
    }
    $d7+=@('-f','compose.d8.yaml')
}
$state=docker @dk inspect --format '{{.State.Health.Status}} {{.Config.Image}} {{range .Mounts}}{{if eq .Destination "/var/opt/mssql"}}{{.Name}}{{end}}{{end}}' $c
if($state -ne "healthy $($manifest.standalone.sql) ${project}_sql-data"){throw 'Expected existing healthy solo SQL'}
docker @d7 @up --force-recreate ctsv-api ctsv-web
foreach($name in 'api','web'){
    $actual=docker @dk inspect --format '{{.Image}}' "$project-ctsv-$name-1"
    if($actual -ne (docker @dk image inspect --format '{{.Id}}' $expected[$name])){throw 'Image mismatch'}
    "$Action $name $actual"
}
