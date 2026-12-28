#requires -Version 7.4
# Candidate only. No registry credentials, tag publication, deployment or DB access.
param([Parameter(Mandatory)][string]$OutputRoot)
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
& "$PSScriptRoot/check-d2-path.ps1" $OutputRoot
$ctsv=(Resolve-Path "$PSScriptRoot/../..").Path
$sis=(Resolve-Path "$ctsv/../daotao").Path
$dk=@('--context','desktop-linux')
function Get-CleanRevision([string]$Repo){
    if((git -C $Repo branch --show-current) -ne 'feature/deployment' -or (git -C $Repo status --porcelain)){
        throw 'Commit and review both deployment branches before building'
    }
    git -C $Repo rev-parse HEAD
}
$appSha=Get-CleanRevision $ctsv
$sisSha=Get-CleanRevision $sis
$version="local-$($appSha.Substring(0,12))-$($sisSha.Substring(0,12))"
$directory=Join-Path $OutputRoot $version
if(Test-Path $directory){throw 'Candidate already exists'}
& "$PSScriptRoot/test-contexts.ps1"
& "$PSScriptRoot/test-d3-build.ps1"
function Build-Candidate($Name,$Path,$Revision){
    $tag="ctsv-d8/${Name}:$version"
    $labels=@('--label',"org.opencontainers.image.revision=$Revision")
    # Keep private GHCR candidates unlinked until package access is reviewed.
    if($Name -in 'api','web'){$labels+=@('--label','org.opencontainers.image.source=')}
    docker @dk build --pull=false --network=none --platform linux/amd64 @labels -t $tag $Path | Out-Host
    $meta=(docker @dk image inspect $tag|ConvertFrom-Json)[0]
    if($Name -in 'api','web' -and $meta.Config.Labels.'org.opencontainers.image.source'){
        throw "Unexpected source repository on $Name"
    }
    $ref=$meta.RepoDigests|Where-Object {$_ -like "ctsv-d8/$Name@sha256:*"}
    if(@($ref).Count -ne 1 -or $meta.Architecture -ne 'amd64' -or $meta.Os -ne 'linux' -or
       $meta.Config.Labels.'org.opencontainers.image.revision' -ne $Revision){throw "Invalid $Name image"}
    [ordered]@{tag=$tag;reference=$ref;id=$meta.Id}
}
$api=Build-Candidate api $ctsv $appSha
$web=Build-Candidate web "$ctsv/frontend" $appSha
$provider=Build-Candidate daotao $sis $sisSha
$sql=((Get-Content "$ctsv/deploy/.env.example"|Where-Object {$_ -match '^SQL_IMAGE='}) -split '=',2)[1]
if($sql -notmatch '^mcr\.microsoft\.com/mssql/server@sha256:[0-9a-f]{64}$' -or
    (docker @dk image inspect --format '{{.Os}}/{{.Architecture}}' $sql) -ne 'linux/amd64'){throw 'Unexpected SQL image'}
if((Get-CleanRevision $ctsv) -ne $appSha -or (Get-CleanRevision $sis) -ne $sisSha){throw 'Checkout changed'}
$compose=[ordered]@{}
foreach($file in Get-ChildItem "$ctsv/deploy" -Filter 'compose.*.yaml' | Sort-Object Name){
    $compose[$file.Name]=(Get-FileHash $file.FullName).Hash
}
New-Item -ItemType Directory -Path $directory | Out-Null
[ordered]@{
    version=$version; status='LOCAL_ONLY'; ctsv=$appSha; daotao=$sisSha
    standalone=[ordered]@{api=$api;web=$web;sql=$sql}
    rollback=[ordered]@{
        api=(docker @dk image inspect --format '{{.Id}}' ctsv-d7/ctsv:local)
        web=(docker @dk image inspect --format '{{.Id}}' ctsv-d5/web:local)
    }
    integrationOnly=$provider;composeSHA256=$compose
} | ConvertTo-Json -Depth 6 | Set-Content "$directory/images.json" -Encoding utf8NoBOM
"Candidate $directory/images.json"
