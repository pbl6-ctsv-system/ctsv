#requires -Version 7.0
[CmdletBinding()]param([switch]$Apply)
$ErrorActionPreference='Stop'
if($Apply){throw 'HSI-06: legacy input/import fixture creation is retired. Use DirectInput.Fixture.ps1 -Apply for owned Foundation facts. Existing history is preserved.'}
'RETIRED / READ-ONLY: no DB connection or file generation. Use DirectInput.Fixture.ps1 and DirectInput.Smoke.ps1; legacy readers remain available.'
