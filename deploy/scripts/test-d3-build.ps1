$ErrorActionPreference = 'Stop'
foreach ($app in 'daotao','ctsv') {
    $repo = Join-Path $PSScriptRoot "../../../$app"
    $file = Get-Content -Raw -LiteralPath "$repo/Dockerfile"
    foreach ($rule in '(?m)^FROM maven:.*temurin-21.* AS build','(?m)^FROM eclipse-temurin:21-jre@sha256:[0-9a-f]{64}', 'COPY --from=build', 'USER 10001:10001','mvn .*package') {
        if ($file -notmatch $rule) { throw "$app missing $rule" }
    }
    if ($file -match '(?m)^COPY \. |^COPY target|^ARG .*PASSWORD|^COPY .*\.env') { throw 'Unsafe build input' }
    if ($app -eq 'ctsv' -and $file -notmatch 'fonts-dejavu-core') { throw 'Missing PDF fonts' }
    if ((Get-Content "$repo/.dockerignore") -notcontains '!src/main/resources/application-deploy.properties') { throw 'Missing deploy profile' }
    "$app static build checks passed"
}
