#requires -Version 7.0
param(
    [switch] $CtsvOnly,
    [string] $DaoTaoRoot = (Join-Path $PSScriptRoot '../../../daotao')
)

$ErrorActionPreference = 'Stop'
$ctsvRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path

function Test-BuildContext {
    param([string] $Root, [switch] $Web)

    $rules = @(Get-Content -LiteralPath (Join-Path $Root '.dockerignore') |
        Where-Object { $_ -and !$_.StartsWith('#') })
    if ($rules[0] -cne '**') { throw "Expected deny-all first in $Root" }

    # Static check for this project's small allowlist syntax. Reject unsupported patterns.
    $patterns = foreach ($rule in $rules[1..($rules.Count - 1)]) {
        if ($rule -cnotmatch '^!(?:[a-zA-Z0-9._-]+/)*(?:\*\*/)?(?:[a-zA-Z0-9._-]*\*){0,2}[a-zA-Z0-9._-]+$') {
            throw "Unsupported context rule in $Root"
        }
        [regex]::Escape($rule.Substring(1)).Replace('\*\*/', '(?:[^/]+/)*').Replace('\*', '[^/]*')
    }
    $allowed = [regex]::new('^(?:' + ($patterns -join '|') + ')$')
    $blocked = @('.git/config', '.env', '.env.local', '.local/seed.sql', 'docs/database/DataFull/data.csv',
        'deploy/.env', 'target/app.jar', 'tools/dev/secret.json', 'mobile/.env', 'dist/index.html',
        'node_modules/module/index.js', 'src/test/java/Example.java', 'src/main/resources/application-dev.properties',
        'src/main/resources/application-local.properties', 'src/main/resources/db/backup.bak',
        'src/main/resources/db/migration/seed.sql', 'src/main/resources/db/demo.mdf',
        'src/main/java/key.p12', 'src/private.pem', 'src/settings.json', 'public/secret.key')
    if ($Web) {
        $required = @('package.json', 'package-lock.json', 'index.html', 'tsconfig.json', 'vite.config.ts',
            'tools/pdfjs-assets.mjs', 'src/shared/assets/dut-logo.png')
        $inputs = 'src'
        $extensions = '.ts', '.tsx', '.css', '.mjs', '.mts'
        $blocked += 'e2e/package.json', 'tests/example.mjs'
    } else {
        $required = @('pom.xml', 'mvnw', '.mvn/wrapper/maven-wrapper.properties', 'src/main/resources/application.properties')
        $inputs = 'src/main'
        $extensions = '.java', '.json', '.imports', '.sql', '.conf'
        $blocked += 'frontend/src/index.tsx', 'src/main/resources/contracts/private.json'
    }
    $base = (Resolve-Path -LiteralPath $Root).Path
    $required += Get-ChildItem -LiteralPath (Join-Path $base $inputs) -File -Recurse |
        Where-Object Extension -In $extensions |
        ForEach-Object { [IO.Path]::GetRelativePath($base, $_.FullName).Replace('\', '/') }
    foreach ($path in $required) {
        if (!$allowed.IsMatch($path) -or !(Test-Path -LiteralPath (Join-Path $base $path) -PathType Leaf)) {
            throw "Missing build input in ${Root}: $path"
        }
    }
    foreach ($path in $blocked) {
        if ($allowed.IsMatch($path)) { throw "Unexpected build input in ${Root}: $path" }
    }
    Write-Output "$Root - $($required.Count) build inputs, $($blocked.Count) exclusions checked"
}

Test-BuildContext -Root $ctsvRoot
Test-BuildContext -Root (Join-Path $ctsvRoot 'frontend') -Web
if (!$CtsvOnly) { Test-BuildContext -Root $DaoTaoRoot }
