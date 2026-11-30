#requires -Version 7.0
# Compatibility entry point. Legacy rule1 writers are retired; exercise the approved0.5 flow.
$ErrorActionPreference='Stop'
& (Join-Path $PSScriptRoot 'KkhtV05.Smoke.ps1')
