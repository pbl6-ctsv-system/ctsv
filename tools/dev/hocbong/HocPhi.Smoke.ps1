#requires -Version 7.0
[CmdletBinding()]param()
# Historical contract only; never run this journey against the configured-group schema.
throw 'NCTDT07_RETIRED_TOOL: Use NhomCtdt.Smoke.ps1 / NhomCtdtUi.Smoke.ps1. No legacy receipts are remapped or reseeded.'
$ErrorActionPreference='Stop'
'HSI-06: fresh legacy preparation/import retired; checking live Foundation data and preserved legacy readers instead.'
& (Join-Path $PSScriptRoot 'DirectInput.Smoke.ps1')
