#requires -Version 7.0
[CmdletBinding()]param()
$ErrorActionPreference='Stop'
'HSI-06: fresh legacy preparation/import retired; checking live Foundation data and preserved legacy readers instead.'
& (Join-Path $PSScriptRoot 'DirectInput.Smoke.ps1')
